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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 细粒度权限回归：操作员只看自己的 QSO，超级管理员可管本簿，
 * 访客只读，操作员不能越权授权。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogperm;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.auth.allow-registration=true",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class PermissionIsolationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("操作员隔离、访客只读、超级管理员分授权边界")
    void operatorIsolationAndDelegation() throws Exception {
        String admin = login("admin", "admin123");
        long aId = register("permA");
        long bId = register("permB");
        long cId = register("permC");
        // 管理员审批 A/B 为操作员；C 保持访客
        assertEquals(200, call(HttpMethod.PUT, "/api/admin/users/" + aId,
                Map.of("role", "OPERATOR"), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.PUT, "/api/admin/users/" + bId,
                Map.of("role", "OPERATOR"), admin).path("code").asInt());
        assertEquals(200, call(HttpMethod.POST, "/api/callsigns",
                Map.of("callsign", "BG2PERM", "userId", aId), admin).path("code").asInt());

        String a = login("permA", "UserPass#2026");
        assertEquals(200, call(HttpMethod.POST, "/api/stations",
                Map.of("name", "权限测试台", "callsign", "BG2PERM", "grid", "OL78VR"),
                a).path("code").asInt());
        long logbookId = -1;
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, a).path("data")) {
            if ("BG2PERM".equals(n.path("callsign").asText())) {
                logbookId = n.path("id").asLong();
            }
        }
        assertTrue(logbookId > 0);

        // A 是超级管理员，把 B 加为操作员
        String b = login("permB", "UserPass#2026");
        assertEquals(200, call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/members",
                Map.of("userId", bId, "role", "OPERATOR"), a).path("code").asInt());
        // 操作员 B 无授权资格
        assertEquals(403, call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/members",
                Map.of("userId", cId, "role", "VIEWER"), b).path("code").asInt());
        // 超级管理员 A 不能直接授予另一个超级管理员
        assertEquals(403, call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/members",
                Map.of("userId", cId, "role", "SUPER_ADMIN"), a).path("code").asInt());

        JsonNode qa = createQso(a, logbookId, "JA1PERA", "2026-12-01T01:00:00");
        JsonNode qb = createQso(b, logbookId, "JA1PERB", "2026-12-01T02:00:00");
        long qaId = qa.path("data").path("id").asLong();
        long qbId = qb.path("data").path("id").asLong();

        // 各看各的
        assertEquals(2, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, a)
                .path("data").path("total").asInt());
        assertEquals(1, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, b)
                .path("data").path("total").asInt());
        assertEquals(2, call(HttpMethod.GET, "/api/stats/logbook/" + logbookId, null, a)
                .path("data").path("qsoTotal").asInt());
        assertEquals(1, call(HttpMethod.GET, "/api/stats/logbook/" + logbookId, null, b)
                .path("data").path("qsoTotal").asInt());
        // 操作员不能按 id 偷看/删除别人的 QSO
        assertEquals(403, call(HttpMethod.GET, "/api/qso/" + qaId, null, b).path("code").asInt());
        assertEquals(403, call(HttpMethod.DELETE, "/api/qso/" + qaId, null, b).path("code").asInt());
        // 超级管理员看全量
        assertEquals(2, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, a)
                .path("data").path("total").asInt());

        // 访客 C：只读，不能录 QSO
        String c = login("permC", "UserPass#2026");
        assertEquals(200, call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/members",
                Map.of("userId", cId, "role", "VIEWER"), a).path("code").asInt());
        assertEquals(200, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, c)
                .path("code").asInt());
        assertEquals(2, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, c)
                .path("data").path("total").asInt());
        assertEquals(403, call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso",
                qsoBody(logbookId, "JA1PERC", "2026-12-01T03:00:00"), c).path("code").asInt());

        // 全局管理员仍是所有日志簿的超级管理员
        assertEquals(2, call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/qso?size=20", null, admin)
                .path("data").path("total").asInt());
        assertTrue(qaId > 0 && qbId > 0);
    }

    private long register(String username) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("password", "UserPass#2026");
        body.put("nickname", username);
        body.put("email", username + "@gbqlog.test");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/register", body, null);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res.path("data").path("user").path("id").asLong();
    }

    private JsonNode createQso(String token, long logbookId, String call, String time) throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso",
                qsoBody(logbookId, call, time), token);
        assertEquals(200, res.path("code").asInt(), res.toString());
        return res;
    }

    private Map<String, Object> qsoBody(long logbookId, String call, String time) {
        Map<String, Object> q = new HashMap<>();
        q.put("logbookId", logbookId);
        q.put("callsign", call);
        q.put("mode", "CW");
        q.put("qsoTimeUtc", time);
        q.put("freqMhz", 14.02);
        q.put("band", "20m");
        q.put("rstSent", "599");
        q.put("rstRecv", "599");
        q.put("txPower", 100);
        return q;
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
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}