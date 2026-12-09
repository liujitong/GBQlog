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

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogdashboard;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.public-base-url=http://192.0.2.10:8088",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class DashboardOverviewTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("仪表板：管理员有系统指标，普通用户只有聚合数据，匿名拒绝")
    void dashboardRespectsAdminBoundary() throws Exception {
        JsonNode anonymous = call(HttpMethod.GET, "/api/dashboard/overview", null, null);
        assertTrue(anonymous.path("code").asInt() == 401 || anonymous.path("code").asInt() == 403,
                anonymous.toString());

        String admin = login("admin", "admin123");
        JsonNode adminView = call(HttpMethod.GET, "/api/dashboard/overview", null, admin);
        assertEquals(200, adminView.path("code").asInt(), adminView.toString());
        JsonNode adminData = adminView.path("data");
        assertTrue(adminData.path("admin").asBoolean());
        assertNotNull(adminData.path("system"));
        assertTrue(adminData.path("system").path("resources").has("cpuPercent"));
        assertTrue(adminData.path("system").path("resources").path("host").has("os"));
        assertFalse(adminData.path("system").path("resources").path("host").has("hostname"),
                "不得输出 hostname");
        assertFalse(adminData.path("system").path("resources").path("host").has("ip"),
                "不得输出 IP");
        assertFalse(adminView.toString().contains("GBQLOG_"), "不得泄露环境变量");

        long userId = register("dashuser");
        String user = login("dashuser", "UserPass#2026");
        JsonNode userView = call(HttpMethod.GET, "/api/dashboard/overview", null, user);
        assertEquals(200, userView.path("code").asInt(), userView.toString());
        JsonNode userData = userView.path("data");
        assertFalse(userData.path("admin").asBoolean());
        assertTrue(userData.path("system").isNull() || userData.path("system").isMissingNode(),
                "普通用户不得拿到系统指标: " + userView);
        assertTrue(userData.path("data").path("processing").isNull()
                || userData.path("data").path("processing").isMissingNode(), "普通用户不得拿到全局审计处理量");
        assertFalse(userData.path("data").has("users"), "普通用户不得拿到用户总数");
        assertTrue(userId > 0);
    }

    private long register(String username) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", "UserPass#2026");
        body.put("nickname", username);
        body.put("email", username + "@gbqlog.test");
        JsonNode res = call(HttpMethod.POST, "/api/auth/register", body, null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("user").path("id").asLong();
    }

    private String login(String username, String password) throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/auth/login",
                Map.of("username", username, "password", password, "encrypted", false), null);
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