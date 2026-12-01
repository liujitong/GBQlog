package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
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
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wavelog 兼容 API 的端到端测试。
 *
 * <p>这个测试存在的意义是把「第三方工具不改代码就能用」这条承诺钉死：</p>
 * <ul>
 *   <li>请求<b>不带 JWT</b>，只带 Wavelog 的 {@code key} 字段 —— 证明鉴权走的是 Wavelog 那套；</li>
 *   <li>响应字段名逐字对齐 Wavelog（{@code status=created}、{@code adif_count}、
 *       {@code exported_qsos}、{@code lastfetchedid}、{@code Today} 等），
 *       改名就等于客户端解析失败；</li>
 *   <li>增量导出靠 {@code fetchfromid} 游标推进，第二次拉取必须为空；</li>
 *   <li>只读密钥不得写库（403），错误密钥必须 401。</li>
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogwl;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                        + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.h2.console.enabled=false",
                "gbqlog.admin.username=admin",
                "gbqlog.admin.password=admin123",
                "gbqlog.admin.email=admin@gbqlog.test",
                "gbqlog.allow-registration=true",
                "gbqlog.dxcc.auto-update=false",
                "logging.level.xyz.mlxkj.gbqlog=WARN"
        }
)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WavelogCompatApiTest {

    private static final String ADIF = """
            GBQlog Wavelog-API test
            <EOH>

            <CALL:6>BG5IOW <QSO_DATE:8>20261018 <TIME_ON:6>063000 <BAND:3>40m <MODE:3>FT8 \
            <RST_SENT:3>-10 <RST_RCVD:3>-08 <GRIDSQUARE:6>OL78VR <EOR>

            <CALL:6>JA1ABC <QSO_DATE:8>20261018 <TIME_ON:6>070000 <BAND:3>20m <MODE:2>CW \
            <RST_SENT:3>599 <RST_RCVD:3>599 <GRIDSQUARE:6>PM95XX <NAME:4>TARO <EOR>

            """;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    private static String rwKey;
    private static String roKey;
    private static long stationId;
    private static long logbookId;
    private static String slug;
    private static long firstQsoId;

    // ==================================================================
    // 主流程
    // ==================================================================

    @Test
    @Order(1)
    @DisplayName("准备：管理员登录、台站与日志簿、读写与只读两把密钥")
    void prepare() throws Exception {
        String token = login();

        // 呼号由系统管理员预先配置，没有审批流程
        post("/api/callsigns", Map.of("callsign", "BG2ABC"), token, 200);

        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "Wavelog 兼容台站");
        stationBody.put("callsign", "BG2ABC");
        stationBody.put("grid", "OL78VR");
        stationBody.put("qth", "江西省示例城市市");
        JsonNode station = post("/api/stations", stationBody, token, 200);
        stationId = station.get("data").get("id").asLong();

        // 建台站时已按呼号本体自动建立一本日志簿，这里直接取
        JsonNode logbooks = get("/api/logbooks", token);
        logbookId = logbooks.get("data").get(0).get("id").asLong();

        // 日志簿公开短链必须自动生成，logbook_check_* 靠它定位
        slug = jdbc.queryForObject("SELECT public_slug FROM logbook WHERE id = ?", String.class, logbookId);
        assertNotNull(slug, "新建日志簿应自动生成 public_slug");

        rwKey = post("/api/me/tokens", Map.of("name", "Wavelog 读写", "rights", "rw"), token, 200)
                .get("data").get("token").asText();
        roKey = post("/api/me/tokens", Map.of("name", "Wavelog 只读", "rights", "r"), token, 200)
                .get("data").get("token").asText();
        assertTrue(rwKey.startsWith("gbq_"), "密钥应有项目前缀");
        assertFalse(rwKey.equals(roKey));
    }

    @Test
    @Order(2)
    @DisplayName("v1 导入：POST /index.php/api/qso 返回 Wavelog 的 created 结构")
    void importQso() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("key", rwKey);
        body.put("station_profile_id", String.valueOf(stationId));
        body.put("type", "adif");
        body.put("string", ADIF);

        JsonNode res = postRaw("/index.php/api/qso", body, null, 201);
        assertEquals("created", res.get("status").asText(), res.toString());
        assertEquals("adif", res.get("type").asText());
        assertEquals("", res.get("string").asText(), "Wavelog 回显时 string 已清空");
        assertEquals(2, res.get("adif_count").asInt(), "应导入两条");
        assertEquals(0, res.get("adif_errors").asInt());
        assertTrue(res.get("messages").isArray());

        firstQsoId = jdbc.queryForObject(
                "SELECT MIN(id) FROM qso WHERE logbook_id = ?", Long.class, logbookId);

        // 同一条再来一次：Wavelog 的语义是"重复跳过但不算错"
        JsonNode again = postRaw("/index.php/api/qso", body, null, 201);
        assertEquals(2, again.get("adif_count").asInt());
        assertEquals(0, again.get("adif_errors").asInt());
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM qso WHERE logbook_id = ?", Integer.class, logbookId),
                "重复导入不应新增记录");
    }

    @Test
    @Order(3)
    @DisplayName("v1 导出：增量游标 fetchfromid 拉完即空")
    void exportQso() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("key", roKey);
        body.put("station_id", String.valueOf(stationId));
        body.put("fetchfromid", 0);

        JsonNode res = postRaw("/index.php/api/get_contacts_adif", body, null, 200);
        assertEquals("successful", res.get("status").asText(), res.toString());
        assertEquals("Export successful", res.get("message").asText());
        assertEquals(2, res.get("exported_qsos").asInt());
        long lastFetched = res.get("lastfetchedid").asLong();
        assertTrue(lastFetched > 0, "应返回游标");
        String adif = res.get("adif").asText();
        assertTrue(adif.contains("<CALL:6>BG5IOW"), "ADIF 应含呼号");
        assertTrue(adif.contains("<BAND:3>40m"), "ADIF 应含波段");
        assertTrue(adif.contains("<EOH>"), "ADIF 应含文件头");

        // 游标推进后再拉：必须没有数据，且 adif 是 JSON null 而不是空串
        body.put("fetchfromid", lastFetched);
        JsonNode empty = postRaw("/index.php/api/get_contacts_adif", body, null, 200);
        assertEquals(0, empty.get("exported_qsos").asInt());
        assertEquals("No new QSOs available.", empty.get("message").asText());
        assertTrue(empty.get("adif").isNull(), "无数据时 adif 必须是 null（Wavelog 就是这么返回的）");

        // JSON 形态
        Map<String, Object> jsonBody = new LinkedHashMap<>(body);
        jsonBody.put("fetchfromid", 0);
        jsonBody.put("output_format", "json");
        jsonBody.put("fields", java.util.List.of("CALL", "BAND", "COUNTRY"));
        JsonNode asJson = postRaw("/index.php/api/get_contacts_adif", jsonBody, null, 200);
        assertEquals(2, asJson.get("exported_records").asInt());
        JsonNode row = asJson.get("qsos").get(0);
        assertEquals("BG5IOW", row.get("CALL").asText());
        assertEquals(3, row.size(), "fields 过滤后只应有三列");
    }

    @Test
    @Order(4)
    @DisplayName("v1 查询：statistics / station_info / check_callsign / check_grid / version / lookup")
    void queries() throws Exception {
        JsonNode stats = postRaw("/index.php/api/statistics/" + roKey, Map.of(), null, 201);
        // 键名大小写是 Wavelog 的原样：Today 大写，其余小写
        assertTrue(stats.has("Today"), "必须有 Today 键：" + stats);
        assertEquals(2, stats.get("total_qsos").asInt());
        assertTrue(stats.has("month_qsos"));
        assertTrue(stats.has("year_qsos"));

        JsonNode stations = postRaw("/index.php/api/station_info/" + roKey, Map.of(), null, 200);
        assertTrue(stations.isArray(), "station_info 返回裸数组");
        assertEquals(1, stations.size());
        assertEquals("BG2ABC", stations.get(0).get("station_callsign").asText());
        assertEquals(stationId, stations.get(0).get("station_id").asLong());

        JsonNode found = postRaw("/index.php/api/logbook_check_callsign",
                Map.of("key", roKey, "logbook_public_slug", slug, "callsign", "BG5IOW"), null, 201);
        assertEquals("Found", found.get("result").asText());

        JsonNode notFound = postRaw("/index.php/api/logbook_check_callsign",
                Map.of("key", roKey, "logbook_public_slug", slug, "callsign", "XX9XX"), null, 201);
        assertEquals("Not Found", notFound.get("result").asText());

        JsonNode grid = postRaw("/index.php/api/logbook_check_grid",
                Map.of("key", roKey, "logbook_public_slug", slug, "grid", "PM95"), null, 201);
        assertEquals("Found", grid.get("result").asText(), "网格前缀匹配应命中");

        JsonNode unknownGrid = postRaw("/index.php/api/logbook_check_grid",
                Map.of("key", roKey, "logbook_public_slug", slug, "grid", "AA00"), null, 201);
        assertEquals("Not Found", unknownGrid.get("result").asText());

        JsonNode version = postRaw("/index.php/api/version", Map.of("key", roKey), null, 200);
        assertEquals("ok", version.get("status").asText());
        assertNotNull(version.get("version").asText());
        assertEquals("r", version.get("rights").asText(), "只读密钥的 rights 应为 r");

        JsonNode lookup = postRaw("/index.php/api/lookup", Map.of("key", roKey, "callsign", "BG5IOW"), null, 200);
        assertEquals("China", lookup.get("dxcc").asText(), "中国大陆呼号必须落 China");
        assertEquals(318, lookup.get("dxcc_id").asInt(), "China 的 DXCC 编号是 318");
        assertEquals("江西省", lookup.get("state").asText(), "省份要精确到省但不算独立实体");
        assertTrue(lookup.get("workedBefore").asBoolean());
    }

    @Test
    @Order(5)
    @DisplayName("权限：只读密钥禁止写入，错误密钥 401")
    void permissions() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("key", roKey);
        body.put("station_profile_id", stationId);
        body.put("type", "adif");
        body.put("string", ADIF);
        JsonNode denied = postRaw("/index.php/api/qso", body, null, 403);
        assertEquals("failed", denied.get("status").asText());
        assertEquals("API key does not have write permissions", denied.get("reason").asText());

        body.put("key", "gbq_not-a-real-key");
        JsonNode unauthorized = post401("/index.php/api/qso", body);
        assertEquals("missing or wrong api key", unauthorized.get("reason").asText());

        // 台站不属于密钥所有者
        body.put("key", rwKey);
        body.put("station_profile_id", 999999);
        JsonNode notMine = post401("/index.php/api/qso", body);
        assertEquals("station id does not belong to the API key owner.", notMine.get("reason").asText());
    }

    @Test
    @Order(6)
    @DisplayName("v2：Bearer 认证、{data}/{error} 信封、qso 增删查")
    void restV2() throws Exception {
        JsonNode status = getRaw("/index.php/api/v2/status", null, 200);
        assertTrue(status.get("data").get("name").asText().contains("GBQlog"), status.toString());
        assertEquals("ok", status.get("data").get("status").asText());

        JsonNode list = getRaw("/index.php/api/v2/qso?per_page=10", rwKey, 200);
        assertTrue(list.get("data").isArray());
        assertEquals(2, list.get("data").size());
        assertEquals(2, list.get("meta").get("total").asInt());
        assertTrue(list.get("meta").has("total_pages"));

        JsonNode single = getRaw("/index.php/api/v2/qso/" + firstQsoId, rwKey, 200);
        assertEquals(firstQsoId, single.get("data").get("id").asLong());

        // ADIF 形态走同一套序列化
        JsonNode adifExport = getRaw("/index.php/api/v2/qso?format=adif&since_id=0", rwKey, 200);
        assertEquals(2, adifExport.get("data").get("exported").asInt());
        assertTrue(adifExport.get("data").get("adif").asText().contains("<CALL:6>BG5IOW"));

        // 无 token → 401 + error 信封
        JsonNode unauthorized = getRaw("/index.php/api/v2/qso", null, 401);
        assertEquals("unauthorized", unauthorized.get("error").get("code").asText());

        // 新增
        Map<String, Object> create = new LinkedHashMap<>();
        create.put("key", rwKey);
        create.put("station_profile_id", stationId);
        create.put("import_type", "adif");
        create.put("adif", """
                <EOH>

                <CALL:6>K1ABC <QSO_DATE:8>20261019 <TIME_ON:6>010203 <BAND:3>15m <MODE:2>CW \
                <RST_SENT:3>599 <RST_RCVD:3>599 <EOR>

                """);
        JsonNode created = postRaw("/index.php/api/v2/qso", create, rwKey, 201);
        assertEquals(1, created.get("data").get("imported").asInt());

        long newId = jdbc.queryForObject(
                "SELECT id FROM qso WHERE callsign = 'K1ABC' AND logbook_id = ?", Long.class, logbookId);

        JsonNode deleted = deleteRaw("/index.php/api/v2/qso/" + newId, rwKey, 200);
        assertEquals(newId, deleted.get("data").get("deleted").asLong());

        // 只读令牌不能删
        JsonNode denied = deleteRaw("/index.php/api/v2/qso/" + firstQsoId, roKey, 403);
        assertEquals("insufficient_scope", denied.get("error").get("code").asText());
    }

    @Test
    @Order(7)
    @DisplayName("路径别名：/wavelog/api 与 /index.php/api 行为一致")
    void aliasPath() throws Exception {
        JsonNode a = postRaw("/index.php/api/version", Map.of("key", roKey), null, 200);
        JsonNode b = postRaw("/wavelog/api/version", Map.of("key", roKey), null, 200);
        assertEquals(a.get("version").asText(), b.get("version").asText());

        JsonNode v2 = getRaw("/wavelog/api/v2/status", null, 200);
        assertEquals("ok", v2.get("data").get("status").asText());

        // 短路径 /api/v2 给新工具用，与 /index.php/api/v2 等价
        JsonNode shortPath = getRaw("/api/v2/status", null, 200);
        assertEquals(v2.get("data").get("version").asText(), shortPath.get("data").get("version").asText());
        // 未带令牌时列表必须 401，且是 v2 信封而不是项目自己的 {code,message}
        JsonNode unauth = getRaw("/api/v2/qso", null, 401);
        assertEquals("unauthorized", unauth.get("error").get("code").asText());
    }

    @Test
    @Order(8)
    @DisplayName("表单单编码：官方 Wavelog 收 x-www-form-urlencoded，我们也要收")
    void formEncodedBody() throws Exception {
        // Wavelog 的 API_Controller::_parse_request() 是「先读 post()，再退回裸 JSON」，
        // 所以 curl --data-urlencode、PHP 网关、部分移动端发的是表单。
        // 只认 JSON 会出现「换回真 Wavelog 就能用」的兼容假象。

        // 1) 表单前缀 + key 放表单字段
        String versionRaw = rest.postForEntity("/index.php/api/version",
                formEntity(Map.of("key", roKey)), String.class).getBody();
        JsonNode version = json.readTree(versionRaw);
        assertEquals("ok", version.get("status").asText(), "表单提交的 key 也要能鉴权：" + versionRaw);

        // 2) 表单导入 ADIF（ADIF 里有换行，必须走 URL 编码）
        Map<String, String> importForm = new LinkedHashMap<>();
        importForm.put("key", rwKey);
        importForm.put("station_profile_id", String.valueOf(stationId));
        importForm.put("type", "adif");
        importForm.put("string", """
                <EOH>

                <CALL:5>VK2AB <QSO_DATE:8>20261020 <TIME_ON:6>091500 <BAND:3>20m <MODE:2>CW \
                <RST_SENT:3>579 <RST_RCVD:3>559 <EOR>

                """);
        JsonNode imported = postForm("/index.php/api/qso", importForm, 201);
        assertEquals("created", imported.get("status").asText(), imported.toString());
        assertEquals(1, imported.get("adif_count").asInt());
        assertEquals(0, imported.get("adif_errors").asInt());

        // 3) 表单里的 PHP 数组写法 station_id[]=... 要变成 JSON 数组
        JsonNode exported = postForm("/index.php/api/get_contacts_adif",
                Map.of("key", roKey, "station_id[]", String.valueOf(stationId), "fetchfromid", "0"), 200);
        assertEquals("successful", exported.get("status").asText(), exported.toString());
        assertEquals(3, exported.get("exported_qsos").asInt(), "三条 QSO 都应导出：" + exported);
        assertTrue(exported.get("adif").asText().contains("<CALL:5>VK2AB"));

        // 4) 表单 + fields[]（多值同名键）也要成数组
        JsonNode asJson = postForm("/index.php/api/get_contacts_adif",
                Map.of("key", roKey, "station_id", String.valueOf(stationId), "fetchfromid", "0",
                        "output_format", "json", "fields[]", "CALL", "fields[1]", "BAND"), 200);
        assertEquals(3, asJson.get("exported_records").asInt(), asJson.toString());
        assertEquals(2, asJson.get("qsos").get(0).size(), "fields 应只留两列：" + asJson.get("qsos").get(0));

        // 5) 缺少必需字段时的报错文案与 JSON 提交一致，说明分流后走的是同一条逻辑
        JsonNode missing = postForm("/index.php/api/get_contacts_adif",
                Map.of("key", roKey, "station_id", String.valueOf(stationId)), 400);
        assertEquals("Not all required fields were present in input JSON", missing.get("reason").asText());

        // 6) 清掉这条，避免影响后面统计断言之外的其他场景
        jdbc.update("DELETE FROM qso WHERE callsign = 'VK2AB' AND logbook_id = ?", logbookId);
    }

    @Test
    @Order(9)
    @DisplayName("框架级错误也要给 Wavelog 的形状与 HTTP 状态码，不能用 200 冒充")
    void frameworkErrors() throws Exception {
        // 未实现的方法必须是 405，且是 v1 信封。此前走的是全局异常处理器，
        // 会把 HttpRequestMethodNotSupportedException 包装成 HTTP 200 + {code:500}，
        // 客户端会以为"改成功了"。
        ResponseEntity<String> putV1 = rest.exchange("/index.php/api/qso", HttpMethod.PUT,
                new HttpEntity<>("{}", jsonHeaders()), String.class);
        assertEquals(405, putV1.getStatusCode().value(), "PUT 未实现，应 405：" + putV1.getBody());
        JsonNode v1 = json.readTree(putV1.getBody());
        assertEquals("failed", v1.get("status").asText(), v1.toString());
        assertTrue(v1.has("reason"));

        ResponseEntity<String> patchV2 = jdkSend("PATCH", "/api/v2/qso/" + firstQsoId, "{}");
        assertEquals(405, patchV2.getStatusCode().value(), "PATCH 未实现，应 405：" + patchV2.getBody());
        JsonNode v2 = json.readTree(patchV2.getBody());
        assertEquals("method_not_allowed", v2.get("error").get("code").asText(), v2.toString());
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    /**
     * 用 JDK 的 HttpClient 发任意方法。
     *
     * <p>{@code TestRestTemplate} 底层的 {@code HttpURLConnection} 不认 PATCH
     * （{@code Invalid HTTP method: PATCH}），那是测试客户端的限制，不是服务端的问题。</p>
     */
    private ResponseEntity<String> jdkSend(String method, String path, String body) throws Exception {
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(rest.getRootUri() + path))
                .header("Content-Type", "application/json")
                .method(method, java.net.http.HttpRequest.BodyPublishers.ofString(body))
                .build();
        java.net.http.HttpResponse<String> response =
                client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        return ResponseEntity.status(response.statusCode()).body(response.body());
    }

    private HttpEntity<String> formEntity(Map<String, String> form) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        return new HttpEntity<>(encodeForm(form), headers);
    }

    private JsonNode postForm(String path, Map<String, String> form, int expectStatus) throws Exception {
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.POST, formEntity(form), String.class);
        assertEquals(expectStatus, res.getStatusCode().value(), "HTTP 状态不符，响应体：" + res.getBody());
        return json.readTree(res.getBody() == null || res.getBody().isBlank() ? "{}" : res.getBody());
    }

    /** 手工拼表单体：同名键要重复出现（{@code fields[]}），Map 撑不住，所以直接拼串。 */
    private static String encodeForm(Map<String, String> form) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(java.net.URLEncoder.encode(e.getKey(), java.nio.charset.StandardCharsets.UTF_8))
                    .append('=')
                    .append(java.net.URLEncoder.encode(e.getValue(), java.nio.charset.StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private String login() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("username", "admin");
        body.put("password", "admin123");
        body.put("encrypted", false);
        JsonNode res = post("/api/auth/login", body, null, 200);
        return res.get("data").get("accessToken").asText();
    }

    private JsonNode post(String path, Object body, String token, int expectStatus) throws Exception {
        return postRaw(path, body, token, expectStatus);
    }

    private JsonNode get(String path, String token) throws Exception {
        return getRaw(path, token, 200);
    }

    private JsonNode postRaw(String path, Object body, String token, int expectStatus) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, headers), String.class);
        assertEquals(expectStatus, res.getStatusCode().value(), "HTTP 状态不符，响应体：" + res.getBody());
        return json.readTree(res.getBody() == null || res.getBody().isBlank() ? "{}" : res.getBody());
    }

    /**
     * POST 并断言 401。
     *
     * <p>刻意换成 JDK 自带的 {@link java.net.http.HttpClient}：{@code TestRestTemplate}
     * 底层的 {@code HttpURLConnection} 在「流式发送请求体 + 收到 401」时会抛
     * {@code HttpRetryException: cannot retry due to server authentication}，
     * 那是测试客户端的限制，不是服务端行为。用 curl / python / 浏览器调这个接口都是正常的 401。</p>
     */
    private JsonNode post401(String path, Object body) throws Exception {
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(rest.getRootUri() + path))
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        java.net.http.HttpResponse<String> response =
                client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(401, response.statusCode(), "应返回 401，实际响应：" + response.body());
        return json.readTree(response.body());
    }

    private JsonNode getRaw(String path, String token, int expectStatus) throws Exception {        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
        assertEquals(expectStatus, res.getStatusCode().value(), "HTTP 状态不符，响应体：" + res.getBody());
        return json.readTree(res.getBody() == null || res.getBody().isBlank() ? "{}" : res.getBody());
    }

    private JsonNode deleteRaw(String path, String token, int expectStatus) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.DELETE,
                new HttpEntity<>(headers), String.class);
        assertEquals(expectStatus, res.getStatusCode().value(), "HTTP 状态不符，响应体：" + res.getBody());
        return json.readTree(res.getBody() == null || res.getBody().isBlank() ? "{}" : res.getBody());
    }
}
