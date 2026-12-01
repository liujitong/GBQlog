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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 首次安装向导：status 探测、接管默认管理员、初始化完成后拒绝重复初始化。
 *
 * <p>跑内存 H2 + 真实 Flyway 迁移。启动后 StartupInitializer 会创建
 * admin/admin123，因此 status 应判定「未初始化」；initialize 接管该账号后
 * status 变为已初始化，再用旧密码登录应当失败、新密码应当成功。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogsetup;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class SetupFlowIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode post(String path, Map<String, Object> body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> resp = rest.postForEntity(path, new HttpEntity<>(body, headers), String.class);
        return json.readTree(resp.getBody());
    }

    @Test
    @DisplayName("未初始化时向导接管默认管理员，之后拒绝重复初始化")
    void setupFlow() throws Exception {
        // 1. 启动后：admin/admin123 是默认管理员 → 未初始化
        ResponseEntity<String> st = rest.getForEntity("/api/setup/status", String.class);
        assertEquals(200, st.getStatusCode().value());
        JsonNode status = json.readTree(st.getBody()).path("data");
        assertFalse(status.path("initialized").asBoolean(), "默认密码管理员存在时应判定未初始化");
        assertEquals(1, status.path("userCount").asLong());

        // 2. 匿名创建管理员：接管默认账号
        JsonNode init = post("/api/setup/initialize", Map.of(
                "username", "bg2abc",
                "password", "StrongPass#2026",
                "nickname", "主控",
                "email", ""));
        assertEquals(200, init.path("code").asInt(), init.toString());
        JsonNode data = init.path("data");
        assertFalse(data.path("accessToken").asText().isEmpty(), "初始化应直接返回登录态");
        assertEquals("SYSTEM_ADMIN", data.path("user").path("role").asText());
        assertEquals("bg2abc", data.path("user").path("username").asText());

        // 3. status 变为已初始化；重复初始化被拒绝
        ResponseEntity<String> st2 = rest.getForEntity("/api/setup/status", String.class);
        assertTrue(json.readTree(st2.getBody()).path("data").path("initialized").asBoolean());
        JsonNode again = post("/api/setup/initialize", Map.of(
                "username", "another", "password", "AnotherPass#1"));
        assertEquals(400, again.path("code").asInt(), again.toString());

        // 4. 旧默认密码失效，新密码可登录
        JsonNode oldLogin = post("/api/auth/login", Map.of("username", "admin", "password", "admin123"));
        assertEquals(401, oldLogin.path("code").asInt(), "默认账号应已被改名，admin 不存在");
        JsonNode newLogin = post("/api/auth/login", Map.of("username", "bg2abc", "password", "StrongPass#2026"));
        assertEquals(200, newLogin.path("code").asInt(), newLogin.toString());
        String token = newLogin.path("data").path("accessToken").asText();
        assertNotNull(token);

        // 5. import-sql 在 H2 上明确拒绝（仅支持 MySQL）
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.MULTIPART_FORM_DATA);
        h.setBearerAuth(token);
        org.springframework.util.LinkedMultiValueMap<String, Object> parts = new org.springframework.util.LinkedMultiValueMap<>();
        parts.add("file", new org.springframework.core.io.ByteArrayResource(
                "DELETE FROM qso;".getBytes()) {
            @Override
            public String getFilename() {
                return "data.sql";
            }
        });
        ResponseEntity<String> imp = rest.postForEntity(
                "/api/setup/import-sql", new HttpEntity<>(parts, h), String.class);
        JsonNode impBody = json.readTree(imp.getBody());
        assertEquals(400, impBody.path("code").asInt(), impBody.toString());
        assertTrue(impBody.path("message").asText().contains("MySQL"));
    }
}
