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

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogmail;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class MailBilingualTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("邮件模板：默认中英双语、统一页脚、英文预览、英文保存与恢复")
    void bilingualTemplatesWork() throws Exception {
        String admin = login();
        JsonNode list = call(HttpMethod.GET, "/api/admin/mail-templates", null, admin);
        assertEquals(200, list.path("code").asInt(), list.toString());
        JsonNode templates = list.path("data").path("templates");
        assertTrue(templates.size() >= 7);
        for (JsonNode t : templates) {
            assertTrue(t.hasNonNull("subjectEn"), "缺少英文主题：" + t.path("type"));
            assertTrue(t.hasNonNull("bodyEn"), "缺少英文正文：" + t.path("type"));
            assertTrue(t.path("body").asText().contains("github.com/liujitong/GBQlog"),
                    "中文默认模板缺少 GBQlog 页脚：" + t.path("type"));
            assertTrue(t.path("bodyEn").asText().contains("Generated and sent by"),
                    "英文默认模板缺少英文页脚：" + t.path("type"));
        }
        boolean freq = false;
        for (JsonNode p : list.path("data").path("placeholders")) {
            if ("qsoFreqMhz".equals(p.path("key").asText())) freq = true;
        }
        assertTrue(freq, "占位符缺少 qsoFreqMhz");

        JsonNode preview = call(HttpMethod.GET, "/api/admin/mail-templates/confirm/preview?lang=en", null, admin);
        assertEquals(200, preview.path("code").asInt(), preview.toString());
        assertTrue(preview.path("data").path("body").asText().contains("Contact confirmation"));
        assertTrue(preview.path("data").path("body").asText().contains("Generated and sent by"));

        assertEquals(200, call(HttpMethod.PUT, "/api/admin/mail-templates/confirm",
                Map.of("lang", "en", "subject", "EN TEST SUBJECT", "body", "<p>EN TEST BODY</p>"), admin)
                .path("code").asInt());
        JsonNode afterSave = call(HttpMethod.GET, "/api/admin/mail-templates", null, admin);
        JsonNode confirm = null;
        for (JsonNode t : afterSave.path("data").path("templates")) {
            if ("confirm".equals(t.path("type").asText())) confirm = t;
        }
        assertTrue(confirm != null);
        assertEquals("EN TEST SUBJECT", confirm.path("subjectEn").asText());

        // 自定义模板即使没有页脚，渲染时也必须补上统一页脚
        assertEquals(200, call(HttpMethod.PUT, "/api/admin/mail-templates/confirm",
                Map.of("lang", "zh", "subject", "自定义主题", "body", "<p>自定义模板无页脚</p>"), admin)
                .path("code").asInt());
        JsonNode customPreview = call(HttpMethod.GET, "/api/admin/mail-templates/confirm/preview?lang=zh", null, admin);
        assertTrue(customPreview.path("data").path("body").asText().contains("生成并发送"),
                "自定义模板渲染后必须自动补页脚");

        assertEquals(200, call(HttpMethod.POST, "/api/admin/mail-templates/confirm/reset",
                Map.of("lang", "en"), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/admin/mail-templates/confirm/reset",
                Map.of("lang", "zh"), admin).path("code").asInt());
        JsonNode afterReset = call(HttpMethod.GET, "/api/admin/mail-templates", null, admin);
        assertTrue(!afterReset.toString().contains("EN TEST SUBJECT"), "英文模板恢复默认失败");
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