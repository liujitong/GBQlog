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
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 公开页接口：免登录浏览「公开日志簿」+ 索取台站通信地址。
 *
 * <p>这两条是老版本有、新版本早期丢掉的能力（老 {@code log/getListPublic} 与
 * {@code getAddressEmail}）。测试重点不是「能查到」，而是**边界**：
 * 私有日志簿查不到、字段被脱敏、邮件发送有凭据与频率约束。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogpub;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "gbqlog.upload-dir=target/test-uploads-publiclog",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class PublicLogApiTest {

    /** 公开列表允许出现的字段，多一个都算泄露 */
    private static final Set<String> SAFE_KEYS = Set.of(
            "id", "callsign", "country", "countryZh", "countryEn", "flag", "flagIso2",
            "subdivision", "subdivisionEn", "state", "band", "mode", "submode",
            "qsoTimeUtc", "rstSent", "rstRecv", "grid", "stationCallsign", "confirmed",
            "qslSent", "qslRcvd", "qslSentVia", "qslRcvdVia", "signed",
            "satName", "propMode", "satMode");

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    /** 一次建好的东西，够两个测试用例共用 */
    private record Fixture(long stationId, long logbookId, String publicToken) {
    }

    @Test
    @DisplayName("公开日志簿：私有查不到，公开可查且字段脱敏")
    void publicLogbook() throws Exception {
        String token = login();
        Fixture fx = createFixture(token, "PRIVATE", "BG2ABC");

        // ---- 私有：不出现在公开列表，直连 404 ----
        JsonNode list = call(HttpMethod.GET, "/api/public/logbooks", null, null);
        assertEquals(200, list.get("code").asInt(), list.toString());
        assertFalse(containsLogbook(list.get("data"), fx.logbookId()), "私有日志簿不应出现在公开列表");

        JsonNode denied = call(HttpMethod.GET, "/api/public/logbooks/" + fx.logbookId() + "/qso", null, null);
        assertEquals(404, denied.get("code").asInt(), "私有日志簿应返回 404：" + denied);

        // ---- 改成公开 ----
        Map<String, Object> patch = new HashMap<>();
        patch.put("stationId", fx.stationId());
        patch.put("name", "公开测试日志");
        patch.put("visibility", "PUBLIC");
        JsonNode updated = call(HttpMethod.PUT, "/api/logbooks/" + fx.logbookId(), patch, token);
        assertEquals(200, updated.get("code").asInt(), updated.toString());

        JsonNode list2 = call(HttpMethod.GET, "/api/public/logbooks", null, null);
        assertTrue(containsLogbook(list2.get("data"), fx.logbookId()), "公开后应出现在列表里");

        JsonNode page = call(HttpMethod.GET, "/api/public/logbooks/" + fx.logbookId() + "/qso", null, null);
        assertEquals(200, page.get("code").asInt(), page.toString());
        assertEquals(1, page.get("data").get("total").asInt(), "应能查到刚写入的那条 QSO");

        JsonNode row = page.get("data").get("records").get(0);
        assertEquals("BG5IOW", row.get("callsign").asText());
        assertTrue(row.has("subdivision"), "公开列表应返回地区字段");
        assertTrue(row.has("subdivisionEn"), "公开列表应返回英文地区字段");
        assertEquals("cn", row.get("flagIso2").asText());
        assertFalse(row.get("flag").asText().isBlank(), "公开列表应返回旗帜");

        // 字段白名单：逐项核对，防止哪天有人往公开页塞了 email
        Iterator<String> names = row.fieldNames();
        while (names.hasNext()) {
            String k = names.next();
            assertTrue(SAFE_KEYS.contains(k), "公开列表多出了字段：" + k);
        }
        assertFalse(page.toString().contains("@"), "公开响应里不应出现邮箱");
        assertFalse(page.toString().contains("内部备注"), "公开响应里不应出现备注");

        // ---- 筛选 ----
        JsonNode filtered = call(HttpMethod.GET,
                "/api/public/logbooks/" + fx.logbookId() + "/qso?callsign=BG5", null, null);
        assertEquals(1, filtered.get("data").get("total").asInt(), "前缀匹配应命中");
        JsonNode miss = call(HttpMethod.GET,
                "/api/public/logbooks/" + fx.logbookId() + "/qso?callsign=XX9", null, null);
        assertEquals(0, miss.get("data").get("total").asInt(), "不匹配应为 0 条");

        // ---- 公开卡片动态：脱敏，不返回卡号/备注 ----
        Map<String, Object> cardBody = new HashMap<>();
        cardBody.put("logbookId", fx.logbookId());
        cardBody.put("direction", "IN");
        cardBody.put("status", "RECEIVED");
        cardBody.put("contactCallsign", "BG5IOW");
        cardBody.put("qslVia", "E");
        cardBody.put("note", "内部备注不应公开");
        String imgName = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png";
        Path imgPath = Path.of("target", "test-uploads-publiclog", "qsl", imgName);
        Files.createDirectories(imgPath.getParent());
        Files.write(imgPath, new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4, 5, 6, 7, 8});
        jdbc.update("INSERT INTO qsl_image(code,name,image_url,note,created_at,updated_at) "
                + "VALUES ('TLOG1','test','/api/public/qsl-image/" + imgName + "','test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        cardBody.put("imageCode", "TLOG1");
        JsonNode card = call(HttpMethod.POST, "/api/qsl", cardBody, token);
        assertEquals(200, card.get("code").asInt(), card.toString());

        JsonNode cards = call(HttpMethod.GET, "/api/public/logbooks/" + fx.logbookId() + "/cards", null, null);
        assertEquals(200, cards.get("code").asInt(), cards.toString());
        assertEquals(1, cards.get("data").get("inbound").asInt());
        assertEquals("BG***", cards.get("data").get("recent").get(0).get("contactCallsign").asText());
        assertFalse(cards.toString().contains("内部备注"), "公开卡片响应不应包含备注");
        assertFalse(cards.toString().contains(card.get("data").get("qslNo").asText()), "公开卡片响应不应包含卡号");

        // ---- 分页上限：size 再大也只给 200 ----
        JsonNode big = call(HttpMethod.GET,
                "/api/public/logbooks/" + fx.logbookId() + "/qso?size=9999", null, null);
        assertTrue(big.get("data").get("size").asInt() <= 200, "公开接口分页必须封顶 200");
    }

    @Test
    @DisplayName("索取通信地址：必须带有效令牌，邮箱格式要过，SMTP 未配置要说清楚")
    void addressMail() throws Exception {
        String token = login();
        Fixture fx = createFixture(token, "PRIVATE", "BG2GBR");

        JsonNode bad = call(HttpMethod.POST, "/api/public/qso/not-a-token/address-mail",
                Map.of("email", "someone@example.com"), null);
        assertTrue(bad.get("code").asInt() != 200, "无效令牌不应成功");

        JsonNode badMail = call(HttpMethod.POST, "/api/public/qso/" + fx.publicToken() + "/address-mail",
                Map.of("email", "not-an-email"), null);
        assertEquals(400, badMail.get("code").asInt(), "非法邮箱应被拒绝：" + badMail);

        // 测试环境没配 SMTP：应明确告知「邮件不可用」，而不是假装成功
        JsonNode ok = call(HttpMethod.POST, "/api/public/qso/" + fx.publicToken() + "/address-mail",
                Map.of("email", "someone@example.com"), null);
        assertTrue(ok.get("code").asInt() == 503 || ok.get("code").asInt() == 500,
                "未配置 SMTP 时不应返回成功：" + ok);
        assertTrue(ok.get("message").asText().contains("邮件"), "错误信息应说明邮件问题");
    }

    // ---------------- helpers ----------------

    private Fixture createFixture(String token, String visibility, String callsign) throws Exception {
        long stationId = createStation(token, callsign);
        jdbc.update("UPDATE callsign SET qsl_name='收件人', qsl_address='测试 QSL 地址' WHERE callsign = ?",
                callsign);
        // 日志簿在建台站时已按呼号本体自动建好，这里改可见性即可
        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        long logbookId = -1L;
        for (JsonNode n : logbooks.get("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                logbookId = n.get("id").asLong();
                break;
            }
        }
        assertTrue(logbookId > 0, "应已自动生成 " + callsign + " 的日志簿");
        Map<String, Object> lbBody = new HashMap<>();
        lbBody.put("stationId", stationId);
        lbBody.put("name", callsign);
        lbBody.put("visibility", visibility);
        JsonNode logbook = call(HttpMethod.PUT, "/api/logbooks/" + logbookId, lbBody, token);
        assertEquals(200, logbook.get("code").asInt(), logbook.toString());

        Map<String, Object> qsoBody = new HashMap<>();
        qsoBody.put("logbookId", logbookId);
        qsoBody.put("callsign", "BG5IOW");
        qsoBody.put("mode", "FT8");
        qsoBody.put("qsoTimeUtc", "2026-10-18T06:30:00");
        qsoBody.put("freqMhz", 7.074);
        qsoBody.put("rstSent", "599");
        qsoBody.put("rstRecv", "599");
        qsoBody.put("txPower", 100);
        qsoBody.put("remark", "这是内部备注，不该出现在公开页");
        JsonNode qso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qsoBody, token);
        assertEquals(200, qso.get("code").asInt(), qso.toString());
        return new Fixture(stationId, logbookId, qso.get("data").get("publicToken").asText());
    }

    private long createStation(String token, String callsign) throws Exception {
        // 第二个用例会配置不同呼号；同一个呼号重复配置时忽略失败即可
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), token);

        Map<String, Object> body = new HashMap<>();
        body.put("name", "公开测试台站");
        body.put("callsign", callsign);
        body.put("grid", "OL78VR");
        body.put("latitude", 29.208333);
        body.put("longitude", 116.75);
        body.put("qth", "江西省示例城市市");
        body.put("address", "江西省示例城市市某某路 1 号");
        JsonNode station = call(HttpMethod.POST, "/api/stations", body, token);
        assertEquals(200, station.get("code").asInt(), station.toString());
        return station.get("data").get("id").asLong();
    }

    private boolean containsLogbook(JsonNode array, long id) {
        for (JsonNode n : array) {
            if (n.get("id").asLong() == id) {
                return true;
            }
        }
        return false;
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
}
