package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-2：V17 数据订正（在真 Flyway 建出来的 H2 库上重放脚本）。
 *
 * <p>验三件事：① 来卡 {@code SIGNED} 一律退回 {@code RECEIVED}；② 公开签收误写的
 * {@code qso.qsl_rcvd='Y'} 回退，<b>但真实收卡的行必须原样不动</b>；
 * ③ 备份表行数 = 订正行数，脚本可重复执行。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogv17;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class V17SignFixMigrationTest {

    private static final String SCRIPT = "db/migration/V17__fix_public_sign_semantics.sql";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("V17：来卡 SIGNED 归零、误写 qsl_rcvd 回退、真实收卡不动、可重放")
    void v17CorrectsOnlyProvableRows() throws Exception {
        String token = login();
        Fixture buggy = createQso(token, "BG2V17A", "BG5A");
        Fixture genuine = createQso(token, "BG2V17B", "BG5B");

        // ---- 造"被 bug 写脏"的数据：来卡 SIGNED + qso 被标成已收卡 ----
        jdbc.update("UPDATE qso SET qsl_rcvd = 'Y', qsl_rcvd_date = DATE '2026-10-20', qsl_rcvd_via = 'B',"
                + " signed_at = TIMESTAMP '2026-10-20 08:00:00' WHERE id = ?", buggy.qsoId);
        long dirtyIn = insertCard(buggy.logbookId, buggy.qsoId, "IN", "SIGNED", "B");
        long outCard = insertCard(buggy.logbookId, buggy.qsoId, "OUT", "SENT", null);

        // ---- 造"真实收卡"的数据：来卡已是 RECEIVED，不能被误伤 ----
        jdbc.update("UPDATE qso SET qsl_rcvd = 'Y', qsl_rcvd_date = DATE '2026-10-18', qsl_rcvd_via = 'D',"
                + " signed_at = TIMESTAMP '2026-10-18 09:00:00' WHERE id = ?", genuine.qsoId);
        insertCard(genuine.logbookId, genuine.qsoId, "IN", "RECEIVED", "D");

        // ---- 第一次执行 ----
        runScript();

        assertEquals(0, count("SELECT COUNT(*) FROM qsl_card WHERE direction = 'IN' AND status = 'SIGNED'"),
                "来卡不得再有 SIGNED");
        assertEquals("RECEIVED", jdbc.queryForObject(
                "SELECT status FROM qsl_card WHERE id = ?", String.class, dirtyIn), "脏来卡应退回 RECEIVED");
        assertEquals("N", jdbc.queryForObject(
                "SELECT qsl_rcvd FROM qso WHERE id = ?", String.class, buggy.qsoId), "误写的已收卡应回退");
        assertNull(jdbc.queryForObject(
                "SELECT qsl_rcvd_date FROM qso WHERE id = ?", Object.class, buggy.qsoId), "误写的收卡日期应清空");

        // 真实收卡那一行完全不变
        Map<String, Object> keep = jdbc.queryForMap(
                "SELECT qsl_rcvd, qsl_rcvd_via FROM qso WHERE id = ?", genuine.qsoId);
        assertEquals("Y", keep.get("qsl_rcvd"), "真实收卡不能被动");
        assertEquals("D", keep.get("qsl_rcvd_via"), "真实收卡渠道不能被动");
        assertEquals(1, count("SELECT COUNT(*) FROM qsl_card WHERE qso_id = ? AND direction = 'IN'"
                + " AND status = 'RECEIVED'", genuine.qsoId), "真实来卡保持 RECEIVED");

        // 寄出卡不属于本次订正范围
        assertEquals("SENT", jdbc.queryForObject(
                "SELECT status FROM qsl_card WHERE id = ?", String.class, outCard), "寄出卡不应被改动");

        // 备份表行数 = 订正行数（1 张来卡 + 1 条 qso）
        assertEquals(1, count("SELECT COUNT(*) FROM v17_sign_fix_backup WHERE kind = 'CARD_IN_SIGNED'"));
        assertEquals(1, count("SELECT COUNT(*) FROM v17_sign_fix_backup WHERE kind = 'QSO_QSL_RCVD'"));
        assertEquals(2, count("SELECT COUNT(*) FROM v17_sign_fix_backup"), "备份表 = 订正行数");

        // ---- 第二次执行：幂等，没有可订正的行，也不再新增备份 ----
        runScript();
        assertEquals(0, count("SELECT COUNT(*) FROM v17_sign_fix_backup"), "重放时已无待订正行");
        assertEquals("RECEIVED", jdbc.queryForObject(
                "SELECT status FROM qsl_card WHERE id = ?", String.class, dirtyIn), "重放不应改变结果");
        assertEquals("Y", jdbc.queryForObject(
                "SELECT qsl_rcvd FROM qso WHERE id = ?", String.class, genuine.qsoId));
    }

    @Test
    @DisplayName("用备份表可以把订正过的行逐字段还原回订正前")
    void backupCanReverseTheFix() throws Exception {
        String token = login();
        Fixture fx = createQso(token, "BG2V17R", "BG5R");
        jdbc.update("UPDATE qso SET qsl_rcvd = 'Y', qsl_rcvd_date = DATE '2026-10-15', qsl_rcvd_via = 'B',"
                + " signed_at = TIMESTAMP '2026-10-15 11:00:00' WHERE id = ?", fx.qsoId);
        long cardId = insertCard(fx.logbookId, fx.qsoId, "IN", "SIGNED", "B");

        runScript();
        assertEquals("RECEIVED", jdbc.queryForObject(
                "SELECT status FROM qsl_card WHERE id = ?", String.class, cardId), "先确认订正生效");

        // 按 V17 末尾注释的方式（H2 逐行参数化）还原
        Map<String, Object> card = jdbc.queryForMap(
                "SELECT old_status, old_signed_at, old_signed_by, old_received_at FROM v17_sign_fix_backup"
                        + " WHERE kind = 'CARD_IN_SIGNED' AND row_id = ?", cardId);
        jdbc.update("UPDATE qsl_card SET status = ?, signed_at = ?, signed_by = ?, received_at = ? WHERE id = ?",
                card.get("old_status"), card.get("old_signed_at"), card.get("old_signed_by"),
                card.get("old_received_at"), cardId);

        Map<String, Object> qso = jdbc.queryForMap(
                "SELECT old_qsl_rcvd, old_qsl_rcvd_date, old_qsl_rcvd_via FROM v17_sign_fix_backup"
                        + " WHERE kind = 'QSO_QSL_RCVD' AND row_id = ?", fx.qsoId);
        jdbc.update("UPDATE qso SET qsl_rcvd = ?, qsl_rcvd_date = ?, qsl_rcvd_via = ? WHERE id = ?",
                qso.get("old_qsl_rcvd"), qso.get("old_qsl_rcvd_date"), qso.get("old_qsl_rcvd_via"), fx.qsoId);

        // 逐字段回到订正前
        assertEquals("SIGNED", jdbc.queryForObject(
                "SELECT status FROM qsl_card WHERE id = ?", String.class, cardId), "还原后状态应回到 SIGNED");
        assertEquals("Y", jdbc.queryForObject(
                "SELECT qsl_rcvd FROM qso WHERE id = ?", String.class, fx.qsoId), "还原后 qsl_rcvd 应回到 Y");
        assertEquals("B", jdbc.queryForObject(
                "SELECT qsl_rcvd_via FROM qso WHERE id = ?", String.class, fx.qsoId), "还原后渠道应回到 B");

        // 收尾：再跑一次脚本把库重新订正干净，避免影响其它用例
        runScript();
        assertEquals(0, count("SELECT COUNT(*) FROM qsl_card WHERE direction = 'IN' AND status = 'SIGNED'"));
    }

    @Test
    @DisplayName("V17 已由 Flyway 应用到 V17，且备份表存在")
    void v17AppliedByFlyway() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '17' AND success = TRUE", Integer.class);
        assertNotNull(applied);
        assertTrue(applied >= 1, "Flyway 应记录 V17 已成功执行");
        assertEquals(0, count("SELECT COUNT(*) FROM qsl_card WHERE direction = 'IN' AND status = 'SIGNED'"),
                "迁移后库里不应存在 IN + SIGNED");
    }

    // ---------------- helpers ----------------

    private void runScript() throws Exception {
        try (Connection conn = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(conn, new ClassPathResource(SCRIPT));
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private record Fixture(long logbookId, long qsoId) {
    }

    private long insertCard(long logbookId, long qsoId, String direction, String status, String via) {
        String qslNo = direction + String.format("%06d", System.nanoTime() % 1_000_000);
        jdbc.update("INSERT INTO qsl_card (qsl_no, logbook_id, qso_id, direction, status, contact_callsign,"
                        + " qsl_via, signed_at, signed_by, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?, CASE WHEN ? = 'SIGNED' THEN CURRENT_TIMESTAMP ELSE NULL END,"
                        + " CASE WHEN ? = 'SIGNED' THEN 'BG5A' ELSE NULL END, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                qslNo, logbookId, qsoId, direction, status, "BG5A", via, status, status);
        return jdbc.queryForObject("SELECT id FROM qsl_card WHERE qsl_no = ?", Long.class, qslNo);
    }

    private Fixture createQso(String token, String callsign, String peer) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), token);
        Map<String, Object> st = new HashMap<>();
        st.put("name", "V17 测试台站");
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
        qso.put("mode", "SSB");
        qso.put("qsoTimeUtc", "2026-10-19T10:00:00");
        qso.put("freqMhz", 21.074);
        qso.put("band", "15m");
        qso.put("rstSent", "59");
        qso.put("rstRecv", "59");
        qso.put("txPower", 100);
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, created.get("code").asInt(), created.toString());
        return new Fixture(logbookId, created.get("data").get("id").asLong());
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
