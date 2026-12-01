package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计覆盖回归：此前设备台账、频率预设、批量导入三类写操作都不写 audit_log，
 * 事后无法追溯「谁改了设备 / 谁导了多少条」。这里逐个走一遍真实接口，
 * 断言 audit_log 里确实留下了对应动作，防止以后再漏。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogaudit;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "gbqlog.dxcc.auto-update=false",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class AuditCoverageIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("设备增删改都会写审计")
    void deviceAudit() throws Exception {
        String token = login();

        JsonNode created = call(HttpMethod.POST, "/api/devices",
                Map.of("dno", "IC-7300", "name", "主力短波机", "deviceType", "HF"), token);
        assertEquals(200, created.get("code").asInt(), created.toString());
        long id = created.get("data").get("id").asLong();
        assertEquals(1, countAction("DEVICE_CREATE"));

        call(HttpMethod.PUT, "/api/devices/" + id,
                Map.of("dno", "IC-7300", "name", "主力短波机改", "deviceType", "HF"), token);
        assertEquals(1, countAction("DEVICE_UPDATE"));

        call(HttpMethod.DELETE, "/api/devices/" + id, null, token);
        assertEquals(1, countAction("DEVICE_DELETE"));
    }

    @Test
    @DisplayName("频率预设增删改都会写审计")
    void frequencyAudit() throws Exception {
        String token = login();

        JsonNode created = call(HttpMethod.POST, "/api/frequency-presets",
                Map.of("name", "FT8 40m", "freqTx", 7.074, "freqRx", 7.074, "mode", "FT8"), token);
        assertEquals(200, created.get("code").asInt(), created.toString());
        long id = created.get("data").get("id").asLong();
        assertEquals(1, countAction("FREQUENCY_CREATE"));

        call(HttpMethod.PUT, "/api/frequency-presets/" + id,
                Map.of("name", "FT8 40m 改", "freqTx", 7.074, "freqRx", 7.074, "mode", "FT8"), token);
        assertEquals(1, countAction("FREQUENCY_UPDATE"));

        call(HttpMethod.DELETE, "/api/frequency-presets/" + id, null, token);
        assertEquals(1, countAction("FREQUENCY_DELETE"));
    }

    @Test
    @DisplayName("ADIF 批量导入会写一条 QSO_IMPORT 审计，并套用默认台站")
    void importAudit() throws Exception {
        String token = login();
        long stationId = createStation(token, "BG2AUD");

        long logbookId = logbookOf(token, "BG2AUD");
        assertTrue(logbookId > 0, "建台站后应自动生成日志簿");

        String adif = "<call:6>BG5IOW <band:3>40m <mode:3>FT8 <qso_date:8>20261018 "
                + "<time_on:6>063000 <rst_sent:3>599 <rst_rcvd:3>599 <gridsquare:6>OL78VR <eor>";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        LinkedMultiValueMap<String, Object> data = new LinkedMultiValueMap<>();
        data.add("content", adif);
        data.add("skipDuplicates", "true");
        data.add("stationId", String.valueOf(stationId));
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + logbookId + "/adif/import",
                HttpMethod.POST, new HttpEntity<>(data, headers), String.class);
        JsonNode body = json.readTree(res.getBody());
        assertEquals(200, body.get("code").asInt(), body.toString());

        // 导入是批量写：留一条汇总审计即可，不逐条记
        assertEquals(1, countAction("QSO_IMPORT"));
        List<String> details = jdbc.queryForList(
                "SELECT detail FROM audit_log WHERE action = 'QSO_IMPORT'", String.class);
        assertTrue(details.get(0).contains("成功 1 条"), "审计详情应含导入结果：" + details);
        assertEquals(stationId, jdbc.queryForObject(
                "SELECT station_id FROM qso WHERE callsign = 'BG5IOW' LIMIT 1", Long.class),
                "导入时应套用操作者选的默认台站");
    }

    // ---------------- helpers ----------------

    private long countAction(String action) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = ?", Long.class, action);
        return n == null ? 0L : n;
    }

    private long logbookOf(String token, String callsign) throws Exception {
        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        for (JsonNode n : logbooks.get("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                return n.get("id").asLong();
            }
        }
        return -1L;
    }

    private long createStation(String token, String callsign) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), token);
        Map<String, Object> body = new HashMap<>();
        body.put("name", "审计测试台站");
        body.put("callsign", callsign);
        body.put("grid", "OL78VR");
        body.put("latitude", 29.208333);
        body.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", body, token);
        return station.get("data").get("id").asLong();
    }

    private String login() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", "admin");
        body.put("password", "admin123");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.get("code").asInt(), "默认管理员登录应成功：" + res);
        return res.get("data").get("accessToken").asText();
    }

    private JsonNode call(HttpMethod method, String path, Object bodyObj, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method,
                new HttpEntity<>(bodyObj, headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode());
        return json.readTree(res.getBody());
    }
}
