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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-1：公开签收只落"我寄出的卡"，不碰"我收到的卡"（AC-1）。
 *
 * <p>签收 = 对方确认收到<b>我寄出去的</b>卡（{@code direction=OUT}）。
 * 它既不该改 {@code qso.qsl_rcvd*}（那是"我收到对方的卡"，另一件事），
 * 也不该把来卡（{@code direction=IN}）置成 {@code SIGNED} —— 来卡没有这个状态，
 * {@code QslService} 人工路径明确禁止。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogsign;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.public-base-url=http://192.0.2.10:8088",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class PublicSignSemanticsTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("签收只写 signed_at + 寄出卡：qsl_rcvd 不动，来卡不进 SIGNED")
    void signOnlyTouchesOutgoingCard() throws Exception {
        String token = login();
        Fixture fx = createQso(token, "BG2SIGN1", "BG5IOW");

        // 通联层面还没收到对方的卡
        jdbc.update("UPDATE qso SET qsl_rcvd = 'N', qsl_rcvd_date = NULL, qsl_rcvd_via = NULL WHERE id = ?",
                fx.qsoId);
        long outId = insertCard(fx.logbookId, fx.qsoId, "OUT", "SENT", "B");
        long inId = insertCard(fx.logbookId, fx.qsoId, "IN", "EXPECTED", null);

        JsonNode res = call(HttpMethod.POST, "/api/public/qso/" + fx.publicToken + "/sign",
                Map.of("callsign", "BG5IOW", "qslVia", "B", "note", "对方已签收"), null);
        assertEquals(200, res.get("code").asInt(), res.toString());

        // 1) 签收时间落库
        assertNotNull(jdbc.queryForObject("SELECT signed_at FROM qso WHERE id = ?", Object.class, fx.qsoId),
                "签收后 qso.signed_at 必须非空");

        // 2) 「我收到对方的卡」保持调用前的值（既没被置 Y，日期/渠道也没被填）
        assertEquals("N", jdbc.queryForObject("SELECT qsl_rcvd FROM qso WHERE id = ?", String.class, fx.qsoId),
                "签收不等于收卡：qsl_rcvd 必须保持调用前的 N");
        assertNull(jdbc.queryForObject("SELECT qsl_rcvd_date FROM qso WHERE id = ?", Object.class, fx.qsoId),
                "签收不应写入收卡日期");
        assertNull(jdbc.queryForObject("SELECT qsl_rcvd_via FROM qso WHERE id = ?", String.class, fx.qsoId),
                "签收不应写入收卡渠道");

        // 3) 寄出卡进入 SIGNED，并记下签收时间与渠道
        assertEquals("SIGNED", jdbc.queryForObject("SELECT status FROM qsl_card WHERE id = ?", String.class, outId),
                "寄出卡应变为 SIGNED");
        assertNotNull(jdbc.queryForObject("SELECT signed_at FROM qsl_card WHERE id = ?", Object.class, outId),
                "寄出卡应记签收时间");
        assertEquals("B", jdbc.queryForObject("SELECT qsl_via FROM qsl_card WHERE id = ?", String.class, outId),
                "签收渠道应落在寄出卡上");

        // 4) 来卡原地不动（EXPECTED，无签收时间）—— SIGNED 对来卡是非法态
        assertEquals("EXPECTED", jdbc.queryForObject("SELECT status FROM qsl_card WHERE id = ?", String.class, inId),
                "来卡不能因为对方签收我的卡而变成 SIGNED");
        assertNull(jdbc.queryForObject("SELECT signed_at FROM qsl_card WHERE id = ?", Object.class, inId),
                "来卡不应被写入签收时间");
    }

    @Test
    @DisplayName("已经真的收到来卡时，签收不会把 QSL_RCVD 改回去")
    void signKeepsExistingReceivedValue() throws Exception {
        String token = login();
        Fixture fx = createQso(token, "BG2SIGN2", "BG5ABC");

        jdbc.update("UPDATE qso SET qsl_rcvd = 'Y', qsl_rcvd_date = DATE '2026-10-01', qsl_rcvd_via = 'D' WHERE id = ?",
                fx.qsoId);
        insertCard(fx.logbookId, fx.qsoId, "IN", "RECEIVED", "D");
        insertCard(fx.logbookId, fx.qsoId, "OUT", "SENT", null);

        JsonNode res = call(HttpMethod.POST, "/api/public/qso/" + fx.publicToken + "/sign",
                Map.of("callsign", "BG5ABC"), null);
        assertEquals(200, res.get("code").asInt(), res.toString());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT qsl_rcvd, qsl_rcvd_via FROM qso WHERE id = ?", fx.qsoId);
        assertEquals("Y", row.get("qsl_rcvd"), "原有的收卡状态不能被签收改写");
        assertEquals("D", row.get("qsl_rcvd_via"), "原有的收卡渠道不能被签收改写");
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM qsl_card WHERE qso_id = ? AND direction = 'IN' AND status = 'SIGNED'",
                Integer.class, fx.qsoId), "来卡不得出现 SIGNED");
    }

    // ---------------- helpers ----------------

    private record Fixture(long logbookId, long qsoId, String publicToken) {
    }

    private long insertCard(long logbookId, long qsoId, String direction, String status, String via) {
        String qslNo = direction + String.format("%06d", System.nanoTime() % 1_000_000);
        jdbc.update("INSERT INTO qsl_card (qsl_no, logbook_id, qso_id, direction, status, contact_callsign,"
                        + " qsl_via, created_at, updated_at) VALUES (?,?,?,?,?,?,?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                qslNo, logbookId, qsoId, direction, status, "BG5IOW", via);
        return jdbc.queryForObject("SELECT id FROM qsl_card WHERE qsl_no = ?", Long.class, qslNo);
    }

    private Fixture createQso(String token, String callsign, String peer) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), token);
        Map<String, Object> st = new HashMap<>();
        st.put("name", "签收测试台站");
        st.put("callsign", callsign);
        st.put("grid", "OL78VR");
        st.put("latitude", 29.208333);
        st.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        assertEquals(200, station.get("code").asInt(), station.toString());

        long logbookId = -1;
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, token).get("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                logbookId = n.get("id").asLong();
                break;
            }
        }
        assertTrue(logbookId > 0, "建台站后应自动生成日志簿");

        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("callsign", peer);
        qso.put("mode", "FT8");
        qso.put("qsoTimeUtc", "2026-10-22T06:30:00");
        qso.put("freqMhz", 7.074);
        qso.put("band", "40m");
        qso.put("rstSent", "599");
        qso.put("rstRecv", "599");
        qso.put("txPower", 100);
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, created.get("code").asInt(), created.toString());
        JsonNode data = created.get("data");
        return new Fixture(logbookId, data.get("id").asLong(), data.get("publicToken").asText());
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
