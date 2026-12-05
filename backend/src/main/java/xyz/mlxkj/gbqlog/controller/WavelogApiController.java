package xyz.mlxkj.gbqlog.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import xyz.mlxkj.gbqlog.common.WavelogApiException;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.service.AdifService;
import xyz.mlxkj.gbqlog.service.WavelogAuthService;
import xyz.mlxkj.gbqlog.service.WavelogService;
import xyz.mlxkj.gbqlog.util.AdifFields;
import xyz.mlxkj.gbqlog.util.WavelogBody;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wavelog 兼容 API（v1，RPC 风格）。
 *
 * <p><b>为什么要有这一层</b>：WLGate、WSJT-X 的 Wavelog 插件、N1MM、各种手机记录 App
 * 都是按 Wavelog 的接口写死的，地址只能填一个 base URL。只要 GBQlog 在
 * {@code /index.php/api/...} 上把同样的路径、同样的 JSON 形状提供出来，
 * 这些客户端<b>一行代码都不用改</b>就能把 QSO 传进来、把日志拉出去。</p>
 *
 * <p>因此这里刻意不使用项目自己的 {@code {code,message}} 信封，而是逐字复刻 Wavelog：</p>
 * <ul>
 *   <li>{@code POST /qso} → 201 {@code {"status":"created","type":"adif","string":"","adif_count":N,"adif_errors":0,"messages":[...]}}</li>
 *   <li>{@code POST /get_contacts_adif} → 200 {@code {"status":"successful","message":"Export successful","lastfetchedid":N,"exported_qsos":N,"adif":"..."}}</li>
 *   <li>{@code GET /station_info/{key}} → 台站对象数组（无信封）</li>
 *   <li>{@code GET /statistics/{key}} → 201 {@code {"Today":n,"total_qsos":n,"month_qsos":n,"year_qsos":n}}</li>
 *   <li>{@code POST /logbook_check_callsign} → 201 {@code {"callsign":"X","result":"Found"}}</li>
 *   <li>{@code POST /logbook_check_grid} → 201 {@code {"gridsquare":"X","result":"Worked"}}</li>
 *   <li>{@code POST /version} → {@code {"status":"ok","version":"1.4.0"}}</li>
 * </ul>
 *
 * <p>密钥认证与 Wavelog 一样放在请求体 {@code key} 字段里，另外也认
 * {@code Authorization: Bearer}、{@code X-API-Key}、{@code X-API-Token}，
 * 便于新工具直接套用。</p>
 *
 * <p>注意：{@code /radio} 只做"接受并回 success"，GBQlog 没有 CAT 子系统，
 * 不落库、不回放频率 —— 但 WLGate 的心跳不会因此报错。</p>
 */
@Slf4j
@RestController
@RequestMapping({"/index.php/api", "/wavelog/api",
        "/index.php/api/index.php/api", "/wavelog/api/index.php/api",
        "/wavelog/api/wavelog/api", "/index.php/api/wavelog/api"})
@RequiredArgsConstructor
public class WavelogApiController {

    /** Wavelog 用 null 表达"没有数据"，所以这里必须保留 null，不能用全局的 non_null 策略。 */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .serializationInclusion(JsonInclude.Include.ALWAYS)
            .build();

    private final WavelogAuthService auth;
    private final WavelogService wavelog;

    // ==================================================================
    // 导入
    // ==================================================================

    /** {@code POST /api/qso}：ADIF 字符串导入。 */
    @PostMapping("/qso")
    public ResponseEntity<String> qso(@RequestBody(required = false) String raw,
                                      HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing or wrong api key");
        }
        if (!credential.writable()) {
            return fail(403, "API key does not have write permissions");
        }
        auth.touch(credential);

