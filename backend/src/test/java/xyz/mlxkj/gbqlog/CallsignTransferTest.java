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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-10 / AC-14：呼号所有权转移（换绑）。
 *
 * <p>老系统有 {@code callsignlink.update} 改 {@code userid}，1.9.x 一度只能「删了重建」，
 * 而删除被台站占用时会被直接拒绝 —— 呼号转让、登记错人都没有出路。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogtransfer;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class CallsignTransferTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("转移呼号：呼号/台站/成员一起转，旧用户降为 OPERATOR，全程可审计")
    void transferMovesEverything() throws Exception {
        String admin = login("admin", "admin123");
        long adminId = jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'admin'", Long.class);
        Account a = register("transfera");
        Account b = register("transferb");

        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2TRF", "userId", a.id()), admin).path("code").asInt());
        long callsignId = callsignId("BG2TRF");
        long stationId = createStation(a.token(), "BG2TRF");
        long logbookId = findLogbook(a.token(), "BG2TRF");
        createQso(a.token(), logbookId, "JA1TRF", "2026-09-10T01:00:00");
        createQso(a.token(), logbookId, "JA2TRF", "2026-09-10T02:00:00");

        int totalBefore = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=1", null, a.token())
                .path("data").path("total").asInt();
        assertEquals(2, totalBefore);

        // ---- 转移 ----
        JsonNode res = call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", b.id()), admin);
        assertEquals(200, res.path("code").asInt(), res.toString());

        // ① 呼号归属
        assertEquals(b.id(), jdbc.queryForObject("SELECT user_id FROM callsign WHERE id = ?", Long.class, callsignId));
        // ② 台站归属
        assertEquals(b.id(), jdbc.queryForObject(
                "SELECT owner_user_id FROM station WHERE id = ?", Long.class, stationId));
        // ③ 成员：新 SUPER_ADMIN、原 SUPER_ADMIN 降 OPERATOR（成员行不删）
        assertEquals("SUPER_ADMIN", roleOf(logbookId, b.id()));
        assertEquals("OPERATOR", roleOf(logbookId, a.id()));
        // ④ 审计
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'CALLSIGN_TRANSFER'", Integer.class));

        // ⑤ 新用户看到的条数与转移前一致
        JsonNode pageB = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=1", null, b.token());
        assertEquals(200, pageB.path("code").asInt(), pageB.toString());
        assertEquals(totalBefore, pageB.path("data").path("total").asInt());

        // ⑥ 普通用户调转移端点 → 403
        assertEquals(403, statusOf(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", b.id()), a.token()));

        // ⑦ 原用户令牌：账号与令牌都还在（不删令牌），权限由 AccessService 按 OPERATOR 判定
        //    —— 只读可用，管理类操作 403。见回执 Q-1：与「原用户访问 403」的字面表述冲突。
        assertEquals(200, statusOf(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=1",
                null, a.token()), "原用户仍是 OPERATOR，读得到（前端文案：原用户保留只读权限）");
        // 业务异常（AccessService 抛 BizException.forbidden）按 C-6 走 HTTP 200 + body.code≠200，
        // 所以这里断言 body.code，不能看 HTTP 状态码
        assertEquals(403, call(HttpMethod.DELETE, "/api/logbooks/" + logbookId, null, a.token()).path("code").asInt(),
                "原用户已不是所有者，管理类操作必须 403");
    }

    @Test
    @DisplayName("参数校验：目标账号不存在/已停用/转移给自己/本来就是自己的 → 400")
    void transferValidation() throws Exception {
        String admin = login("admin", "admin123");
        long adminId = jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'admin'", Long.class);
        Account a = register("validA");
        Account c = register("validC");
        Account disabled = register("validD");

        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2VAL", "userId", a.id()), admin).path("code").asInt());
        long callsignId = callsignId("BG2VAL");

        assertEquals(400, call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", 999_999L), admin).path("code").asInt(), "目标账号不存在应 400");
        assertEquals(400, call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", adminId), admin).path("code").asInt(), "转给自己应 400");
        assertEquals(400, call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", a.id()), admin).path("code").asInt(), "本来就是自己的应 400");

        assertEquals(200, call(HttpMethod.PUT, "/api/admin/users/" + disabled.id(),
                Map.of("status", "DISABLED"), admin).path("code").asInt());
        assertEquals(400, call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", disabled.id()), admin).path("code").asInt(), "目标账号已停用应 400");

        // 合法转移仍然可用（证明前面的 400 不是「一概拒绝」）
        assertEquals(200, call(HttpMethod.PUT, "/api/callsigns/" + callsignId + "/transfer",
                Map.of("userId", c.id()), admin).path("code").asInt());
        assertEquals(c.id(), jdbc.queryForObject("SELECT user_id FROM callsign WHERE id = ?", Long.class, callsignId));
    }

    // ---------------- helpers ----------------

    private record Account(long id, String token) {
    }

    private Account register(String username) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", "UserPass#2026");
        body.put("nickname", username);
        body.put("email", username + "@gbqlog.test");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/register", body, null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        long id = res.path("data").path("user").path("id").asLong();
        // 新注册账号默认访客；测试模拟管理员审批为操作员
        jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", id);
        JsonNode login = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, login.path("code").asInt(), login.toString());
        return new Account(id, login.path("data").path("accessToken").asText());
    }

    private long callsignId(String callsign) {
        Long id = jdbc.queryForObject("SELECT id FROM callsign WHERE callsign = ?", Long.class, callsign);
        assertTrue(id != null && id > 0);
        return id;
    }

    private String roleOf(long logbookId, long userId) {
        return jdbc.queryForObject("SELECT role FROM logbook_operator WHERE logbook_id = ? AND user_id = ?",
                String.class, logbookId, userId);
    }

    private long createStation(String token, String callsign) throws Exception {
        Map<String, Object> st = new HashMap<>();
        st.put("name", callsign + " 台站");
        st.put("callsign", callsign);
        st.put("grid", "OL78VR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        return station.path("data").path("id").asLong();
    }

    private long findLogbook(String token, String callsign) throws Exception {
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, token).path("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                return n.path("id").asLong();
            }
        }
        throw new IllegalStateException("建台站后应有日志簿");
    }

    private void createQso(String token, long logbookId, String peer, String timeUtc) throws Exception {
        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("callsign", peer);
        qso.put("mode", "CW");
        qso.put("qsoTimeUtc", timeUtc);
        qso.put("freqMhz", 14.02);
        qso.put("band", "20m");
        qso.put("rstSent", "599");
        qso.put("rstRecv", "599");
        // txPower 是 QSO 创建接口的既有必填项（QsoDtos.CreateReq @NotNull），这里只补测试数据，不动生产校验
        qso.put("txPower", 100);
        JsonNode res = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, res.path("code").asInt(), res.toString());
    }

    private int statusOf(HttpMethod method, String path, Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class)
                .getStatusCode().value();
    }

    private String login(String username, String password) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", password);
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.path("code").asInt(), "登录应成功：" + res);
        return res.path("data").path("accessToken").asText();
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
