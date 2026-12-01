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

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import xyz.mlxkj.gbqlog.util.Times;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端主流程：登录 → 呼号审核 → 建台 → 建日志簿 → 写入 QSO → 导出 → 公开确认 → 统计。
 *
 * <p>使用内存 H2（MySQL 兼容模式）跑真实的 Flyway 迁移，因此同时验证了建表脚本。
 * 这条链路曾因 {@code band} 与 OGNL 位运算符关键字冲突而失败，集成测试用于防止回归。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogit;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class QsoFlowIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("主流程：从登录到统计的完整链路")
    void fullFlow() throws Exception {
        String token = login();

        // ---- 呼号：系统管理员预先配置，没有审批流程 ----
        JsonNode created = call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2ABC"), token);
        assertEquals(200, created.get("code").asInt(), created.toString());

        JsonNode mine = call(HttpMethod.GET, "/api/callsigns", null, token);
        assertEquals(200, mine.get("code").asInt());
        assertTrue(mine.get("data").size() >= 1, "配置后应能查到该呼号");

        // ---- 建台 ----
        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "集成测试台站");
        stationBody.put("callsign", "BG2ABC");
        stationBody.put("grid", "OL78VR");
        stationBody.put("latitude", 29.208333);
        stationBody.put("longitude", 116.75);
        stationBody.put("qth", "江西省示例城市市");
        JsonNode station = call(HttpMethod.POST, "/api/stations", stationBody, token);
        assertEquals(200, station.get("code").asInt(), station.toString());
        long stationId = station.get("data").get("id").asLong();
        assertNotNull(station.get("data").get("country"), "建台时应自动解析 DXCC 国家");

        // ---- 日志簿：建台站时自动建立一本（一个执照呼号一本） ----
        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        assertEquals(200, logbooks.get("code").asInt(), logbooks.toString());
        JsonNode logbook = logbooks.get("data").get(0);
        long logbookId = logbook.get("id").asLong();
        assertEquals("BG2ABC", logbook.get("callsign").asText(), "日志簿归属呼号本体，不带前后缀");
        assertEquals("BG2ABC", logbook.get("name").asText(), "1.17 起簿名默认取执照呼号");

        // ---- 写入 QSO（band 关键字冲突的回归点）----
        Map<String, Object> qsoBody = new HashMap<>();
        qsoBody.put("logbookId", logbookId);
        qsoBody.put("callsign", "BG5IOW");
        qsoBody.put("mode", "FT8");
        qsoBody.put("qsoTimeUtc", "2026-10-18T06:30:00");
        qsoBody.put("freqMhz", 7.074);
        qsoBody.put("rstSent", "599");
        qsoBody.put("rstRecv", "599");
        qsoBody.put("txPower", 100);
        JsonNode qso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qsoBody, token);
        assertEquals(200, qso.get("code").asInt(), qso.toString());
        JsonNode q = qso.get("data");
        assertEquals("40m", q.get("band").asText(), "应按频率推导波段");
        assertNotNull(q.get("country"), "应解析 DXCC 国家");
        assertNotNull(q.get("publicToken"), "应生成公开确认令牌");
        String publicToken = q.get("publicToken").asText();

        // ---- 时间基准：库里必须存 UTC ----
        // 曾经所有 now() 都写成 LocalDateTime.now()，入库是东八区时间，
        // 前端再按 UTC 转一次，审计日志整体跑到未来 8 小时。
        LocalDateTime dbCreated = jdbc.queryForObject(
                "SELECT created_at FROM qso WHERE id = ?", LocalDateTime.class, q.get("id").asLong());
        assertNotNull(dbCreated, "qso.created_at 不应为空");
        long driftMinutes = Math.abs(Duration.between(Times.now(), dbCreated).toMinutes());
        assertTrue(driftMinutes <= 5,
                "qso.created_at 应为 UTC（偏差 " + driftMinutes + " 分钟，实际值 " + dbCreated + "）");

        LocalDateTime auditCreated = jdbc.queryForObject(
                "SELECT MAX(created_at) FROM audit_log", LocalDateTime.class);
        assertNotNull(auditCreated, "操作应留下审计记录");
        long auditDrift = Math.abs(Duration.between(Times.now(), auditCreated).toMinutes());
        assertTrue(auditDrift <= 5,
                "audit_log.created_at 应为 UTC（偏差 " + auditDrift + " 分钟，实际值 " + auditCreated + "）");

        // ---- ADIF 导出 ----
        String adif = rawGet("/api/logbooks/" + logbookId + "/adif/export", token);
        assertTrue(adif.contains("<CALL:6>BG5IOW"), "ADIF 应包含呼号");
        assertTrue(adif.contains("<BAND:3>40m"), "ADIF 应包含波段");

        // ---- CSV 导出 ----
        String csv = rawGet("/api/logbooks/" + logbookId + "/qso/export", token);
        assertTrue(csv.contains("CALL,QSO_DATE"), "CSV 应包含表头");
        assertTrue(csv.contains("BG5IOW"), "CSV 应包含记录");

        // ---- 公开确认（免认证）：只写通联确认，不触碰卡片 ----
        JsonNode pub = call(HttpMethod.GET, "/api/public/qso/" + publicToken, null, null);
        assertEquals(200, pub.get("code").asInt(), pub.toString());
        assertEquals("BG5IOW", pub.get("data").get("callsign").asText());
        assertFalse(pub.get("data").get("confirmed").asBoolean(), "初始应为未确认");
        assertFalse(pub.get("data").get("signed").asBoolean(), "初始应为未签收");

        JsonNode confirmed = call(HttpMethod.POST, "/api/public/qso/" + publicToken + "/confirm",
                Map.of("callsign", "BG5IOW", "rstSent", "59", "rstRecv", "58",
                        "antenna", "DP 40m", "note", "集成测试确认", "cardNeed", "Y"), null);
        assertEquals(200, confirmed.get("code").asInt(), confirmed.toString());

        JsonNode afterConfirm = call(HttpMethod.GET, "/api/public/qso/" + publicToken, null, null);
        JsonNode d1 = afterConfirm.get("data");
        assertTrue(d1.get("confirmed").asBoolean(), "确认后 confirmed 应为 true");
        assertEquals("PUBLIC_LINK", d1.get("confirmSource").asText(), "确认来源应记为公开链接");
        assertEquals("集成测试确认", d1.get("confirmNote").asText(), "应留存确认备注");
        assertEquals("DP 40m", d1.get("peerAntenna").asText(), "应写入对方天馈（ADIF ANTENNA）");
        assertEquals("1", d1.get("cardNeed").asText(), "cardNeed=Y 应归一化为 1");
        assertFalse(d1.get("signed").asBoolean(), "仅确认不应把卡片标记为已签收");

        // ---- 卡片签收（与确认完全独立）----
        JsonNode signed = call(HttpMethod.POST, "/api/public/qso/" + publicToken + "/sign",
                Map.of("callsign", "BG5IOW", "qslVia", "B", "note", "集成测试签收"), null);
        assertEquals(200, signed.get("code").asInt(), signed.toString());

        JsonNode afterSign = call(HttpMethod.GET, "/api/public/qso/" + publicToken, null, null);
        JsonNode d2 = afterSign.get("data");
        assertTrue(d2.get("signed").asBoolean(), "签收后 signed 应为 true");
        // 签收 = 对方收到「我寄出的卡」，与「我收到对方的卡」（QSL_RCVD）是两件事。
        // 1.9.2 修正：公开签收不再回写 QSL_RCVD/QSL_RCVD_VIA（旧断言曾把这处 bug 锁死）。
        assertEquals("N", d2.get("qslRcvd").asText(), "签收不等于收卡，QSL_RCVD 必须保持 N");
        assertEquals("", d2.get("qslRcvdVia").asText(), "签收不应写入收卡渠道");
        assertTrue(d2.has("signedAt") && !d2.get("signedAt").isNull(), "签收后应记录签收时间");

        // ---- ADIF 导出：对方天馈走标准 ANTENNA，确认/签收走自定义 APP_ 扩展 ----
        String adif2 = rawGet("/api/logbooks/" + logbookId + "/adif/export", token);
        assertTrue(adif2.contains("<ANTENNA:"), "ADIF 应含对方天馈标准字段 ANTENNA");
        assertTrue(adif2.contains("DP 40m"), "ADIF 应含对方天馈内容");
        assertTrue(adif2.contains("<APP_GBQLOG_CONFIRM_SOURCE:"), "ADIF 应含自定义确认来源字段");
        assertTrue(adif2.contains("<APP_GBQLOG_SIGNED_AT:"), "ADIF 应含自定义签收时间字段");
        assertTrue(adif2.contains("<APP_GBQLOG_CONFIRM_NOTE:"), "ADIF 应含自定义确认备注字段");

        // ---- 统计 ----
        JsonNode stats = call(HttpMethod.GET, "/api/stats/logbook/" + logbookId, null, token);
        assertEquals(200, stats.get("code").asInt(), stats.toString());
        assertEquals(1, stats.get("data").get("qsoTotal").asInt());
        assertTrue(stats.get("data").get("byBand").toString().contains("40m"));

        // ---- 地球视图：逐条 QSO 的坐标 + 台站起点 ----
        JsonNode globe = call(HttpMethod.GET, "/api/stats/globe?limit=100", null, token);
        assertEquals(200, globe.get("code").asInt(), globe.toString());
        JsonNode g = globe.get("data");
        assertEquals(1, g.get("total").asInt(), "总数应为 1，地球上方能对上日志条数");
        assertTrue(g.get("stations").size() >= 1, "至少要有一个台站作为弧线起点");
        assertTrue(g.get("stations").get(0).get("lat").isNumber(),
                "台站必须带坐标，否则弧线只能画到地心：" + g.get("stations"));
        // 这条 QSO 没填网格，能否落点取决于 DXCC 实体有没有默认坐标；
        // 有坐标就必须带齐画图要用的字段
        if (g.get("mapped").asInt() > 0) {
            JsonNode p = g.get("points").get(0);
            assertEquals("BG5IOW", p.get("call").asText());
            assertTrue(p.get("lat").isNumber() && p.get("lon").isNumber());
            assertTrue(p.has("band") && p.has("confirmed"), "点必须带波段与确认状态：" + p);
        }

        // ---- 管理接口 ----
        JsonNode adminStats = call(HttpMethod.GET, "/api/admin/stats", null, token);
        assertEquals(200, adminStats.get("code").asInt());
        assertEquals(1, adminStats.get("data").get("qsoTotal").asInt());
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
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode());
        return json.readTree(res.getBody());
    }

    private String rawGet(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode());
        return res.getBody();
    }
}