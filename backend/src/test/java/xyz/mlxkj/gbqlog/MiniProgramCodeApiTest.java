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
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.service.WechatMiniProgramClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogmpcode;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
                "gbqlog.upload-dir=target/test-uploads-mpcode",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class MiniProgramCodeApiTest {

    private static final byte[] PNG = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4, 5, 6, 7, 8};

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AppProperties props;

    @MockBean
    private WechatMiniProgramClient wechatClient;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        reset(wechatClient);
        when(wechatClient.fetchAccessToken())
                .thenReturn(new WechatMiniProgramClient.WechatToken("mock-access-token", 7200));
        when(wechatClient.fetchUnlimitedCode(anyString(), anyString())).thenReturn(PNG);
    }

    @Test
    @DisplayName("小程序码：短码生成、scene 解析与确认/签收跳转闭环；未配置时明确拒绝")
    void miniProgramCodes() throws Exception {
        String admin = login();

        JsonNode cfg = call(HttpMethod.GET, "/api/meta/config", null, null);
        assertTrue(cfg.path("data").path("miniprogramEnabled").asBoolean(), cfg.toString());

        long adminId = jdbc.queryForObject("SELECT id FROM app_user WHERE username='admin'", Long.class);
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2MPA", "userId", adminId), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/stations",
                Map.of("name", "小程序测试台", "callsign", "BG2MPA", "grid", "OL78VR"),
                admin).path("code").asInt());
        long logbookId = jdbc.queryForObject("SELECT id FROM logbook WHERE callsign='BG2MPA'", Long.class);

        JsonNode createdQso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", Map.of(
                "logbookId", logbookId,
                "callsign", "JA1MPC",
                "mode", "FT8",
                "qsoTimeUtc", "2026-10-18T06:30:00",
                "freqMhz", 7.074,
                "rstSent", "599",
                "rstRecv", "599",
                "txPower", 100), admin);
        assertEquals(200, createdQso.path("code").asInt(), createdQso.toString());
        long qsoId = createdQso.path("data").path("id").asLong();

        // 1) 通联确认小程序码
        JsonNode confirmCode = call(HttpMethod.POST, "/api/qso/" + qsoId + "/miniprogram-code",
                Map.of("kind", "confirm"), admin);
        assertEquals(200, confirmCode.path("code").asInt(), confirmCode.toString());
        String scene = confirmCode.path("data").path("scene").asText();
        assertTrue(scene.matches("[a-z0-9]{10}"), scene);
        assertEquals("pages/gateway/gateway", confirmCode.path("data").path("page").asText());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM mp_link WHERE code=? AND target_type='QSO_CONFIRM'", Integer.class, scene));

        JsonNode resolved = call(HttpMethod.GET, "/api/public/mp/resolve?scene=" + scene, null, null);
        assertEquals(200, resolved.path("code").asInt(), resolved.toString());
        assertEquals("confirm", resolved.path("data").path("type").asText());
        assertTrue(resolved.path("data").path("route").asText().startsWith("/pages/confirm/confirm?token="));
        String qsoToken = resolved.path("data").path("token").asText();
        JsonNode qsoView = call(HttpMethod.GET, "/api/public/qso/" + qsoToken, null, null);
        assertEquals(200, qsoView.path("code").asInt(), qsoView.toString());
        assertEquals("JA1MPC", qsoView.path("data").path("callsign").asText());

        // 2) 通联页卡片签收小程序码
        JsonNode cardModeCode = call(HttpMethod.POST, "/api/qso/" + qsoId + "/miniprogram-code",
                Map.of("kind", "sign"), admin);
        assertEquals(200, cardModeCode.path("code").asInt(), cardModeCode.toString());
        String cardModeScene = cardModeCode.path("data").path("scene").asText();
        JsonNode resolvedQsoCard = call(HttpMethod.GET, "/api/public/mp/resolve?scene=" + cardModeScene, null, null);
        assertEquals("qso-card", resolvedQsoCard.path("data").path("type").asText());
        assertTrue(resolvedQsoCard.path("data").path("route").asText().contains("mode=card"));

        // 3) 独立 QSL 卡片签收小程序码（eyeball 卡）
        String imgName = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png";
        Path imgPath = Path.of("target", "test-uploads-mpcode", "qsl", imgName);
        Files.createDirectories(imgPath.getParent());
        Files.write(imgPath, PNG);
        jdbc.update("INSERT INTO qsl_image(code,name,image_url,note,created_at,updated_at) "
                + "VALUES ('TMP1','test','/api/public/qsl-image/" + imgName + "','test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        JsonNode card = call(HttpMethod.POST, "/api/qsl", Map.of(
                "logbookId", logbookId, "direction", "OUT", "status", "SENT",
                "contactCallsign", "JA1MPC", "qslVia", "B", "imageCode", "TMP1"), admin);
        assertEquals(200, card.path("code").asInt(), card.toString());
        long cardId = card.path("data").path("id").asLong();

        JsonNode signCode = call(HttpMethod.POST, "/api/qsl/" + cardId + "/miniprogram-code", null, admin);
        assertEquals(200, signCode.path("code").asInt(), signCode.toString());
        String signScene = signCode.path("data").path("scene").asText();
        JsonNode resolvedCard = call(HttpMethod.GET, "/api/public/mp/resolve?scene=" + signScene, null, null);
        assertEquals(200, resolvedCard.path("code").asInt(), resolvedCard.toString());
        assertEquals("card", resolvedCard.path("data").path("type").asText());
        String cardToken = resolvedCard.path("data").path("token").asText();
        assertTrue(resolvedCard.path("data").path("route").asText().startsWith("/pages/card-sign/card-sign?token="));
        JsonNode cardView = call(HttpMethod.GET, "/api/public/card/" + cardToken, null, null);
        assertEquals(200, cardView.path("code").asInt(), cardView.toString());
        assertEquals("JA1MPC", cardView.path("data").path("contactCallsign").asText());

        // 4) 无效/过期短码
        JsonNode unknown = call(HttpMethod.GET, "/api/public/mp/resolve?scene=zzzzzzzzzz", null, null);
        assertEquals(404, unknown.path("code").asInt(), unknown.toString());
        JsonNode malformed = call(HttpMethod.GET, "/api/public/mp/resolve?scene=bad!", null, null);
        assertEquals(404, malformed.path("code").asInt(), malformed.toString());
        jdbc.update("UPDATE mp_link SET expires_at = DATEADD('DAY', -1, CURRENT_TIMESTAMP) WHERE code = ?", signScene);
        JsonNode expired = call(HttpMethod.GET, "/api/public/mp/resolve?scene=" + scene, null, null);
        assertEquals(200, expired.path("code").asInt(), "另一个短码不应受过期影响：" + expired);
        JsonNode expiredCard = call(HttpMethod.GET, "/api/public/mp/resolve?scene=" + signScene, null, null);
        assertEquals(404, expiredCard.path("code").asInt(), expiredCard.toString());

        // 5) 未配置 AppID/AppSecret 时明确拒绝；配置读取自 AppProperties
        String oldSecret = props.getWechat().getMiniProgram().getAppSecret();
        try {
            props.getWechat().getMiniProgram().setAppSecret("");
            JsonNode disabledCfg = call(HttpMethod.GET, "/api/meta/config", null, null);
            assertFalse(disabledCfg.path("data").path("miniprogramEnabled").asBoolean());
            JsonNode denied = call(HttpMethod.POST, "/api/qso/" + qsoId + "/miniprogram-code",
                    Map.of("kind", "confirm"), admin);
            assertEquals(400, denied.path("code").asInt(), denied.toString());
            assertTrue(denied.path("message").asText().contains("未配置"), denied.toString());
        } finally {
            props.getWechat().getMiniProgram().setAppSecret(oldSecret);
        }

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