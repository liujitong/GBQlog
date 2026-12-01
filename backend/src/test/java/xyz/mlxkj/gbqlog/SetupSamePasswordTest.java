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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向导完成后不能因为「密码恰好等于出厂默认」又被判成未初始化。
 *
 * <p>部署环境常常把 {@code GBQLOG_ADMIN_PASSWORD} 配成 admin123，操作者在向导里沿用同一串；
 * 旧逻辑只看「密码是否仍是 admin123」，于是向导走完、刷新页面又被弹回向导，
 * 形成死循环。现在以 {@code setup.completed} 标记为准。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogsetupsame;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class SetupSamePasswordTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode post(String path, Map<String, Object> body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
        return json.readTree(resp.getBody());
    }

    @Test
    @DisplayName("向导密码与出厂默认相同：完成后 status 仍为已初始化，不反复弹向导")
    void sameAsFactoryDefaultStillCountsAsInitialized() throws Exception {
        JsonNode before = json.readTree(rest.getForEntity("/api/setup/status", String.class).getBody())
                .path("data");
        assertFalse(before.path("initialized").asBoolean(), "默认密码时应先判未初始化");

        JsonNode init = post("/api/setup/initialize", Map.of(
                "username", "admin",
                "password", "admin123",
                "nickname", "管理员",
                "email", ""));
        assertEquals(200, init.path("code").asInt(), init.toString());

        JsonNode after = json.readTree(rest.getForEntity("/api/setup/status", String.class).getBody())
                .path("data");
        assertTrue(after.path("initialized").asBoolean(),
                "向导走完后即使密码等于出厂默认也必须算已初始化：" + after);

        JsonNode again = post("/api/setup/initialize", Map.of(
                "username", "another", "password", "AnotherPass#1"));
        assertEquals(400, again.path("code").asInt(), "已初始化后不允许重复初始化：" + again);

        JsonNode login = post("/api/auth/login", Map.of("username", "admin", "password", "admin123"));
        assertEquals(200, login.path("code").asInt(), login.toString());
    }
}