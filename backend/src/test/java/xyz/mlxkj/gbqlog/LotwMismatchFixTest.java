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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LoTW 台站不符确认：逐条选台站、网格校验、旧批量兼容、一致性检查与逐条审计。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqloglotwfix;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class LotwMismatchFixTest {

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("LoTW 逐条不同台站、网格警告、旧批量兼容、一致性检查")
    void perRowFixAndChecks() throws Exception {
        String token = login();
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2MIS"), token).path("code").asInt());
        long stEast = station(token, "东华理工", "BG2MIS", null, "OL78VR");
        long stYichun = station(token, "伊春的家", "BG2MIS", null, "PN47LR");
        long stXianghu = station(token, "象湖", "BG2MIS", null, "OL78WO");
        long logbookId = call(HttpMethod.GET, "/api/logbooks", null, token).path("data").get(0).path("id").asLong();
        long uid = jdbc.queryForObject("SELECT id FROM app_user WHERE username='admin'", Long.class);

        long q1 = qso(token, logbookId, stEast, "OL78VR", "JA1AAA", "2026-12-22T03:00:00");
        long q2 = qso(token, logbookId, stEast, "OL78VR", "JA1BBB", "2026-12-22T03:01:00");
        long q3 = qso(token, logbookId, stEast, null, "JA1CCC", "2026-12-22T03:02:00");
        long m1 = mismatch(uid, q1, "BG2MIS/P", "JA1AAA", "OL78VR");
        long m2 = mismatch(uid, q2, "BG2MIS/P", "JA1BBB", "OL78VR");
        long m3 = mismatch(uid, q3, "BG2MIS/P", "JA1CCC", "OL78VR");

        JsonNode list = call(HttpMethod.GET, "/api/lotw/mismatches", null, token);
        assertEquals(200, list.path("code").asInt(), list.toString());
        assertEquals(3, list.path("data").size());
        JsonNode row1 = null;
        for (JsonNode r : list.path("data")) {
            if (r.path("qsoId").asLong() == q1) row1 = r;
        }
        assertTrue(row1 != null, "应包含 q1 的台站不符记录");
        assertTrue(row1.has("myGrid"), "应返回 my_grid");
        assertTrue(row1.has("candidates"), "应返回候选台站");
        assertEquals(stEast, row1.path("recommendedStationId").asLong(), "OL78VR 应唯一推荐东华理工");

        // 三条分别选三个不同台站，逐条一次提交：各归各的，不能串台。
        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(
                Map.of("id", m1, "stationId", stEast, "basis", "RECOMMENDED", "gridMismatchAck", true),
                Map.of("id", m2, "stationId", stYichun, "basis", "MANUAL", "gridMismatchAck", true),
                Map.of("id", m3, "stationId", stXianghu, "basis", "MANUAL", "gridMismatchAck", true)));
        JsonNode fixed = call(HttpMethod.POST, "/api/lotw/mismatches/fix", body, token);
        assertEquals(200, fixed.path("code").asInt(), fixed.toString());
        assertEquals(3, fixed.path("data").path("fixed").asInt());
        assertEquals(1, fixed.path("data").path("gridMismatch").asInt(), "OL78VR→PN47LR 应标记网格不一致");
        assertEquals(stEast, jdbc.queryForObject("SELECT station_id FROM qso WHERE id=?", Long.class, q1));
        assertEquals(stYichun, jdbc.queryForObject("SELECT station_id FROM qso WHERE id=?", Long.class, q2));
        assertEquals(stXianghu, jdbc.queryForObject("SELECT station_id FROM qso WHERE id=?", Long.class, q3));
        assertEquals(0, call(HttpMethod.GET, "/api/lotw/mismatches", null, token).path("data").size());
        List<String> audits = jdbc.queryForList(
                "SELECT detail FROM audit_log WHERE action='LOTW_STATION_FIX' AND entity_id=? ORDER BY id", String.class, String.valueOf(q2));
        assertFalse(audits.isEmpty(), "每条修正都应写审计");
        assertTrue(audits.get(audits.size() - 1).contains("网格不一致=true"));
        assertTrue(audits.get(audits.size() - 1).contains("原台站=" + stEast));
        assertTrue(audits.get(audits.size() - 1).contains("新台站=" + stYichun));

        // 网格不一致但未确认：必须拒绝。
        long q4 = qso(token, logbookId, stEast, "OL78VR", "JA1DDD", "2026-12-22T03:03:00");
        long m4 = mismatch(uid, q4, "BG2MIS/P", "JA1DDD", "OL78VR");
        JsonNode noAck = call(HttpMethod.POST, "/api/lotw/mismatches/fix",
                Map.of("items", List.of(Map.of("id", m4, "stationId", stYichun))), token);
        assertEquals(400, noAck.path("code").asInt(), noAck.toString());

        // 旧批量 body 不带 confirmLegacy：拒绝；带确认：兼容处理。
        JsonNode legacyNo = call(HttpMethod.POST, "/api/lotw/mismatches/fix",
                Map.of("ids", List.of(m4), "stationId", stYichun), token);
        assertEquals(400, legacyNo.path("code").asInt());
        JsonNode legacyOk = call(HttpMethod.POST, "/api/lotw/mismatches/fix",
                Map.of("ids", List.of(m4), "stationId", stYichun, "confirmLegacy", true), token);
        assertEquals(200, legacyOk.path("code").asInt(), legacyOk.toString());

        // 台站不属于本日志簿呼号：直接 400。
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2OTH"), token).path("code").asInt());
        long other = station(token, "别人的台站", "BG2OTH", null, "OL78VR");
        long q5 = qso(token, logbookId, stEast, "OL78VR", "JA1EEE", "2026-12-22T03:04:00");
        long m5 = mismatch(uid, q5, "BG2MIS/P", "JA1EEE", "OL78VR");
        JsonNode wrongCall = call(HttpMethod.POST, "/api/lotw/mismatches/fix",
                Map.of("items", List.of(Map.of("id", m5, "stationId", other, "gridMismatchAck", true))), token);
        assertEquals(400, wrongCall.path("code").asInt(), wrongCall.toString());

        // QSO my_grid 与当前台站不一致 → 一致性检查可列出；逐条修复走同样校验/审计。
        long q6 = qso(token, logbookId, stXianghu, "OL78VO", "JA1FFF", "2026-12-22T03:05:00");
        JsonNode consistency = call(HttpMethod.GET, "/api/lotw/station-grid-consistency", null, token);
        assertEquals(200, consistency.path("code").asInt(), consistency.toString());
        boolean found = false;
        for (JsonNode r : consistency.path("data")) {
            if (r.path("qsoId").asLong() == q6) {
                found = true;
                assertEquals("OL78VO", r.path("myGrid").asText());
                assertEquals("OL78WO", r.path("stationGrid").asText());
            }
        }
        assertTrue(found, "一致性检查应列出 OL78VO → 象湖(OL78WO)");
        JsonNode fixConsistency = call(HttpMethod.POST, "/api/lotw/station-grid-consistency/fix",
                Map.of("items", List.of(Map.of("qsoId", q6, "stationId", stEast, "gridMismatchAck", true))), token);
        assertEquals(200, fixConsistency.path("code").asInt(), fixConsistency.toString());
        assertEquals(stEast, jdbc.queryForObject("SELECT station_id FROM qso WHERE id=?", Long.class, q6));
    }

    private long qso(String token, long logbookId, long stationId, String myGrid,
                     String call, String time) throws Exception {
        Map<String, Object> q = new HashMap<>();
        q.put("logbookId", logbookId);
        q.put("stationId", stationId);
        q.put("callsign", call);
        q.put("mode", "FM");
        q.put("qsoTimeUtc", time);
        q.put("band", "2m");
        q.put("freqMhz", 145.5);
        q.put("rstSent", "59");
        q.put("rstRecv", "59");
        q.put("txPower", 50);
        q.put("grid", "PM95");
        JsonNode res = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", q, token);
        assertEquals(200, res.path("code").asInt(), res.toString());
        long id = res.path("data").path("id").asLong();
        jdbc.update("UPDATE qso SET my_grid=? WHERE id=?", myGrid, id);
        return id;
    }

    private long mismatch(long uid, long qsoId, String reportStation, String reportCall, String grid) {
        jdbc.update("INSERT INTO lotw_station_mismatch(user_id,qso_id,report_station_call,current_station_call,"
                        + "report_call,band,mode,qso_time_utc,grid,created_at) VALUES (?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)",
                uid, qsoId, reportStation, "BG2MIS", reportCall, "2m", "FM",
                java.sql.Timestamp.valueOf("2026-12-22 03:00:00"), grid);
        return jdbc.queryForObject("SELECT MAX(id) FROM lotw_station_mismatch", Long.class);
    }

    private long station(String token, String name, String base, String prefix, String grid) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("callsign", prefix == null ? base : base + "/" + prefix);
        body.put("baseCallsign", base);
        body.put("callsignPrefix", prefix);
        body.put("grid", grid);
        JsonNode res = call(HttpMethod.POST, "/api/stations", body, token);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("id").asLong();
    }

    private String login() throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/auth/login",
                Map.of("username", "admin", "password", "admin123", "encrypted", false), null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("accessToken").asText();
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}
