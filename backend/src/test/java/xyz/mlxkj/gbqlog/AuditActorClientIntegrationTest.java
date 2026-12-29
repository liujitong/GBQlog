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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.82.0 操作审计：第三方操作人统一 OUT、真实账号保留，且能区分 Web / Android / 小程序 / API / Wavelog。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogauditclient;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class AuditActorClientIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("审计操作人与使用端：Web / Android / API / 小程序公开页 / Wavelog")
    void auditActorAndClient() throws Exception {
        Map<String, String> webHeaders = Map.of(
                "X-GBQ-Client", "web",
                "X-GBQ-Client-Version", "1.82.0");
        JsonNode login = call(HttpMethod.POST, "/api/auth/login",
                Map.of("username", "admin", "password", "admin123", "encrypted", false),
                null, webHeaders);
        assertEquals(200, login.get("code").asInt(), login.toString());
        String token = login.get("data").get("accessToken").asText();

        assertEquals("USER", col("LOGIN", "actor_type"));
        assertEquals("admin", col("LOGIN", "username"));
        assertEquals("admin", col("LOGIN", "actor_account"));
        assertEquals("WEB", col("LOGIN", "client_type"));
        assertEquals("1.82.0", col("LOGIN", "client_version"));

        // Android 端请求：会话用户 + ANDROID + 版本号
        Map<String, String> androidHeaders = Map.of(
                "X-GBQ-Client", "android",
                "X-GBQ-Client-Version", "1.82.0");
        JsonNode dev = call(HttpMethod.POST, "/api/devices",
                Map.of("dno", "IC-7300", "name", "审计测试设备", "deviceType", "HF"),
                token, androidHeaders);
        assertEquals(200, dev.get("code").asInt(), dev.toString());
        assertEquals("USER", col("DEVICE_CREATE", "actor_type"));
        assertEquals("admin", col("DEVICE_CREATE", "username"));
        assertEquals("ANDROID", col("DEVICE_CREATE", "client_type"));
        assertEquals("1.82.0", col("DEVICE_CREATE", "client_version"));

        // API 令牌：即使客户端自报 android，也归为第三方 API，操作人统一 OUT，真实账号放 actorAccount
        JsonNode tokenRes = call(HttpMethod.POST, "/api/me/tokens",
                Map.of("name", "审计测试令牌", "rights", "rw"), token, webHeaders);
        assertEquals(200, tokenRes.get("code").asInt(), tokenRes.toString());
        String apiKey = tokenRes.get("data").get("token").asText();
        HttpHeaders apiHeaders = new HttpHeaders();
        apiHeaders.setContentType(MediaType.APPLICATION_JSON);
        apiHeaders.set("X-API-Token", apiKey);
        apiHeaders.set("X-GBQ-Client", "android");
        ResponseEntity<String> apiRes = rest.exchange("/api/devices", HttpMethod.POST,
                new HttpEntity<>(Map.of("dno", "FT-991", "name", "第三方写入设备", "deviceType", "HF"), apiHeaders),
                String.class);
        JsonNode apiBody = json.readTree(apiRes.getBody());
        assertEquals(200, apiBody.get("code").asInt(), apiBody.toString());
        assertEquals("EXTERNAL", col("DEVICE_CREATE", "actor_type"));
        assertEquals("OUT", col("DEVICE_CREATE", "username"));
        assertEquals("admin", col("DEVICE_CREATE", "actor_account"));
        assertEquals("API", col("DEVICE_CREATE", "client_type"));

        // 建呼号、台站、日志簿与 QSO，供公开确认与 Wavelog 导入使用
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2AUD"), token, webHeaders).get("code").asInt());
        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "审计测试台站");
        stationBody.put("callsign", "BG2AUD");
        stationBody.put("grid", "OL78VR");
        stationBody.put("latitude", 29.208333);
        stationBody.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", stationBody, token, webHeaders);
        assertEquals(200, station.get("code").asInt(), station.toString());
        long stationId = station.get("data").get("id").asLong();

        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token, webHeaders);
        long logbookId = -1;
        for (JsonNode n : logbooks.get("data")) {
            if ("BG2AUD".equals(n.path("callsign").asText())) {
                logbookId = n.get("id").asLong();
                break;
            }
        }
        assertTrue(logbookId > 0, "建台站后应自动生成日志簿");

        Map<String, Object> qsoBody = new HashMap<>();
        qsoBody.put("logbookId", logbookId);
        qsoBody.put("callsign", "BG5IOW");
        qsoBody.put("mode", "FT8");
        qsoBody.put("qsoTimeUtc", "2026-10-18T06:30:00");
        qsoBody.put("freqMhz", 7.074);
        qsoBody.put("rstSent", "599");
        qsoBody.put("rstRecv", "599");
        qsoBody.put("txPower", 100);
        JsonNode qso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qsoBody, token, webHeaders);
        assertEquals(200, qso.get("code").asInt(), qso.toString());
        String publicToken = qso.get("data").get("publicToken").asText();

        // 小程序游客公开确认：操作人公开页、端归 MINIPROGRAM
        JsonNode confirm = call(HttpMethod.POST, "/api/public/qso/" + publicToken + "/confirm",
                Map.of("callsign", "BG5IOW"), null, Map.of(
                        "X-GBQ-Client", "miniprogram",
                        "X-GBQ-Client-Version", "1.82.0"));
        assertEquals(200, confirm.get("code").asInt(), confirm.toString());
        assertEquals("PUBLIC", col("QSO_PUBLIC_CONFIRM", "actor_type"));
        assertEquals("PUBLIC", col("QSO_PUBLIC_CONFIRM", "username"));
        assertEquals("MINIPROGRAM", col("QSO_PUBLIC_CONFIRM", "client_type"));
        assertEquals("1.82.0", col("QSO_PUBLIC_CONFIRM", "client_version"));

        // Wavelog 兼容接口：key 放在请求体，操作人 OUT，真实账号记录，端 WAVELOG
        Map<String, Object> wl = new LinkedHashMap<>();
        wl.put("key", apiKey);
        wl.put("station_profile_id", String.valueOf(stationId));
        wl.put("type", "adif");
        wl.put("string", "<call:6>JA1ABC <qso_date:8>20261018 <time_on:6>070000 <band:3>20m "
                + "<mode:2>CW <rst_sent:3>599 <rst_rcvd:3>599 <gridsquare:6>PM95XX <eor>");
        HttpHeaders wlHeaders = new HttpHeaders();
        wlHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> wlRes = rest.exchange("/index.php/api/qso", HttpMethod.POST,
                new HttpEntity<>(wl, wlHeaders), String.class);
        assertEquals(201, wlRes.getStatusCode().value(), wlRes.getBody());
        assertEquals("EXTERNAL", col("QSO_IMPORT", "actor_type"));
        assertEquals("OUT", col("QSO_IMPORT", "username"));
        assertEquals("admin", col("QSO_IMPORT", "actor_account"));
        assertEquals("WAVELOG", col("QSO_IMPORT", "client_type"));

        // 管理端按端筛选：只返回 Android 记录
        JsonNode auditPage = call(HttpMethod.GET, "/api/admin/audit?clientType=ANDROID&page=1&size=20",
                null, token, webHeaders);
        assertEquals(200, auditPage.get("code").asInt(), auditPage.toString());
        JsonNode records = auditPage.get("data").get("records");
        assertTrue(records.size() >= 1, "应能筛选出 Android 端记录");
        for (JsonNode row : records) {
            assertEquals("ANDROID", row.path("clientType").asText(), row.toString());
        }
    }

    private String col(String action, String column) {
        return jdbc.queryForObject(
                "SELECT " + column + " FROM audit_log WHERE action = ? ORDER BY id DESC LIMIT 1",
                String.class, action);
    }

    private JsonNode call(HttpMethod method, String path, Object bodyObj, String token,
                          Map<String, String> extraHeaders) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (extraHeaders != null) {
            extraHeaders.forEach(headers::set);
        }
        ResponseEntity<String> res = rest.exchange(path, method,
                new HttpEntity<>(bodyObj, headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode() + " " + res.getBody());
        return json.readTree(res.getBody());
    }
}