        String type = text(body, "type", "adif");
        String adif = firstNonBlank(text(body, "string"), text(body, "adif_string"), text(body, "adif"));
        if (!"adif".equalsIgnoreCase(type)) {
            return fail(400, "unsupported type: " + type);
        }
        if (adif == null) {
            return fail(400, "missing adif string");
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", "adif");
        // Wavelog 回显时已经把 string 清空，客户端也从不读它
        out.put("string", "");
        try {
            Map<String, Object> result = wavelog.importQso(credential,
                    asLong(body.get("station_profile_id")), adif);
            int imported = asInt(result.get("imported"));
            int duplicated = asInt(result.get("duplicated"));
            int failed = asInt(result.get("failed"));
            @SuppressWarnings("unchecked")
            List<String> messages = (List<String>) result.get("messages");
            out.put("status", failed > 0 ? "abort" : "created");
            out.put("adif_count", imported + duplicated);
            out.put("adif_errors", failed);
            out.put("messages", messages == null || messages.isEmpty() ? List.of("") : messages);
            return json(failed > 0 ? 400 : 201, out);
        } catch (WavelogApiException e) {
            return fail(e.getStatus(), e.getMessage());
        } catch (Exception e) {
            log.warn("Wavelog 兼容导入失败：{}", e.getMessage(), e);
            out.put("status", "abort");
            out.put("adif_count", 0);
            out.put("adif_errors", 1);
            out.put("messages", List.of(String.valueOf(e.getMessage())));
            return json(400, out);
        }
    }

    // ==================================================================
    // 导出
    // ==================================================================

    /** {@code POST /api/get_contacts_adif}：按主键游标增量导出。 */
    @PostMapping("/get_contacts_adif")
    public ResponseEntity<String> getContactsAdif(@RequestBody(required = false) String raw,
                                                  HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing api key");
        }
        auth.touch(credential);

        if (body.get("station_id") == null || body.get("fetchfromid") == null) {
            return fail(400, "Not all required fields were present in input JSON");
        }
        List<Long> requested = new ArrayList<>();
        JsonNode sid = body.get("station_id");
        if (sid.isArray()) {
            for (JsonNode node : sid) {
                Long id = asLong(node);
                if (id == null) {
                    return fail(400, "\"station_id\" values must be numeric");
                }
                requested.add(id);
            }
        } else {
            Long id = asLong(sid);
            if (id == null) {
                return fail(400, "\"station_id\" values must be numeric");
            }
            requested.add(id);
        }
        if (requested.isEmpty()) {
            return fail(400, "\"station_id\" must not be empty");
        }
        Long fetchFromId = asLong(body.get("fetchfromid"));
        if (fetchFromId == null) {
            return fail(400, "Invalid fetchfromid.");
        }
        int limit = 20000;
        Long requestedLimit = asLong(body.get("limit"));
        if (requestedLimit != null && requestedLimit > 0) {
            limit = (int) Math.min(requestedLimit, 50000);
        }
        String band = normalizeBand(text(body, "band"));

        // 逐个校验台站归属，任一不属于即整体拒绝（与 Wavelog 一致）
        List<Station> stations = new ArrayList<>();
        for (Long id : requested) {
            Station station = wavelog.stationOf(credential.userId(), id);
            if (station == null) {
                return fail(401, "Station ID not accessible for this API key");
            }
            stations.add(station);
        }

        String outputFormat = text(body, "output_format");
        if (outputFormat == null) {
            outputFormat = "adif";
        }
        outputFormat = outputFormat.toLowerCase(Locale.ROOT);
        if (!outputFormat.equals("adif") && !outputFormat.equals("json")) {
            return fail(400, "Invalid output_format. Use \"adif\" or \"json\"");
        }
        List<String> fields = null;
        if (body.has("fields")) {
            if (!outputFormat.equals("json")) {
                return fail(400, "\"fields\" is only valid when output_format is \"json\"");
            }
            JsonNode node = body.get("fields");
            if (!node.isArray() || node.isEmpty()) {
                return fail(400, "\"fields\" must be a non-empty array");
            }
            fields = new ArrayList<>();
            List<String> unknown = new ArrayList<>();
            for (JsonNode f : node) {
                String name = f.asText().trim().toUpperCase(Locale.ROOT);
                if (!AdifFields.ALL.contains(name)) {
                    unknown.add(name);
                }
                fields.add(name);
            }
            if (!unknown.isEmpty()) {
                return fail(400, "Unknown fields: " + String.join(", ", unknown));
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "successful");

        if ("json".equals(outputFormat)) {
            WavelogService.JsonSlice slice = wavelog.exportJson(stations, fetchFromId, limit, band, fields);
            if (slice.exported() <= 0) {
                out.put("message", "No new QSOs available.");
                out.put("lastfetchedid", fetchFromId);
                out.put("exported_records", 0);
                out.put("qsos", List.of());
                return json(200, out);
            }
            out.put("message", "Export successful");
            out.put("lastfetchedid", slice.lastId());
            out.put("exported_records", slice.exported());
            out.put("qsos", slice.rows());
            return json(200, out);
        }

        AdifService.AdifSlice slice = wavelog.exportAdif(stations, fetchFromId, limit, band);
        out.put("status", "successful");
        if (slice.exported() <= 0) {
            out.put("message", "No new QSOs available.");
            out.put("lastfetchedid", fetchFromId);
            out.put("exported_qsos", 0);
            out.put("adif", null);
            return json(200, out);
        }
        out.put("message", "Export successful");
        out.put("lastfetchedid", slice.lastId());
        out.put("exported_qsos", slice.exported());
        out.put("adif", slice.adif());
        return json(200, out);
    }

