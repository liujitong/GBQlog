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
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确认/签收链接与 SMTP 邮件设置。
 *
 * <p>确认通联与卡片签收拆成两个独立链接后，链接由后端用 {@code GBQLOG_PUBLIC_URL}
 * 拼完整地址；SMTP 配置优先来自「系统管理」（app_setting），其次环境变量，
 * 都没有时发送要给出明确提示而不是假装成功。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqloglink;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "gbqlog.public-base-url=http://192.0.2.10:8088",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class QsoLinkFlowTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("公开链接：确认与签收各一条，地址由后端拼完整")
    void publicLinks() throws Exception {
        String token = login();
        long qsoId = createQso(token, "BG2LINK");

        JsonNode links = call(HttpMethod.GET, "/api/qso/" + qsoId + "/public-links", null, token);
        assertEquals(200, links.get("code").asInt(), links.toString());
        String confirmUrl = links.get("data").get("confirmUrl").asText();
        String signUrl = links.get("data").get("signUrl").asText();

        assertTrue(confirmUrl.startsWith("http://192.0.2.10:8088/public/qso/"),
                "确认链接应是后端拼出的完整地址：" + confirmUrl);
        assertEquals(confirmUrl + "/card", signUrl, "签收链接 = 确认链接 + /card");
        assertFalse(confirmUrl.contains("localhost"), "链接不应是 localhost");
    }

    @Test
    @DisplayName("发送链接：SMTP 未配置给 503 提示；配置后走真实 SMTP（坏配置给 500）")
    void sendLink() throws Exception {
        String token = login();
        long qsoId = createQso(token, "BG2SEND");

        JsonNode badMail = call(HttpMethod.POST, "/api/qso/" + qsoId + "/send-link",
                Map.of("email", "not-an-email", "kind", "confirm"), token);
        assertEquals(400, badMail.get("code").asInt(), "非法邮箱应被拒绝：" + badMail);

        // 未配置 SMTP：明确说「邮件服务尚未配置」，而不是假装发送成功
        JsonNode none = call(HttpMethod.POST, "/api/qso/" + qsoId + "/send-link",
                Map.of("email", "om@example.com", "kind", "sign"), token);
        assertEquals(503, none.get("code").asInt(), "未配置 SMTP 应返回 503：" + none);
        assertTrue(none.get("message").asText().contains("SMTP"), "提示里应指到 SMTP 配置：" + none);

        // 保存一份（指向本机不可能连通的端口）→ 变成真实的发送失败
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("host", "127.0.0.1");
        cfg.put("port", "1");
        cfg.put("username", "user");
        cfg.put("password", "secret");
        cfg.put("from", "gbqlog@test.local");
        cfg.put("ssl", "false");
        JsonNode saved = call(HttpMethod.PUT, "/api/admin/mail-settings", cfg, token);
        assertEquals(200, saved.get("code").asInt(), saved.toString());
        assertEquals("DB", saved.get("data").get("source").asText(), "应显示来源为系统管理配置");
        assertTrue(saved.get("data").get("configured").asBoolean(), "保存后应视为已配置");
        assertTrue(saved.get("data").get("passwordSet").asBoolean(), "应显示密码已设置");
        assertFalse(saved.toString().contains("secret"), "状态接口绝不能回显明文密码");

        JsonNode failed = call(HttpMethod.POST, "/api/qso/" + qsoId + "/send-link",
                Map.of("email", "om@example.com", "kind", "confirm"), token);
        assertEquals(500, failed.get("code").asInt(), "SMTP 连不上应返回 500：" + failed);

        // 清掉配置，恢复「未配置」状态
        Map<String, Object> clear = new HashMap<>(cfg);
        clear.put("host", "");
        clear.put("password", "-");
        call(HttpMethod.PUT, "/api/admin/mail-settings", clear, token);
        JsonNode back = call(HttpMethod.GET, "/api/admin/mail-settings", null, token);
        assertEquals("NONE", back.get("data").get("source").asText(), "清除后应回到未配置");
    }

    // ---------------- helpers ----------------

    private long createQso(String token, String callsign) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), token);
        Map<String, Object> st = new HashMap<>();
        st.put("name", "链接测试台站");
        st.put("callsign", callsign);
        st.put("grid", "OL78VR");
        st.put("latitude", 29.208333);
        st.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, token);
        long stationId = station.get("data").get("id").asLong();

        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        long logbookId = -1;
        for (JsonNode n : logbooks.get("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                logbookId = n.get("id").asLong();
                break;
            }
        }
        assertTrue(logbookId > 0, "建台站后应自动生成日志簿");

        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("callsign", "BG5IOW");
        qso.put("mode", "FT8");
        qso.put("qsoTimeUtc", "2026-10-22T06:30:00");
        qso.put("freqMhz", 7.074);
        qso.put("band", "40m");
        qso.put("rstSent", "599");
        qso.put("rstRecv", "599");
        qso.put("txPower", 100);
        qso.put("email", "om@example.com");
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, created.get("code").asInt(), created.toString());
        return created.get("data").get("id").asLong();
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
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful() || res.getStatusCode().value() >= 400,
                "HTTP 状态异常：" + res.getStatusCode());
        return json.readTree(res.getBody());
    }
}
