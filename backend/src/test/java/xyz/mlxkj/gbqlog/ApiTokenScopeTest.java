package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-3：API 令牌的 scope 必须真的生效（AC-5 / AC-6）。
 *
 * <p>旧实现只按哈希取出 userId 就放行，{@code scopes} 从没被读过 ——
 * 拿着只读令牌也能删通联、建台站、导入 ADIF。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogscope;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class ApiTokenScopeTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("只读令牌：能读，不能删/建/导入")
    void readOnlyTokenCannotWrite() throws Exception {
        String jwt = login();
        Fixture fx = createQso(jwt, "BG2RO", "BG5RO");
        String ro = issueToken(jwt, "只读令牌", "r");

        // 读得到
        JsonNode list = callToken(HttpMethod.GET, "/api/logbooks/" + fx.logbookId + "/qso?size=1", null, ro);
        assertEquals(200, list.get("code").asInt(), "只读令牌应能查询：" + list);
        assertEquals(1, list.get("data").get("total").asInt());

        // 删不掉
        JsonNode del = callToken(HttpMethod.DELETE, "/api/qso/" + fx.qsoId, null, ro);
        assertEquals(403, del.get("code").asInt(), "只读令牌删 QSO 必须 403：" + del);
        assertEquals(1, count("SELECT COUNT(*) FROM qso WHERE id = ?", fx.qsoId), "数据不能被删");

        // 建不了台站
        Map<String, Object> st = new HashMap<>();
        st.put("name", "越权台站");
        st.put("callsign", "BG2RO");
        JsonNode station = callToken(HttpMethod.POST, "/api/stations", st, ro);
        assertEquals(403, station.get("code").asInt(), "只读令牌建台站必须 403：" + station);
        // 不只是返回码：库里也不能多出台站
        assertEquals(0, count("SELECT COUNT(*) FROM station WHERE name = ?", "越权台站"),
                "被拒绝的请求不能在库里留下台站");

        // 导不了 ADIF。这条路径在过滤器里就被拦下，不会走到 Controller
        JsonNode importRes = postMultipart("/api/logbooks/" + fx.logbookId + "/import-adif", ro);
        assertEquals(403, importRes.get("code").asInt(), "只读令牌导入 ADIF 必须 403：" + importRes);
    }

    @Test
    @DisplayName("读写令牌仍然可以删（证明按 scope 判定，不是一律拦令牌）")
    void writeTokenCanWrite() throws Exception {
        String jwt = login();
        Fixture fx = createQso(jwt, "BG2RW", "BG5RW");
        String rw = issueToken(jwt, "读写令牌", "rw");

        JsonNode del = callToken(HttpMethod.DELETE, "/api/qso/" + fx.qsoId, null, rw);
        assertEquals(200, del.get("code").asInt(), "读写令牌应能删除：" + del);
        // 逻辑删除：行还在，但已从所有查询里消失
        assertEquals(0, count("SELECT COUNT(*) FROM qso WHERE id = ? AND deleted = FALSE", fx.qsoId));
    }

    @Test
    @DisplayName("存量令牌 scopes 为空：按只读处理，绝不静默给全量权限")
    void blankScopesTreatedAsReadOnly() throws Exception {
        String jwt = login();
        Fixture fx = createQso(jwt, "BG2BLANK", "BG5BLANK");
        long tokenId = issueTokenId(jwt, "存量令牌", "rw");

        // 模拟历史数据/人工改库：scopes 置空串（列是 NOT NULL，历史形态就是空串）
        jdbc.update("UPDATE api_token SET scopes = '' WHERE id = ?", tokenId);

        JsonNode del = callToken(HttpMethod.DELETE, "/api/qso/" + fx.qsoId, null, rawTokenOf(tokenId));
        assertEquals(403, del.get("code").asInt(), "scopes 为空的存量令牌不能写：" + del);
        assertEquals(1, count("SELECT COUNT(*) FROM qso WHERE id = ? AND deleted = FALSE", fx.qsoId));

        // 但读还是通的 —— 只读而不是彻底拒绝，避免升级后存量集成直接全挂
        JsonNode list = callToken(HttpMethod.GET, "/api/logbooks/" + fx.logbookId + "/qso?size=1", null,
                rawTokenOf(tokenId));
        assertEquals(200, list.get("code").asInt(), "存量令牌应仍可读：" + list);
    }

    // ---------------- helpers ----------------

    private record Fixture(long logbookId, long qsoId) {
    }

    /** 令牌明文只在签发响应里出现一次，测试里随手记下来复用。 */
    private final Map<Long, String> rawTokens = new HashMap<>();

    private String rawTokenOf(long tokenId) {
        String raw = rawTokens.get(tokenId);
        assertNotNull(raw, "测试内部错误：未记录令牌明文");
        return raw;
    }

    private String issueToken(String jwt, String name, String rights) throws Exception {
        long id = issueTokenId(jwt, name, rights);
        return rawTokenOf(id);
    }

    private long issueTokenId(String jwt, String name, String rights) throws Exception {
        JsonNode res = call(HttpMethod.POST, "/api/me/tokens", Map.of("name", name, "rights", rights), jwt);
        assertEquals(200, res.get("code").asInt(), res.toString());
        long id = res.get("data").get("id").asLong();
        rawTokens.put(id, res.get("data").get("token").asText());
        return id;
    }

    private int count(String sql, Object arg) {
        Integer n = jdbc.queryForObject(sql, Integer.class, arg);
        return n == null ? 0 : n;
    }

    private JsonNode postMultipart(String path, String apiToken) throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource("<CALL:5>BG5XX <EOR>".getBytes()) {
            @Override
            public String getFilename() {
                return "scope-test.adi";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set("X-API-Token", apiToken);
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        return json.readTree(res.getBody());
    }

    private Fixture createQso(String jwt, String callsign, String peer) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", callsign), jwt);
        Map<String, Object> st = new HashMap<>();
        st.put("name", "scope 测试台站");
        st.put("callsign", callsign);
        st.put("grid", "OL78VR");
        st.put("latitude", 29.208333);
        st.put("longitude", 116.75);
        JsonNode station = call(HttpMethod.POST, "/api/stations", st, jwt);
        assertEquals(200, station.get("code").asInt(), station.toString());

        long logbookId = -1;
        for (JsonNode n : call(HttpMethod.GET, "/api/logbooks", null, jwt).get("data")) {
            if (callsign.equals(n.path("callsign").asText())) {
                logbookId = n.get("id").asLong();
                break;
            }
        }
        assertTrue(logbookId > 0, "建台站后应自动生成日志簿");

        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("callsign", peer);
        qso.put("mode", "CW");
        qso.put("qsoTimeUtc", "2026-10-22T07:00:00");
        qso.put("freqMhz", 14.02);
        qso.put("band", "20m");
        qso.put("rstSent", "599");
        qso.put("rstRecv", "599");
        qso.put("txPower", 100);
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, jwt);
        assertEquals(200, created.get("code").asInt(), created.toString());
        return new Fixture(logbookId, created.get("data").get("id").asLong());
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

    /** 会话请求走 Authorization: Bearer。 */
    private JsonNode call(HttpMethod method, String path, Object body, String jwt) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (jwt != null) {
            headers.setBearerAuth(jwt);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }

    /** API 令牌请求走 X-API-Token（Bearer 留给会话 JWT）。 */
    private JsonNode callToken(HttpMethod method, String path, Object body, String apiToken) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-API-Token", apiToken);
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        return json.readTree(res.getBody());
    }
}
