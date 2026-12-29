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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.81.0 安全加固与快速 QSO 预校验回归：
 * 公开接口白名单收敛、初始化状态信息收敛、管理检查接口鉴权、预校验权限与 DUPE/DXCC。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogsec;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
class SecurityAndPrecheckIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("公开白名单收敛：更新元数据、安装检查与 H2 控制台不再匿名开放")
    void publicEndpointsAreLockedDown() throws Exception {
        ensureInitialized();
        assertEquals(401, status(HttpMethod.GET, "/api/meta/update", null, null));
        ResponseEntity<String> checksBody = exchange(HttpMethod.GET, "/api/setup/checks", null, null);
        assertEquals(403, json.readTree(checksBody.getBody()).get("code").asInt(),
                "匿名访问 setup/checks 应返回 403：" + checksBody.getBody());
        int h2 = status(HttpMethod.GET, "/h2-console/", null, null);
        assertTrue(h2 == 401 || h2 == 403 || h2 == 404, "H2 控制台不应匿名可达，实际 " + h2);

        // 公开元数据白名单仍正常
        assertEquals(200, status(HttpMethod.GET, "/api/meta/config", null, null));
        ResponseEntity<String> site = rest.exchange("/api/meta/site", HttpMethod.GET, HttpEntity.EMPTY, String.class);
        assertEquals(200, site.getStatusCode().value());

        // 初始化后状态隐藏管理员用户名，且只返回必要字段
        ResponseEntity<String> statusRes = rest.exchange("/api/setup/status", HttpMethod.GET, HttpEntity.EMPTY, String.class);
        assertEquals(200, statusRes.getStatusCode().value());
        JsonNode statusData = json.readTree(statusRes.getBody()).get("data");
        assertTrue(statusData.path("initialized").asBoolean(), "初始化完成后应返回已初始化");
        assertFalse(statusData.hasNonNull("adminUsername") && !statusData.get("adminUsername").asText().isBlank(),
                "初始化后不应回显管理员用户名：" + statusData);
    }

    private void ensureInitialized() throws Exception {
        ResponseEntity<String> res = rest.getForEntity("/api/setup/status", String.class);
        JsonNode data = json.readTree(res.getBody()).path("data");
        if (!data.path("initialized").asBoolean()) {
            JsonNode init = call(HttpMethod.POST, "/api/setup/initialize", Map.of(
                    "username", "rootadmin",
                    "password", "RootPass#2026",
                    "nickname", "系统管理员",
                    "email", "root@gbqlog.test"), null);
            assertEquals(200, init.get("code").asInt(), "初始化应成功：" + init);
        }
    }

    @Test
    @DisplayName("预校验：需要登录、返回 DXCC/地区、DUPE 与历史次数")
    void precheckRequiresAuthAndReturnsDxccDupe() throws Exception {
        String token = login();
        JsonNode callRes = call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2TST"), token);
        assertEquals(200, callRes.get("code").asInt(), callRes.toString());

        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "预校验测试台");
        stationBody.put("callsign", "BG2TST");
        stationBody.put("grid", "OL78VR");
        stationBody.put("latitude", 45.75);
        stationBody.put("longitude", 126.65);
        JsonNode station = call(HttpMethod.POST, "/api/stations", stationBody, token);
        assertEquals(200, station.get("code").asInt(), station.toString());
        long logbookId = call(HttpMethod.GET, "/api/logbooks", null, token).get("data").get(0).get("id").asLong();

        // 管理员令牌可通过安装检查
        ResponseEntity<String> checks = exchange(HttpMethod.GET, "/api/setup/checks", null, token);
        assertTrue(checks.getStatusCode().is2xxSuccessful(), "管理员应可访问 setup/checks：" + checks.getBody());

        String path = "/api/logbooks/" + logbookId + "/qso/precheck";

        // 未登录不可调用预校验
        assertEquals(401, status(HttpMethod.GET, path + "?callsign=JA1XYZ&band=15m&mode=FT8", null, null));

        // 尚未通联：返回日本 DXCC，无 DUPE
        JsonNode first = call(HttpMethod.GET, path + "?callsign=ja1xyz&band=15m&mode=FT8", null, token);
        assertEquals(200, first.get("code").asInt(), first.toString());
        JsonNode d1 = first.get("data");
        assertEquals("JA1XYZ", d1.get("callsign").asText());
        assertEquals("Japan", d1.get("country").asText());
        assertEquals("日本", d1.get("countryZh").asText());
        assertFalse(d1.get("dupe").asBoolean());
        assertEquals(0, d1.get("workedCount").asInt());
        assertTrue(d1.path("flag").asText().length() > 0, "应返回旗帜：" + d1);

        // 写入一条 15m FT8 后应提示 DUPE，历史次数为 1，并带上最近一次摘要
        Map<String, Object> qsoBody = new HashMap<>();
        qsoBody.put("logbookId", logbookId);
        qsoBody.put("callsign", "JA1XYZ");
        qsoBody.put("mode", "FT8");
        qsoBody.put("band", "15m");
        qsoBody.put("freqMhz", 21.074);
        qsoBody.put("qsoTimeUtc", "2026-12-29T03:00:00");
        qsoBody.put("rstSent", "-10");
        qsoBody.put("rstRecv", "-12");
        qsoBody.put("txPower", 100);
        JsonNode qso = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qsoBody, token);
        assertEquals(200, qso.get("code").asInt(), qso.toString());

        JsonNode second = call(HttpMethod.GET, path + "?callsign=JA1XYZ&band=15m&mode=FT8", null, token);
        JsonNode d2 = second.get("data");
        assertTrue(d2.get("dupe").asBoolean(), "同呼号同波段同模式应判定 DUPE：" + d2);
        assertEquals(1, d2.get("workedCount").asInt());
        assertEquals("15m", d2.get("lastQso").get("band").asText());
        assertEquals("FT8", d2.get("lastQso").get("mode").asText());

        // 不同波段不构成 DUPE，但历史次数仍为 1
        JsonNode other = call(HttpMethod.GET, path + "?callsign=JA1XYZ&band=20m&mode=SSB", null, token).get("data");
        assertFalse(other.get("dupe").asBoolean());
        assertEquals(1, other.get("workedCount").asInt());

        // 中国呼号返回省份/地区
        JsonNode cn = call(HttpMethod.GET, path + "?callsign=BG2GBQ&band=20m&mode=SSB", null, token).get("data");
        assertEquals("China", cn.get("country").asText());
        assertEquals("中国", cn.get("countryZh").asText());
        assertFalse(cn.get("subdivision").asText().isBlank(), "中国呼号应解析出省份：" + cn);

        // 空呼号返回空结果而不是报错
        JsonNode empty = call(HttpMethod.GET, path + "?callsign=&band=20m&mode=SSB", null, token).get("data");
        assertEquals("", empty.get("callsign").asText());
        assertEquals(0, empty.get("workedCount").asInt());
    }

    private String login() throws Exception {
        ensureInitialized();
        Map<String, Object> body = new HashMap<>();
        body.put("username", "rootadmin");
        body.put("password", "RootPass#2026");
        body.put("encrypted", false);
        JsonNode res = call(HttpMethod.POST, "/api/auth/login", body, null);
        assertEquals(200, res.get("code").asInt(), "默认管理员登录应成功：" + res);
        return res.get("data").get("accessToken").asText();
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private int status(HttpMethod method, String path, Object body, String token) {
        return exchange(method, path, body, token).getStatusCode().value();
    }

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        ResponseEntity<String> res = exchange(method, path, body, token);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode() + " " + res.getBody());
        return json.readTree(res.getBody());
    }
}