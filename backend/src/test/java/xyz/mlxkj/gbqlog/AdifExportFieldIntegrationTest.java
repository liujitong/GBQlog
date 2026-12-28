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
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.79 ADIF 按字段导出：字段目录、预设（LoTW/Wavelog/奖项/竞赛/极简）、
 * 自定义字段勾选（核心标识字段始终保留）与非法参数处理。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:gbqlogadifexport;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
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
class AdifExportFieldIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("ADIF 导出字段目录与预设导出")
    void catalogPresetsAndSelectiveExport() throws Exception {
        String token = login();
        JsonNode cs = call(HttpMethod.POST, "/api/callsigns", Map.of("callsign", "BG2ADF"), token);
        assertEquals(200, cs.path("code").asInt(), cs.toString());
        Map<String, Object> stationBody = new HashMap<>();
        stationBody.put("name", "字段导出测试台");
        stationBody.put("callsign", "BG2ADF");
        stationBody.put("grid", "PN47LR");
        JsonNode station = call(HttpMethod.POST, "/api/stations", stationBody, token);
        assertEquals(200, station.path("code").asInt(), station.toString());
        long stationId = station.path("data").path("id").asLong();
        long logbookId = call(HttpMethod.GET, "/api/logbooks", null, token)
                .path("data").get(0).path("id").asLong();

        Map<String, Object> qso = new HashMap<>();
        qso.put("logbookId", logbookId);
        qso.put("stationId", stationId);
        qso.put("callsign", "JA1FIELD");
        qso.put("mode", "FT8");
        qso.put("qsoTimeUtc", "2026-12-20T08:30:00");
        qso.put("freqMhz", 14.074);
        qso.put("rstSent", "-05");
        qso.put("rstRecv", "-12");
        qso.put("txPower", 50);
        qso.put("grid", "PM95");
        qso.put("name", "Taro");
        qso.put("qth", "Tokyo");
        qso.put("qslSent", "Y");
        qso.put("qslSentVia", "B");
        qso.put("qslRcvd", "Y");
        qso.put("qslRcvdVia", "E");
        qso.put("lotwRcvd", "Y");
        qso.put("iota", "AS-007");
        qso.put("potaRef", "JP-0001");
        qso.put("antenna", "DP 20m");
        qso.put("remark", "字段导出备注");
        JsonNode created = call(HttpMethod.POST, "/api/logbooks/" + logbookId + "/qso", qso, token);
        assertEquals(200, created.path("code").asInt(), created.toString());

        // 1) 字段目录：未登录拒绝；登录后分组与预设齐全，核心标识字段标记 required
        JsonNode anonymous = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/adif/export-fields", null, null);
        assertTrue(anonymous.path("code").asInt() == 401 || anonymous.path("code").asInt() == 403,
                anonymous.toString());
        JsonNode catalogRes = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/adif/export-fields", null, token);
        assertEquals(200, catalogRes.path("code").asInt(), catalogRes.toString());
        JsonNode catalog = catalogRes.path("data");
        Set<String> catalogTags = new HashSet<>();
        boolean callRequired = false;
        for (JsonNode g : catalog.path("groups")) {
            for (JsonNode f : g.path("fields")) {
                catalogTags.add(f.path("tag").asText());
                if ("CALL".equals(f.path("tag").asText())) callRequired = f.path("required").asBoolean();
            }
        }
        assertTrue(catalogTags.size() >= 60, "字段目录应覆盖全部导出字段: " + catalogTags.size());
        assertTrue(callRequired, "CALL 应标记为必选字段");
        Set<String> presetKeys = new HashSet<>();
        for (JsonNode p : catalog.path("presets")) presetKeys.add(p.path("key").asText());
        assertTrue(presetKeys.containsAll(Set.of("all", "lotw", "wavelog", "awards", "contest", "minimal")),
                "缺少导出预设: " + presetKeys);
        assertEquals(catalog.path("allFields").size(), catalogTags.size());

        // 2) 全量导出（不传参数，兼容旧行为）：输出的每个标签都必须在字段目录中，保证可被勾选
        String full = rawGet("/api/logbooks/" + logbookId + "/adif/export", token);
        Set<String> fullTags = tagsOf(full);
        // 文件头（<EOH> 之前）的 ADIF_VER / PROGRAMID / PROGRAMVERSION 不属于记录字段
        fullTags.removeAll(Set.of("ADIF_VER", "PROGRAMID", "PROGRAMVERSION"));
        assertTrue(fullTags.containsAll(Set.of("CALL", "QSO_DATE", "TIME_ON", "BAND", "MODE", "QSL_SENT",
                "LOTW_QSL_RCVD", "MY_ANTENNA", "APP_GBQLOG_COUNTRY_ZH", "COMMENT")), fullTags.toString());
        assertTrue(catalogTags.containsAll(fullTags), "全量导出包含目录之外的标签：" + difference(fullTags, catalogTags));

        // 3) 自定义字段：只勾 CALL/BAND/QSL_SENT，QSO_DATE 与 TIME_ON 也应自动保留
        String partial = rawGet("/api/logbooks/" + logbookId + "/adif/export?fields=CALL,BAND,QSL_SENT", token);
        for (String tag : Set.of("CALL", "QSO_DATE", "TIME_ON", "BAND", "QSL_SENT")) {
            assertTrue(partial.contains("<" + tag + ":"), "缺少已选/必选字段 " + tag + ": " + partial);
        }
        for (String absent : Set.of("FREQ", "MODE", "QSL_RCVD", "LOTW_QSL_RCVD", "MY_ANTENNA", "EMAIL",
                "COMMENT", "APP_GBQLOG_CONFIRM_SOURCE", "APP_GBQLOG_COUNTRY_ZH")) {
            assertFalse(partial.contains("<" + absent + ":"), "未选择字段不应输出 " + absent + ": " + partial);
        }

        // 4) 预设：minimal 仅核心；lotw 含台站/网格/奖项但不含 QSL 与 GBQlog 扩展
        String minimal = rawGet("/api/logbooks/" + logbookId + "/adif/export?preset=minimal", token);
        assertTrue(minimal.contains("<CALL:") && minimal.contains("<MODE:") && minimal.contains("<TX_PWR:"));
        assertFalse(minimal.contains("<GRIDSQUARE:"), "极简预设不应包含位置字段");
        assertFalse(minimal.contains("<MY_ANTENNA:"));
        assertFalse(minimal.contains("<QSL_SENT:"));
        String lotw = rawGet("/api/logbooks/" + logbookId + "/adif/export?preset=lotw", token);
        assertTrue(lotw.contains("<MY_ANTENNA:") && lotw.contains(">DP 20m")
                && lotw.contains("<IOTA:") && lotw.contains(">AS-007"), lotw);
        assertFalse(lotw.contains("<QSL_SENT:"));
        assertFalse(lotw.contains("<APP_GBQLOG_CONFIRM_SOURCE:"));
        String wavelog = rawGet("/api/logbooks/" + logbookId + "/adif/export?preset=wavelog", token);
        assertTrue(wavelog.contains("<QSL_SENT:") && wavelog.contains("<NAME:") && wavelog.contains(">Taro"), wavelog);
        assertFalse(wavelog.contains("<APP_GBQLOG_COUNTRY_ZH:"));
        String awards = rawGet("/api/logbooks/" + logbookId + "/adif/export?preset=awards", token);
        assertTrue(awards.contains("<POTA_REF:") && awards.contains(">JP-0001")
                && awards.contains("<QSL_RCVD:"), awards);
        String contest = rawGet("/api/logbooks/" + logbookId + "/adif/export?preset=contest", token);
        assertTrue(contest.contains("<MY_ANTENNA:"));
        assertFalse(contest.contains("<LOTW_QSL_RCVD:"));

        // 5) 非法字段/预设：400 明确报错；空 fields 视为未传（全量）
        JsonNode badField = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/adif/export?fields=CALL,NOT_A_FIELD", null, token);
        assertEquals(400, badField.path("code").asInt(), badField.toString());
        assertTrue(badField.path("message").asText().contains("NOT_A_FIELD"), badField.toString());
        JsonNode badPreset = call(HttpMethod.GET, "/api/logbooks/" + logbookId + "/adif/export?preset=nope", null, token);
        assertEquals(400, badPreset.path("code").asInt(), badPreset.toString());
        String blankFields = rawGet("/api/logbooks/" + logbookId + "/adif/export?fields=", token);
        assertTrue(tagsOf(blankFields).containsAll(Set.of("CALL", "NAME", "MY_ANTENNA", "QSL_SENT")));
    }

    private Set<String> tagsOf(String adif) {
        Set<String> tags = new HashSet<>();
        Matcher m = Pattern.compile("<([A-Z0-9_]+):\\d+>").matcher(adif);
        while (m.find()) tags.add(m.group(1));
        return tags;
    }

    private Set<String> difference(Set<String> a, Set<String> b) {
        Set<String> d = new HashSet<>(a);
        d.removeAll(b);
        return d;
    }

    private String rawGet(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) headers.setBearerAuth(token);
        ResponseEntity<String> res = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        return res.getBody();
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