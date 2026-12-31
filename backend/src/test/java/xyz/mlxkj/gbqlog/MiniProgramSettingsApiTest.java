package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import xyz.mlxkj.gbqlog.service.WechatMiniProgramClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogmpsettings;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.wechat.mini-program.app-id=wx-test-appid",
                "gbqlog.wechat.mini-program.app-secret=test-secret",
                "gbqlog.upload-dir=target/test-uploads-mpsettings",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class MiniProgramSettingsApiTest {

    private static final byte[] PNG = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4, 5, 6, 7, 8};

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @MockBean
    private WechatMiniProgramClient wechatClient;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM app_setting WHERE setting_key LIKE 'wxmp.%'");
        reset(wechatClient);
        when(wechatClient.fetchAccessToken())
                .thenReturn(new WechatMiniProgramClient.WechatToken("mock-access-token", 7200));
        when(wechatClient.fetchUnlimitedCode(anyString(), anyString())).thenReturn(PNG);
        when(wechatClient.fetchUrlLink(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("https://wxaurl.cn/mock-link");
    }

    @Test
    @DisplayName("网页端小程序配置：保存/校验/脱敏，微信内自动跳小程序 URL Link，停用与测试生码")
    void miniProgramSettingsAndWechatEntry() throws Exception {
        String admin = login();

        // 0) 默认读环境变量，管理端不回显 AppSecret
        JsonNode initial = call(HttpMethod.GET, "/api/admin/miniprogram-settings", null, admin);
        assertEquals(200, initial.path("code").asInt(), initial.toString());
        JsonNode initialData = initial.path("data");
        assertFalse(initialData.has("appSecret"), "管理端接口不应返回 AppSecret 字段");
        assertTrue(initialData.path("hasAppSecret").asBoolean());
        assertEquals("ENV", initialData.path("source").asText());
        assertTrue(initialData.path("available").asBoolean());
        assertEquals("wx-test-appid", initialData.path("appId").asText());

        // 1) 格式校验
        assertEquals(400, call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("appId", "bad-appid", "enabled", "true"), admin).path("code").asInt());
        assertEquals(400, call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("width", "100"), admin).path("code").asInt());
        assertEquals(400, call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("envVersion", "prod"), admin).path("code").asInt());
        assertEquals(400, call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("page", "../pages/evil"), admin).path("code").asInt());

        // 2) 保存有效配置：存 app_setting，立即生效，响应与审计不泄露 secret
        Map<String, String> body = new LinkedHashMap<>();
        body.put("enabled", "true");
        body.put("wechatRedirect", "true");
        body.put("appId", "wx1234567890abcdef");
        body.put("appSecret", "new-secret-value");
        body.put("width", "520");
        body.put("envVersion", "trial");
        body.put("page", "/pages/gateway/gateway");
        JsonNode saved = call(HttpMethod.PUT, "/api/admin/miniprogram-settings", body, admin);
        assertEquals(200, saved.path("code").asInt(), saved.toString());
        JsonNode savedData = saved.path("data");
        assertTrue(savedData.path("enabled").asBoolean());
        assertTrue(savedData.path("configured").asBoolean());
        assertTrue(savedData.path("available").asBoolean());
        assertTrue(savedData.path("appSecretFromDb").asBoolean());
        assertFalse(savedData.has("appSecret"));
        assertEquals("wx1234567890abcdef", savedData.path("appId").asText());
        assertEquals("pages/gateway/gateway", savedData.path("page").asText());
        assertEquals("trial", savedData.path("envVersion").asText());
        assertEquals(520, savedData.path("width").asInt());
        assertEquals("DB", savedData.path("source").asText());
        assertFalse(saved.toString().contains("new-secret-value"), "保存响应不应包含 AppSecret 明文");
        assertEquals("new-secret-value", jdbc.queryForObject(
                "SELECT setting_value FROM app_setting WHERE setting_key='wxmp.appSecret'", String.class));
        String auditDetail = jdbc.queryForObject(
                "SELECT detail FROM audit_log WHERE action='MINIPROGRAM_SETTINGS_SAVE' ORDER BY id DESC LIMIT 1",
                String.class);
        assertFalse(String.valueOf(auditDetail).contains("new-secret-value"), "审计日志不应记录 AppSecret");

        // 3) 公开 meta 反映启用与自动跳转配置
        JsonNode cfg = call(HttpMethod.GET, "/api/meta/config", null, null);
        assertTrue(cfg.path("data").path("miniprogramEnabled").asBoolean(), cfg.toString());
        assertTrue(cfg.path("data").path("miniprogramWechatRedirect").asBoolean(), cfg.toString());

        // 4) 准备通联，获取公开令牌
        long adminId = jdbc.queryForObject("SELECT id FROM app_user WHERE username='admin'", Long.class);
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2MPS", "userId", adminId), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/stations",
                Map.of("name", "小程序设置台", "callsign", "BG2MPS", "grid", "OL78VR"),
                admin).path("code").asInt());
        long logbookId = jdbc.queryForObject("SELECT id FROM logbook WHERE callsign='BG2MPS'", Long.class);
        JsonNode createdQso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", Map.of(
                "logbookId", logbookId,
                "callsign", "JA1MPS",
                "mode", "FT8",
                "qsoTimeUtc", "2026-10-18T06:30:00",
                "freqMhz", 7.074,
                "rstSent", "599",
                "rstRecv", "599",
                "txPower", 100), admin);
        assertEquals(200, createdQso.path("code").asInt(), createdQso.toString());
        long qsoId = createdQso.path("data").path("id").asLong();
        JsonNode links = call(HttpMethod.GET, "/api/qso/" + qsoId + "/public-links", null, admin);
        assertEquals(200, links.path("code").asInt(), links.toString());
        String confirmUrl = links.path("data").path("confirmUrl").asText();
        String qsoToken = confirmUrl.substring(confirmUrl.lastIndexOf('/') + 1);
        assertTrue(qsoToken.matches("[A-Za-z0-9_-]+"), qsoToken);

        // 5) 微信内自动拉起：通联确认 / 通联卡片签收
        JsonNode entry = call(HttpMethod.GET,
                "/api/public/qso/" + qsoToken + "/wechat-entry?mode=confirm", null, null);
        assertEquals(200, entry.path("code").asInt(), entry.toString());
        assertEquals("https://wxaurl.cn/mock-link", entry.path("data").path("urlLink").asText());
        verify(wechatClient, times(1)).fetchUrlLink(
                eq("mock-access-token"), eq("pages/confirm/confirm"), eq("token=" + qsoToken), eq(30));
        // 同一令牌缓存，不重复消耗 URL Link 生成配额
        JsonNode entryAgain = call(HttpMethod.GET,
                "/api/public/qso/" + qsoToken + "/wechat-entry?mode=confirm", null, null);
        assertEquals(200, entryAgain.path("code").asInt(), entryAgain.toString());
        verify(wechatClient, times(1)).fetchUrlLink(anyString(), anyString(), anyString(), anyInt());

        JsonNode cardModeEntry = call(HttpMethod.GET,
                "/api/public/qso/" + qsoToken + "/wechat-entry?mode=card", null, null);
        assertEquals(200, cardModeEntry.path("code").asInt(), cardModeEntry.toString());
        verify(wechatClient, times(1)).fetchUrlLink(
                eq("mock-access-token"), eq("pages/confirm/confirm"),
                eq("token=" + qsoToken + "&mode=card"), eq(30));

        // 无效令牌不会触发生成
        JsonNode invalid = call(HttpMethod.GET,
                "/api/public/qso/not-a-valid-token/wechat-entry?mode=confirm", null, null);
        assertEquals(400, invalid.path("code").asInt(), invalid.toString());

        // 6) 独立 QSL 卡片签收（eyeball 卡）
        String imgName = "cccccccccccccccccccccccccccccccc.png";
        Path imgPath = Path.of("target", "test-uploads-mpsettings", "qsl", imgName);
        Files.createDirectories(imgPath.getParent());
        Files.write(imgPath, PNG);
        jdbc.update("INSERT INTO qsl_image(code,name,image_url,note,created_at,updated_at) "
                + "VALUES ('TMP2','test','/api/public/qsl-image/" + imgName + "','test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        JsonNode card = call(HttpMethod.POST, "/api/qsl", Map.of(
                "logbookId", logbookId, "direction", "OUT", "status", "SENT",
                "contactCallsign", "JA1MPS", "qslVia", "B", "imageCode", "TMP2"), admin);
        assertEquals(200, card.path("code").asInt(), card.toString());
        long cardId = card.path("data").path("id").asLong();
        JsonNode cardLink = call(HttpMethod.GET, "/api/qsl/" + cardId + "/public-link", null, admin);
        assertEquals(200, cardLink.path("code").asInt(), cardLink.toString());
        String signUrl = cardLink.path("data").path("signUrl").asText();
        String cardToken = signUrl.substring(signUrl.lastIndexOf('/') + 1);
        JsonNode cardEntry = call(HttpMethod.GET,
                "/api/public/card/" + cardToken + "/wechat-entry", null, null);
        assertEquals(200, cardEntry.path("code").asInt(), cardEntry.toString());
        verify(wechatClient, times(1)).fetchUrlLink(
                eq("mock-access-token"), eq("pages/card-sign/card-sign"), eq("token=" + cardToken), eq(30));

        // 7) 关闭微信内自动跳转：网页确认接口不受影响，仅禁用 URL Link
        JsonNode redirectOff = call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("wechatRedirect", "false"), admin);
        assertEquals(200, redirectOff.path("code").asInt(), redirectOff.toString());
        JsonNode cfg2 = call(HttpMethod.GET, "/api/meta/config", null, null);
        assertTrue(cfg2.path("data").path("miniprogramEnabled").asBoolean());
        assertFalse(cfg2.path("data").path("miniprogramWechatRedirect").asBoolean());
        assertEquals(400, call(HttpMethod.GET,
                "/api/public/qso/" + qsoToken + "/wechat-entry?mode=confirm", null, null).path("code").asInt());
        assertEquals(200, call(HttpMethod.GET, "/api/public/qso/" + qsoToken, null, null).path("code").asInt());

        // 8) 停用小程序：小程序码与直达链接均拒绝，网页流程仍可用
        JsonNode disabled = call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("enabled", "false"), admin);
        assertEquals(200, disabled.path("code").asInt(), disabled.toString());
        JsonNode cfg3 = call(HttpMethod.GET, "/api/meta/config", null, null);
        assertFalse(cfg3.path("data").path("miniprogramEnabled").asBoolean());
        assertFalse(cfg3.path("data").path("miniprogramWechatRedirect").asBoolean());
        JsonNode mpCodeDenied = call(HttpMethod.POST, "/api/qso/" + qsoId + "/miniprogram-code",
                Map.of("kind", "confirm"), admin);
        assertEquals(400, mpCodeDenied.path("code").asInt(), mpCodeDenied.toString());

        // 9) 重新启用后测试生码；响应不含 AppSecret
        assertEquals(200, call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("enabled", "true", "wechatRedirect", "true"), admin).path("code").asInt());
        JsonNode tested = call(HttpMethod.POST, "/api/admin/miniprogram-settings/test", null, admin);
        assertEquals(200, tested.path("code").asInt(), tested.toString());
        assertTrue(tested.path("data").path("ok").asBoolean());
        assertTrue(tested.path("data").path("dataUrl").asText().startsWith("data:image/png;base64,"));
        assertFalse(tested.toString().contains("new-secret-value"), "测试生码响应不应包含 AppSecret");
        verify(wechatClient, times(1)).fetchUnlimitedCode(eq("mock-access-token"), eq("gbqtest"));

        // 10) 清除数据库密钥后回落环境变量；配置状态与来源同步变化
        JsonNode cleared = call(HttpMethod.PUT, "/api/admin/miniprogram-settings",
                Map.of("clearSecret", "true"), admin);
        assertEquals(200, cleared.path("code").asInt(), cleared.toString());
        assertFalse(cleared.path("data").path("appSecretFromDb").asBoolean());
        assertTrue(cleared.path("data").path("hasAppSecret").asBoolean());
        assertTrue(cleared.path("data").path("configured").asBoolean());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_setting WHERE setting_key='wxmp.appSecret'", Integer.class));
    }

    private String login() throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/auth/login",
                Map.of("username", "admin", "password", "admin123", "encrypted", false), null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("accessToken").asText();
    }

    private HttpHeaders jsonHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return headers;
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        ResponseEntity<String> res = rest.exchange(path, method,
                new HttpEntity<>(body, jsonHeaders(token)), String.class);
        return json.readTree(res.getBody());
    }
}