    // ==================================================================
    // 台站 / 统计
    // ==================================================================

    /** {@code /api/station_info/{key}}：返回台站数组（无信封）。 */
    @GetMapping({"/station_info", "/station_info/{key}"})
    public ResponseEntity<String> stationInfo(@PathVariable(required = false) String key,
                                              HttpServletRequest request) {
        return stationInfoInternal(key, request);
    }

    @PostMapping({"/station_info", "/station_info/{key}"})
    public ResponseEntity<String> stationInfoPost(@PathVariable(required = false) String key,
                                                  @RequestBody(required = false) String raw,
                                                  HttpServletRequest request) {
        String k = key != null && !key.isBlank()
                ? key : WavelogAuthService.extractKey(request, WavelogBody.parse(raw, request));
        return stationInfoInternal(k, request);
    }

    private ResponseEntity<String> stationInfoInternal(String key, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                firstNonBlank(key, WavelogAuthService.extractKey(request, null)));
        if (credential == null) {
            return fail(401, "missing or invalid api key");
        }
        auth.touch(credential);
        return json(200, wavelog.stationInfo(credential.userId()));
    }

    /** {@code /api/statistics/{key}}：仪表盘四项统计。 */
    @GetMapping({"/statistics", "/statistics/{key}"})
    public ResponseEntity<String> statistics(@PathVariable(required = false) String key,
                                             HttpServletRequest request) {
        return statisticsInternal(key, request);
    }

    @PostMapping({"/statistics", "/statistics/{key}"})
    public ResponseEntity<String> statisticsPost(@PathVariable(required = false) String key,
                                                 @RequestBody(required = false) String raw,
                                                 HttpServletRequest request) {
        String k = key != null && !key.isBlank()
                ? key : WavelogAuthService.extractKey(request, WavelogBody.parse(raw, request));
        return statisticsInternal(k, request);
    }

    private ResponseEntity<String> statisticsInternal(String key, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                firstNonBlank(key, WavelogAuthService.extractKey(request, null)));
        if (credential == null) {
            // Wavelog 对无效 key 返回全 0 而不是报错（向下兼容老客户端）
            Map<String, Object> zero = new LinkedHashMap<>();
            zero.put("Today", 0);
            zero.put("total_qsos", 0);
            zero.put("month_qsos", 0);
            zero.put("year_qsos", 0);
            return json(201, zero);
        }
        auth.touch(credential);
        return json(201, wavelog.statistics(credential.userId()));
    }

    // ==================================================================
    // 日志簿检查
    // ==================================================================

    /** {@code POST /api/logbook_check_callsign}。 */
    @PostMapping("/logbook_check_callsign")
    public ResponseEntity<String> logbookCheckCallsign(@RequestBody(required = false) String raw,
                                                       HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing api key");
        }
        String slug = text(body, "logbook_public_slug");
        String callsign = text(body, "callsign");
        if (slug == null || callsign == null) {
            return fail(401, "missing fields");
        }
        Logbook logbook = wavelog.logbookOfSlug(slug);
        if (logbook == null) {
            return fail(404, "logbook not found");
        }
        auth.touch(credential);
        boolean found = wavelog.callsignWorked(logbook.getId(), callsign, normalizeBand(text(body, "band")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("callsign", callsign);
        out.put("result", found ? "Found" : "Not Found");
        return json(201, out);
    }

    /** {@code POST /api/logbook_check_grid}。 */
    @PostMapping("/logbook_check_grid")
    public ResponseEntity<String> logbookCheckGrid(@RequestBody(required = false) String raw,
                                                   HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing api key");
        }
        String slug = text(body, "logbook_public_slug");
        String grid = text(body, "grid");
        if (slug == null || grid == null) {
            return fail(401, "missing fields");
        }
        Logbook logbook = wavelog.logbookOfSlug(slug);
        if (logbook == null) {
            return fail(404, "logbook not found");
        }
        auth.touch(credential);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("gridsquare", grid.toUpperCase(Locale.ROOT));
        out.put("result", wavelog.gridResult(logbook.getId(), grid,
                normalizeBand(text(body, "band")), text(body, "cnfm")));
        return json(201, out);
    }

    // ==================================================================
    // 杂项
    // ==================================================================

    /** {@code /api/version}、{@code /api/check_auth}、{@code /api/auth}。 */
    @GetMapping({"/version", "/check_auth", "/check_auth/{key}", "/auth", "/auth/{key}"})
    public ResponseEntity<String> metaGet(@PathVariable(required = false) String key,
                                          HttpServletRequest request) {
        return metaInternal(key, null, request);
    }

    @PostMapping({"/version", "/check_auth", "/check_auth/{key}", "/auth", "/auth/{key}"})
    public ResponseEntity<String> metaPost(@PathVariable(required = false) String key,
                                           @RequestBody(required = false) String raw,
                                           HttpServletRequest request) {
        return metaInternal(key, WavelogBody.parse(raw, request), request);
    }

    private ResponseEntity<String> metaInternal(String key, JsonNode body, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                firstNonBlank(key, WavelogAuthService.extractKey(request, body)));
        if (credential == null) {
            return fail(401, "missing or invalid api key");
        }
        auth.touch(credential);
        Map<String, Object> out = new LinkedHashMap<>();
        // 三个端点共用实现：/version 取 status+version，/check_auth 取 status+rights，
        // 两个字段一起给，任何一端都能取到自己要的键。
        out.put("status", "ok");
        out.put("version", wavelog.version());
        out.put("rights", credential.rights());
        return json(200, out);
    }

    /**
     * {@code POST /api/radio}：WLGate 的 CAT 心跳。
     *
     * <p>只做鉴权与应答，不落库 —— GBQlog 没有 CAT 子系统，回放频率没有意义；
     * 但回 {@code success} 可以让 WLGate 保持在线，QSO 上传不受影响。</p>
     */
    @PostMapping("/radio")
    public ResponseEntity<String> radio(@RequestBody(required = false) String raw,
                                        HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing api key");
        }
        if (!credential.writable()) {
            return fail(403, "API key does not have write permissions");
        }
        if (body.get("radio") == null) {
            return fail(404, "missing radio element in payload");
        }
        auth.touch(credential);
        return json(200, Map.of("status", "success"));
    }

    /** {@code /api/lookup} 与 {@code /api/private_lookup}：呼号 → DXCC / 坐标。 */
    @PostMapping({"/lookup", "/private_lookup"})
    public ResponseEntity<String> lookup(@RequestBody(required = false) String raw,
                                         HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        if (body == null || body.isNull() || !body.isObject()) {
            return fail(400, "wrong JSON");
        }
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return fail(401, "missing api key or session");
        }
        String callsign = text(body, "callsign");
        if (callsign == null) {
            return fail(400, "callsign to lookup not given");
        }
        auth.touch(credential);
        return json(200, wavelog.lookup(credential.userId(), callsign));
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private ResponseEntity<String> json(int status, Object body) {
        try {
            return ResponseEntity.status(status)
                    .contentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8))
                    .body(JSON.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            return ResponseEntity.status(500).body("{\"status\":\"failed\",\"reason\":\"serialize error\"}");
        }
    }

    private ResponseEntity<String> fail(int status, String reason) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "failed");
        out.put("reason", reason);
        return json(status, out);
    }

    private static String text(JsonNode body, String field) {
        if (body == null) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String v = node.asText();
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String text(JsonNode body, String field, String fallback) {
        String v = text(body, field);
        return v == null ? fallback : v;
    }

    private static Long asLong(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        String v = node.asText();
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int asInt(Object v) {
        return v instanceof Number n ? n.intValue() : 0;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    /** Wavelog 的波段枚举是 {@code 20m} 这种小写形式，SAT 特例用大写。 */
    private static String normalizeBand(String band) {
        if (band == null || band.isBlank()) {
            return null;
        }
        String b = band.trim().toLowerCase(Locale.ROOT);
        return b.equals("sat") ? "SAT" : b;
    }
}
