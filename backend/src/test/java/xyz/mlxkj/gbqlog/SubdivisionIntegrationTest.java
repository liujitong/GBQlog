package xyz.mlxkj.gbqlog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * QSO「地区」（DXCC 下一级）的落库、导入导出与回填。
 *
 * <p>断言都落在真实 SQL 上，不看接口返回码：{@code subdivision} 是派生列，
 * 「接口回了值但库里没写」和「库里写错实体」都必须在测试里暴露。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogsubdiv;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class SubdivisionIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbc;

    private final ObjectMapper json = new ObjectMapper();

    // ------------------------------------------------------------------
    // 1. 写入落库
    // ------------------------------------------------------------------

    @Test
    @DisplayName("新增 QSO 时按呼号派生地区并落库：中国省级行政区 + 日本呼号区")
    void createQsoFillsSubdivision() throws Exception {
        String token = login();
        long logbookId = fixture(token);

        long chinaId = createQso(token, logbookId, "BG5IOW");
        Map<String, Object> china = row(chinaId);
        assertEquals("江西省", china.get("subdivision"), "5 区 I 段 = 江西");
        assertEquals("Jiangxi", china.get("subdivision_en"));
        assertEquals("江西省", china.get("state"), "R2：state 继续双写同值");
        assertEquals(318, ((Number) china.get("dxcc")).intValue());

        long portableId = createQso(token, logbookId, "BG2ABC/5");
        Map<String, Object> portable = row(portableId);
        // 跨区操作只到「区」：5 区含浙江/江西/福建，凭本体字母硬指一个省是错的
        assertEquals("5 区", portable.get("subdivision"), "/5 只能定位到区");
        assertEquals("Zone 5", portable.get("subdivision_en"));
        assertEquals("黑龙江省", portable.get("state"), "state 仍写执照所在省");

        long japanId = createQso(token, logbookId, "JA9ABC");
        Map<String, Object> japan = row(japanId);
        assertEquals("北陆", japan.get("subdivision"), "9 区是北陆，不是信越");
        assertEquals("Hokuriku", japan.get("subdivision_en"));
        assertNull(japan.get("state"), "日本记录不应写 STATE");
        assertEquals(339, ((Number) japan.get("dxcc")).intValue());

        // 港澳台：实体本身就是地区，两列必须为 NULL（R5）
        String[][] territories = {{"VR2XXX", "中国香港", "321"}, {"XX9XXX", "中国澳门", "152"},
                {"BV2XXX", "中国台湾", "386"}};
        for (String[] t : territories) {
            long id = createQso(token, logbookId, t[0]);
            Map<String, Object> r = row(id);
            assertEquals(Integer.parseInt(t[2]), ((Number) r.get("dxcc")).intValue(), t[0] + " 的 DXCC");
            assertNull(r.get("subdivision"), t[0] + " 的地区必须留空，否则列表会出现「" + t[1] + " · " + t[1] + "」");
            assertNull(r.get("subdivision_en"));
            assertEquals(t[1], r.get("state"), "state 的双写行为不变");
        }

        // 公开视图也要带这两个键（前端用空串判空）
        JsonNode detail = call(HttpMethod.GET, "/api/qso/" + chinaId, null, token);
        assertEquals("江西省", detail.get("data").get("subdivision").asText(), "QsoView 必须返回 subdivision");
        assertEquals("Jiangxi", detail.get("data").get("subdivisionEn").asText());
        String publicToken = detail.get("data").get("publicToken").asText();
        JsonNode pub = call(HttpMethod.GET, "/api/public/qso/" + publicToken, null, null);
        assertEquals("江西省", pub.get("data").get("subdivision").asText(), "公开页要能显示地区");
    }

    // ------------------------------------------------------------------
    // 2. ADIF 导入 / 导出
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ADIF 导入：自动判定优先，空判定用文件字段兜底；导出写 APP_GBQLOG_SUBDIVISION")
    void adifImportAndExport() throws Exception {
        String token = login();
        long logbookId = fixture(token);

        String adif = "ADIF 3.1.4\n<EOH>\n"
                // ① 带 STATE 的中国记录：state 原样保留，地区由呼号判定
                + "<CALL:6>BG5IOW <QSO_DATE:8>20260101 <TIME_ON:6>010000 <BAND:3>40m"
                + " <MODE:3>SSB <STATE:7>Jiangxi <EOR>\n"
                // ② 没有 STATE 的日本记录
                + "<CALL:6>JA1ABC <QSO_DATE:8>20260102 <TIME_ON:6>020000 <BAND:3>20m"
                + " <MODE:3>CW <EOR>\n"
                // ③ 呼号判不出（2 区 Y 段不在任何省区间），用文件里的 APP 字段兜底
                + "<CALL:6>BG2YAA <QSO_DATE:8>20260103 <TIME_ON:6>030000 <BAND:3>20m"
                + " <MODE:2>CW " + tag("APP_GBQLOG_SUBDIVISION", "江西省") + " <EOR>\n"
                // ④ 自动判定有值时，文件里的值不得覆盖判定结果
                + "<CALL:5>JA2AB <QSO_DATE:8>20260104 <TIME_ON:6>040000 <BAND:3>15m"
                + " <MODE:2>CW " + tag("APP_GBQLOG_SUBDIVISION", "北海道") + " <EOR>\n";

        JsonNode res = importAdif(token, logbookId, adif);
        assertEquals(0, res.get("data").get("failed").asInt(), res.toString());
        assertTrue(res.get("data").get("imported").asInt() >= 4, res.toString());

        Map<String, Object> china = rowOf(logbookId, "BG5IOW", "20260101");
        assertEquals("江西省", china.get("subdivision"), "自动判定");
        // ADIF 导入沿用既有行为：STATE 统一大写后落库（R2：本版不归一、不改写）
        assertEquals("JIANGXI", china.get("state"), "R2：导入不把 STATE 换成本系统口径");

        Map<String, Object> japan = rowOf(logbookId, "JA1ABC", "20260102");
        assertEquals("关东", japan.get("subdivision"));
        assertEquals("Kanto", japan.get("subdivision_en"));

        Map<String, Object> fallback = rowOf(logbookId, "BG2YAA", "20260103");
        assertEquals("江西省", fallback.get("subdivision"), "自动判定为空时用 APP_GBQLOG_SUBDIVISION 兜底");
        assertEquals("Jiangxi", fallback.get("subdivision_en"), "中文省名能反查出英文");

        Map<String, Object> notOverridden = rowOf(logbookId, "JA2AB", "20260104");
        assertEquals("东海", notOverridden.get("subdivision"), "判定结果优先于文件里的值");

        // 导出口径：中文值走自定义字段，STATE 不变
        String exported = rawGet("/api/logbooks/" + logbookId + "/adif/export", token);
        assertTrue(exported.contains("<APP_GBQLOG_SUBDIVISION:"), "ADIF 导出应带 APP_GBQLOG_SUBDIVISION");
        assertTrue(exported.contains("江西省"), "字段值是中文地区名");
        assertTrue(exported.contains("关东"), "日本记录的字段值是呼号区名");
        assertTrue(exported.contains("<STATE:2>JX"), "中国记录的 STATE 按 ADIF 省份代码导出");
        assertFalse(exported.contains("<STATE:3>关东"), "绝不能把地区写进 STATE");
    }

    @Test
    @DisplayName("CSV 导出在 DXCC 之后多一列 SUBDIVISION（中文值）")
    void csvHasSubdivisionColumn() throws Exception {
        String token = login();
        long logbookId = fixture(token);
        long id = createQso(token, logbookId, "BG5IOW");

        String csv = rawGet("/api/logbooks/" + logbookId + "/qso/export", token);
        String header = csv.substring(csv.indexOf("CALL"), csv.indexOf('\n'));
        String[] cols = header.split(",");
        int dxccIdx = -1;
        int subIdx = -1;
        for (int i = 0; i < cols.length; i++) {
            if ("DXCC".equals(cols[i].trim())) {
                dxccIdx = i;
            }
            if ("SUBDIVISION".equals(cols[i].trim())) {
                subIdx = i;
            }
        }
        assertTrue(dxccIdx >= 0 && subIdx >= 0, "表头应含 DXCC 与 SUBDIVISION：" + header);
        assertEquals(dxccIdx + 1, subIdx, "SUBDIVISION 必须紧跟 DXCC");
        assertEquals(26, cols.length, "原 24 列 + 地区 + COUNTRY_EN = 26 列");

        assertEquals("江西省", jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE id = ?", String.class, id));
        assertTrue(csv.contains("江西省"), "CSV 行里应有地区值");
        assertTrue(csv.startsWith("\uFEFF"), "BOM 仍在，Excel 打开不乱码");
    }

    // ------------------------------------------------------------------
    // 3. 管理端点回填
    // ------------------------------------------------------------------

    @Test
    @DisplayName("管理端点回填幂等：第一次补空值，第二次 updated=0")
    void adminBackfillIsIdempotent() throws Exception {
        String token = login();
        long logbookId = fixture(token);
        long stationId = jdbc.queryForObject(
                "SELECT station_id FROM logbook WHERE id = ?", Long.class, logbookId);
        long userId = jdbc.queryForObject(
                "SELECT id FROM app_user WHERE username = 'admin'", Long.class);

        // 模拟历史数据：直接插表，地区两列为空
        String[][] legacy = {{"BG5IOW", "China", "318"}, {"JA9ABC", "Japan", "339"},
                {"VR2XXX", "中国香港", "321"}};
        for (String[] l : legacy) {
            jdbc.update("INSERT INTO qso (logbook_id, station_id, operator_user_id, station_callsign,"
                            + " callsign, mode, qso_time_utc, band, country, dxcc, deleted,"
                            + " created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,FALSE,?,?)",
                    logbookId, stationId, userId, "BG2ABC", l[0], "SSB",
                    LocalDateTime.of(2025, 1, 1, 0, 0), "40m", l[1], Integer.parseInt(l[2]),
                    LocalDateTime.now(), LocalDateTime.now());
        }

        LocalDateTime updatedBefore = jdbc.queryForObject(
                "SELECT updated_at FROM qso WHERE callsign = 'BG5IOW' AND deleted = FALSE"
                        + " ORDER BY id DESC LIMIT 1", LocalDateTime.class);

        JsonNode first = call(HttpMethod.POST, "/api/admin/subdivision/backfill",
                Map.of("maxRows", 1000), token);
        assertEquals(200, first.get("code").asInt(), first.toString());
        assertTrue(first.get("data").get("updated").asInt() > 0,
                "第一次应补上历史行的地区：" + first);
        assertFalse(first.get("data").get("elapsedMs").isNull(), "应返回耗时");

        assertEquals("江西省", jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE callsign = 'BG5IOW' AND deleted = FALSE"
                        + " ORDER BY id DESC LIMIT 1", String.class));
        assertEquals("北陆", jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE callsign = 'JA9ABC' AND deleted = FALSE"
                        + " ORDER BY id DESC LIMIT 1", String.class));
        assertNull(jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE callsign = 'VR2XXX' AND deleted = FALSE"
                        + " ORDER BY id DESC LIMIT 1", String.class), "港澳台回填后仍为 NULL");

        assertEquals(updatedBefore, jdbc.queryForObject(
                "SELECT updated_at FROM qso WHERE callsign = 'BG5IOW' AND deleted = FALSE"
                        + " ORDER BY id DESC LIMIT 1", LocalDateTime.class),
                "回填不得写 updated_at（那是业务时间戳）");

        JsonNode second = call(HttpMethod.POST, "/api/admin/subdivision/backfill", null, token);
        assertEquals(200, second.get("code").asInt(), second.toString());
        assertEquals(0, second.get("data").get("updated").asInt(), "第二次必须 updated=0（幂等）");
        assertNotNull(second.get("data").get("scanned"));
    }

    // ------------------------------------------------------------------
    // 4. V18 迁移里的 state 兜底回填
    // ------------------------------------------------------------------

    @Test
    @DisplayName("V18：按 state 兜底回填中国行（中文全称与英文名），2 字母省码不猜")
    void v18BackfillsFromState() throws Exception {
        String token = login();
        long logbookId = fixture(token);
        long china = createQso(token, logbookId, "BG5IOW");
        long english = createQso(token, logbookId, "BG5IOW");
        long legacyCode = createQso(token, logbookId, "BG5IOW");
        // 模拟 V18 之前的历史行：地区列还是空的，state 是省名/英文名/2 字母码
        jdbc.update("UPDATE qso SET subdivision = NULL, subdivision_en = NULL, state = '江西省' WHERE id = ?", china);
        jdbc.update("UPDATE qso SET subdivision = NULL, subdivision_en = NULL, state = 'Jiangxi' WHERE id = ?", english);
        jdbc.update("UPDATE qso SET subdivision = NULL, subdivision_en = NULL, state = 'JX' WHERE id = ?", legacyCode);

        // 直接重放 V18 的 UPDATE 段（ALTER 已由 Flyway 执行过，跳过），证明脚本本身能跑通
        String script;
        try (var in = new ClassPathResource("db/migration/V18__qso_subdivision.sql").getInputStream()) {
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String updates = script.replaceAll("(?m)^ALTER TABLE.*$", "");
        try (Connection conn = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(conn,
                    new EncodedResource(new ByteArrayResource(updates.getBytes(StandardCharsets.UTF_8)),
                            StandardCharsets.UTF_8));
            // 再跑一遍：脚本必须可重放，第二次 0 行受影响
            ScriptUtils.executeSqlScript(conn,
                    new EncodedResource(new ByteArrayResource(updates.getBytes(StandardCharsets.UTF_8)),
                            StandardCharsets.UTF_8));
        }

        assertEquals("江西省", jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE id = ?", String.class, china));
        assertEquals("Jiangxi", jdbc.queryForObject(
                "SELECT subdivision_en FROM qso WHERE id = ?", String.class, china));
        assertEquals("江西省", jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE id = ?", String.class, english), "英文省名也要认得");
        assertNull(jdbc.queryForObject(
                "SELECT subdivision FROM qso WHERE id = ?", String.class, legacyCode),
                "2 字母省码是历史导入残留，脚本不猜");
    }


    @Test
    @DisplayName("改呼号后地区跟着重算；判不出时旧值必须被清空")
    void updateRecomputesAndClears() throws Exception {
        String token = login();
        long lb = fixture(token);
        long id = createQso(token, lb, "BG5IOW");
        assertEquals("江西省", row(id).get("subdivision"));

        Map<String, Object> body = new HashMap<>();
        body.put("logbookId", lb);
        body.put("callsign", "JA5ABC");
        body.put("mode", "SSB");
        body.put("qsoTimeUtc", "2026-02-01T08:00:00");
        body.put("freqMhz", 14.2);
        body.put("rstSent", "59");
        body.put("rstRecv", "59");
        body.put("txPower", 100);
        JsonNode res = call(HttpMethod.PUT, "/api/qso/" + id, body, token);
        assertEquals(200, res.get("code").asInt(), res.toString());
        assertEquals("四国", row(id).get("subdivision"), "改成日本呼号要按日本区号重算");
        assertEquals("Shikoku", row(id).get("subdivision_en"));

        // 换成没有规则的实体（新西兰）→ 两列必须清空，而不是保留「四国」
        body.put("callsign", "ZL1ABC");
        call(HttpMethod.PUT, "/api/qso/" + id, body, token);
        assertNull(row(id).get("subdivision"), "判不出地区时旧值必须清空");
        assertNull(row(id).get("subdivision_en"));
    }

    @Test
    @DisplayName("导入兜底不会把港澳台的地区写回来")
    void importFallbackSkipsEntityOnlyRegions() throws Exception {
        String token = login();
        long lb = fixture(token);
        String adif = "ADIF 3.1.4\n<EOH>\n\n"
                + tag("CALL", "XX9ABCX") + tag("QSO_DATE", "20261020") + tag("TIME_ON", "020000")
                + tag("BAND", "20m") + tag("MODE", "CW") + tag("FREQ", "14.05")
                + tag("RST_SENT", "599") + tag("RST_RCVD", "599") + tag("TX_PWR", "100")
                + tag("APP_GBQLOG_SUBDIVISION", "澳门特别行政区") + "<EOR>\n";
        JsonNode res = importAdif(token, lb, adif);
        assertEquals(200, res.get("code").asInt(), res.toString());
        Map<String, Object> r = rowOf(lb, "XX9ABCX", "20261020");
        assertNull(r.get("subdivision"), "港澳台实体本身即地区，导入兜底不能再写回");
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------
    // ------------------------------------------------------------------

    /** 建好「呼号 + 台站 + 日志簿」三件套，返回日志簿 id（重复调用复用同一本）。 */
    private long fixture(String token) throws Exception {
        call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2ABC"), token);
        JsonNode logbooks = call(HttpMethod.GET, "/api/logbooks", null, token);
        if (logbooks.get("data").size() > 0) {
            return logbooks.get("data").get(0).get("id").asLong();
        }
        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "地区功能测试台");
        stationBody.put("callsign", "BG2ABC");
        stationBody.put("grid", "OL78VR");
        call(HttpMethod.POST, "/api/stations", stationBody, token);
        JsonNode again = call(HttpMethod.GET, "/api/logbooks", null, token);
        assertTrue(again.get("data").size() > 0, "建台后应自动有一本日志簿：" + again);
        return again.get("data").get(0).get("id").asLong();
    }

    private long createQso(String token, long logbookId, String callsign) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("logbookId", logbookId);
        body.put("callsign", callsign);
        body.put("mode", "SSB");
        body.put("qsoTimeUtc", "2026-02-01T08:00:00");
        body.put("freqMhz", 14.2);
        body.put("rstSent", "59");
        body.put("rstRecv", "59");
        body.put("txPower", 100);
        JsonNode res = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", body, token);
        assertEquals(200, res.get("code").asInt(), res.toString());
        return res.get("data").get("id").asLong();
    }

    private Map<String, Object> row(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT callsign, subdivision, subdivision_en, state, dxcc, country FROM qso WHERE id = ?", id);
        assertEquals(1, rows.size(), "QSO 应该已落库");
        return rows.get(0);
    }

    private Map<String, Object> rowOf(long logbookId, String callsign, String date) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT subdivision, subdivision_en, state FROM qso WHERE logbook_id = ? AND callsign = ?"
                        + " AND FORMATDATETIME(qso_time_utc, 'yyyyMMdd') = ?", logbookId, callsign, date);
        assertEquals(1, rows.size(), callsign + " 应有且只有一条导入记录");
        return rows.get(0);
    }

    /** 按字节长度生成 ADIF 字段（解析器按 UTF-8 字节数截取）。 */
    private static String tag(String name, String value) {
        return "<" + name + ":" + value.getBytes(StandardCharsets.UTF_8).length + ">" + value;
    }

    private JsonNode importAdif(String token, long logbookId, String content) throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "subdivision_test.adi";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange("/api/logbooks/" + logbookId + "/adif/import",
                HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode());
        JsonNode body = json.readTree(res.getBody());
        assertEquals(200, body.get("code").asInt(), body.toString());
        return body;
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

    private JsonNode call(HttpMethod method, String path, Object body, String token) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        ResponseEntity<String> res = rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode()
                + " / " + path + " / " + res.getBody());
        return json.readTree(res.getBody());
    }

    private String rawGet(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertTrue(res.getStatusCode().is2xxSuccessful(), "HTTP 状态异常：" + res.getStatusCode());
        return res.getBody();
    }
}
