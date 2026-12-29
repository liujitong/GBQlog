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
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogcard;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.public-base-url=http://192.0.2.10:8088",
                "gbqlog.upload-dir=target/test-uploads-publiccard",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class PublicCardSignTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("卡片签收链接绑定 qsl_card：无 QSO 的 eyeball 卡也能签收")
    void eyeballCardCanBeSignedByCardLink() throws Exception {
        String admin = login();
        long adminId = jdbc.queryForObject("SELECT id FROM app_user WHERE username='admin'", Long.class);
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2CARD", "userId", adminId), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/stations",
                Map.of("name", "卡片测试台", "callsign", "BG2CARD", "grid", "OL78VR"),
                admin).path("code").asInt());
        long logbookId = jdbc.queryForObject("SELECT id FROM logbook WHERE callsign='BG2CARD'", Long.class);

        String imgName = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png";
        Path imgPath = Path.of("target", "test-uploads-publiccard", "qsl", imgName);
        Files.createDirectories(imgPath.getParent());
        Files.write(imgPath, new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4, 5, 6, 7, 8});
        jdbc.update("INSERT INTO qsl_image(code,name,image_url,note,created_at,updated_at) "
                        + "VALUES ('TCARD1','test','/api/public/qsl-image/" + imgName + "','test',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        JsonNode created = call(HttpMethod.POST, "/api/qsl", Map.of(
                "logbookId", logbookId, "direction", "OUT", "status", "SENT",
                "contactCallsign", "JA1CARD", "qslVia", "B", "imageCode", "TCARD1"), admin);
        assertEquals(200, created.path("code").asInt(), created.toString());
        long cardId = created.path("data").path("id").asLong();

        JsonNode link = call(HttpMethod.GET, "/api/qsl/" + cardId + "/public-link", null, admin);
        assertEquals(200, link.path("code").asInt(), link.toString());
        String signUrl = link.path("data").path("signUrl").asText();
        assertTrue(signUrl.contains("/public/card/"), signUrl);
        String token = signUrl.substring(signUrl.lastIndexOf('/') + 1);

        JsonNode view = call(HttpMethod.GET, "/api/public/card/" + token, null, null);
        assertEquals(200, view.path("code").asInt(), view.toString());
        assertTrue(view.path("data").path("eyeball").asBoolean());
        assertEquals("BG2CARD", view.path("data").path("stationCallsign").asText());
        assertEquals("Japan", view.path("data").path("contactCountry").asText());
        assertEquals("日本", view.path("data").path("contactCountryZh").asText());
        assertTrue(view.path("data").path("contactFlag").asText().contains("🇯🇵")
                || !view.path("data").path("contactFlag").asText().isBlank(), "卡片签收页应返回收件呼号旗帜");
        assertTrue(!view.path("data").path("contactSubdivision").asText().isBlank(), "日本呼号应返回呼号区");
        assertEquals("China", view.path("data").path("stationCountry").asText());

        JsonNode signed = call(HttpMethod.POST, "/api/public/card/" + token + "/sign",
                Map.of("callsign", "JA1CARD", "qslVia", "D", "note", "eyeball"), null);
        assertEquals(200, signed.path("code").asInt(), signed.toString());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, signed_by, note, qsl_via FROM qsl_card WHERE id = ?", cardId);
        assertEquals("SIGNED", row.get("status"));
        assertEquals("JA1CARD", row.get("signed_by"));
        // 签收窗口不允许改发卡方式：卡片登记 B，对方传入 D 也必须保持 B
        assertEquals("B", row.get("qsl_via"));
        assertTrue(String.valueOf(row.get("note")).contains("eyeball"));
        // 没有 QSO 时不能凭空创建 QSO
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM qso WHERE logbook_id = ?", Integer.class, logbookId));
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
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}
