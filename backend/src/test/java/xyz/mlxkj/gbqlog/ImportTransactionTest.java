package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-5 / AC-9：导入必须是一个事务 —— 中途失败时一条都不能留下，计数也不能漂。
 *
 * <p>用测试专用开关 {@code gbqlog.import.fail-after=5} 在「第 5 条成功后」抛异常，
 * 模拟真实的超时/异常中断。修复前的结果是：前 5 条已提交、{@code qso_count} 已加 5，
 * 用户看到「导入失败」但数据已经进去了。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogimptx;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.import.fail-after=5",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class ImportTransactionTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("第 5 条后注入异常：整批回滚，qso 行数与 qso_count 都是导入前的值")
    void failedImportLeavesNothingBehind() throws Exception {
        String admin = login();
        long logbookId = createStationAndLogbook(admin);

        // 先正常导入 3 条作为基线（不足 5 条，不会触发注入）
        JsonNode baseline = importAdif(admin, logbookId, adif(3, "BASE"));
        assertEquals(200, baseline.path("code").asInt(), baseline.toString());
        assertEquals(3, rows(logbookId));
        assertEquals(3, qsoCount(logbookId));

        // 再导 100 条：第 5 条成功后抛异常
        JsonNode failed = importAdif(admin, logbookId, adif(100, "FAIL"));
        assertNotEquals(200, failed.path("code").asInt(), "导入中断必须返回业务错误码：" + failed);
        assertTrue(failed.path("message").asText().contains("fail-after"), failed.toString());

        assertEquals(3, rows(logbookId), "失败的导入一条都不能留下");
        assertEquals(3, qsoCount(logbookId), "qso_count 必须停在导入前的值");
        // 审计也不该记一条"导入成功"
        assertTrue(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'QSO_IMPORT' AND entity_id = ?",
                Integer.class, String.valueOf(logbookId)) <= 1, "失败的导入不应写成功审计");
    }

    // ---------------- helpers ----------------

    private String login() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", "admin");
        body.put("password", "admin123");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("accessToken").asText();
    }

    private long createStationAndLogbook(String token) throws Exception {
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2TX"), token).path("code").asInt());
        Map<String, Object> st = new HashMap<>();
        st.put("name", "事务测试台站");
        st.put("callsign", "BG2TX");
        st.put("grid", "OL78VR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, token).path("data")) {
            if ("BG2TX".equals(n.path("callsign").asText())) {
                return n.path("id").asLong();
            }
        }
        throw new IllegalStateException("建台站后应有日志簿");
    }

    private String adif(int count, String tag) {
        StringBuilder sb = new StringBuilder("ADIF 3.1.4\n<EOH>\n\n");
        for (int i = 0; i < count; i++) {
            String call = "BG5" + tag + (char) ('A' + i % 26) + (char) ('A' + i / 26) + "X";
            sb.append("<CALL:").append(call.length()).append('>').append(call).append(' ')
                    .append("<QSO_DATE:8>2026").append(String.format("%02d%02d", 1 + i % 9, 1 + i % 28))
                    .append(" <TIME_ON:6>").append(String.format("%02d%02d00", i % 24, i % 60))
                    .append(" <BAND:3>20m <MODE:3>CW <RST_SENT:3>599 <RST_RCVD:3>599 <EOR>\n");
        }
        return sb.toString();
    }

    private JsonNode importAdif(String token, long logbookId, String content) throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "tx-test.adi";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + logbookId + "/adif/import",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        return json.readTree(res.getBody());
    }

    private int rows(long logbookId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM qso WHERE logbook_id = ? AND deleted = FALSE", Integer.class, logbookId);
        return n == null ? 0 : n;
    }

    private int qsoCount(long logbookId) {
        Integer n = jdbc.queryForObject("SELECT qso_count FROM logbook WHERE id = ?", Integer.class, logbookId);
        return n == null ? 0 : n;
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}
