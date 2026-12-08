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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import xyz.mlxkj.gbqlog.common.WavelogApiException;
import xyz.mlxkj.gbqlog.domain.entity.Logbook;
import xyz.mlxkj.gbqlog.domain.entity.Qso;
import xyz.mlxkj.gbqlog.domain.entity.Station;
import xyz.mlxkj.gbqlog.service.AdifService;
import xyz.mlxkj.gbqlog.service.WavelogAuthService;
import xyz.mlxkj.gbqlog.service.WavelogService;
import xyz.mlxkj.gbqlog.util.WavelogBody;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wavelog REST API v2 兼容层（{@code /index.php/api/v2}、{@code /wavelog/api/v2}）。
 *
 * <p>与 v1 的区别：v2 是真正的 REST —— 资源名单数、动词表意、Bearer 认证，
 * 响应统一走信封：</p>
 * <pre>
 * 成功：{"data": ..., "meta": {page, per_page, count, total, total_pages, has_more}}
 * 失败：{"error": {"code": "validation_error", "message": "..."}}
 * </pre>
 *
 * <p>已实现的资源：{@code status} 与 {@code qso}（list / show / create / delete）。
 * {@code PUT}/{@code PATCH} 暂未实现，会明确返回 405 与允许的方法列表，不会假装成功。</p>
 *
 * <p>认证复用同一个 {@code api_token} 表，不像 Wavelog 那样只认 {@code wl2_} 前缀 ——
 * 这样一把密钥既能走 v1 也能走 v2，少一步折腾。</p>
 */
@Slf4j
@RestController
@RequestMapping({"/index.php/api/v2", "/wavelog/api/v2", "/api/v2",
        "/index.php/api/v2/index.php/api/v2", "/wavelog/api/v2/index.php/api/v2",
        "/wavelog/api/v2/wavelog/api/v2", "/index.php/api/v2/wavelog/api/v2"})
@RequiredArgsConstructor
public class WavelogV2Controller {

    private static final ObjectMapper JSON = JsonMapper.builder()
            .serializationInclusion(JsonInclude.Include.ALWAYS)
            .build();

    private static final String NAME = "GBQlog (Wavelog API v2 compatible)";

    private final WavelogAuthService auth;
    private final WavelogService wavelog;

    // ==================================================================
    // 元信息
    // ==================================================================

    /** {@code GET /api/v2} 与 {@code GET /api/v2/status}，无需认证（与 Wavelog 一致）。 */
    @GetMapping({"", "/", "/status"})
    public ResponseEntity<String> status() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", NAME);
        data.put("status", "ok");
        data.put("version", wavelog.version());
        return ok(data, null);
    }

    // ==================================================================
    // Token（whoami）
    // ==================================================================

    /** {@code GET /api/v2/token}：返回当前 Bearer/API Key 的元数据。 */
    @GetMapping("/token")
    public ResponseEntity<String> tokenInfo(HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        return ok(tokenData(credential), null);
    }

    /**
     * {@code POST /api/v2/token}：兼容部分客户端把 token 当“登录”调用。
     *
     * <p>Wavelog 的 v2 令牌只能在网页端创建，不存在用户名/密码换 token 的接口；
     * 这里仍然要求 Bearer/API Key，并返回同样的 token 元数据，避免客户端在保存配置时
     * 因 405/404 直接判为不兼容。</p>
     */
    @PostMapping("/token")
    public ResponseEntity<String> tokenPost(@RequestBody(required = false) String raw,
                                            HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        String key = WavelogAuthService.extractKey(request, body);
        WavelogAuthService.Credential credential = auth.authenticate(key);
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        return ok(tokenData(credential), null);
    }

    private Map<String, Object> tokenData(WavelogAuthService.Credential credential) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", credential.tokenId());
        data.put("name", "GBQlog API");
        data.put("owner", credential.username());
        data.put("user_id", credential.userId());
        List<String> scopes = new ArrayList<>();
        scopes.add("qso:read");
        scopes.add("station:read");
        if (credential.writable()) {
            scopes.add("qso:write");
        }
        data.put("scopes", scopes);
        data.put("expires_at", null);
        return data;
    }

    // ==================================================================
    // 台站（station profile）
    // ==================================================================

    /**
     * {@code GET /api/v2/station}：列出当前密钥可见的台站。
     *
     * <p>Wavelog v2 客户端（TX5DR / WLGate 等）在保存配置时第一步就是拉台站列表，
     * 缺这个端点会直接 404，客户端就判定「服务端不支持 v2」。
     * 返回结构与 v1 的 {@code /station_info} 一致，外面套 v2 的 {@code data} 信封。</p>
     */
    @GetMapping("/station")
    public ResponseEntity<String> stations(HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        auth.touch(credential);
        return ok(wavelog.stationInfo(credential.userId()), null);
    }

    /** {@code GET /api/v2/station/{id}}：单个台站。 */
    @GetMapping("/station/{id}")
    public ResponseEntity<String> station(@PathVariable String id, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        Long wanted = numericQuiet(id);
        if (wanted == null || wavelog.stationOf(credential.userId(), wanted) == null) {
            return error(404, "not_found", "Station not found");
        }
        auth.touch(credential);
        Map<String, Object> hit = null;
        for (Map<String, Object> row : wavelog.stationInfo(credential.userId())) {
            if (wanted.equals(row.get("station_id"))) {
                hit = row;
                break;
            }
        }
        if (hit == null) {
            return error(404, "not_found", "Station not found");
        }
        return ok(hit, null);
    }

    // ==================================================================
    // QSO 列表 / 导出
    // ==================================================================

    /**
     * {@code GET /api/v2/qso}。
     *
     * @param format   {@code json}（默认）或 {@code adif}（批量同步）
     * @param perPage  每页条数，ADIF 默认 1000、JSON 默认 50，上限 5000
     * @param sinceId  只取 id 大于它的记录，ADIF 增量同步用
     * @param limit    快捷方式：取最新 N 条，覆盖分页参数
     */
    @GetMapping("/qso")
    public ResponseEntity<String> listQso(@RequestParam(required = false) String format,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(name = "per_page", required = false) Integer perPage,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(name = "since_id", required = false) Long sinceId,
                                          @RequestParam(required = false) String band,
                                          @RequestParam(required = false) String mode,
                                          @RequestParam(required = false) String callsign,
                                          @RequestParam(name = "station_id", required = false) String stationId,
                                          HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }

        String fmt = format == null || format.isBlank() ? "json" : format.trim().toLowerCase(Locale.ROOT);
        if (!fmt.equals("json") && !fmt.equals("adif")) {
            return error(400, "validation_error", "Unknown format \"" + fmt + "\". Allowed: json, adif");
        }
        boolean adif = fmt.equals("adif");

        List<Station> stations = resolveStations(credential.userId(), stationId);
        List<Long> logbookIds = wavelog.logbookIdsOf(stations);
        List<Long> stationIds = wavelog.stationIdsOf(stations);

        int maxPerPage = 5000;
        int defaultPerPage = adif ? 1000 : 50;
        int currentPage = page == null || page < 1 ? 1 : page;
        int size = perPage == null || perPage < 1 ? defaultPerPage : Math.min(perPage, maxPerPage);
        boolean ascending = adif;
        if (limit != null) {
            if (limit < 1) {
                return error(400, "validation_error", "limit must be a positive integer");
            }
            currentPage = 1;
            size = Math.min(limit, maxPerPage);
            ascending = false;
        }
        int offset = (currentPage - 1) * size;
        long floor = sinceId == null ? 0 : sinceId;
        String bandFilter = normalizeBand(band);

        List<Qso> rows = wavelog.qsoList(logbookIds, stationIds, callsign, bandFilter, mode, floor, size, offset, ascending, credential.authUser());
        long total = wavelog.countQso(logbookIds, stationIds, callsign, bandFilter, mode, floor, credential.authUser());
        Map<String, Object> meta = meta(currentPage, size, rows.size(), total);

        if (adif) {
            List<Long> ids = new ArrayList<>();
            for (Qso q : rows) {
                ids.add(q.getId());
            }
            Map<String, Object> data = new LinkedHashMap<>();
            if (ids.isEmpty()) {
                data.put("exported", 0);
                data.put("lastfetchedid", floor);
                data.put("adif", null);
                return ok(data, meta);
            }
            // 复用 v1 的导出实现，保证两种接口吐出的 ADIF 完全一致
            AdifService.AdifSlice slice = wavelog.exportByIds(ids, credential.authUser());
            data.put("exported", slice.exported());
            data.put("lastfetchedid", Math.max(floor, slice.lastId()));
            data.put("adif", slice.adif());
            return ok(data, meta);
        }

        List<Map<String, Object>> data = new ArrayList<>(rows.size());
        for (Qso q : rows) {
            data.add(wavelog.formatQso(q));
        }
        return ok(data, meta);
    }

    /** {@code GET /api/v2/qso/{id}}。 */
    @GetMapping("/qso/{id}")
    public ResponseEntity<String> showQso(@PathVariable String id, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        Long qsoId = numeric(id);
        if (qsoId == null) {
            return error(400, "validation_error", "id must be numeric");
        }
        Qso qso = wavelog.qsoOf(credential.authUser(), qsoId);
        if (qso == null) {
            return error(404, "not_found", "QSO not found");
        }
        return ok(wavelog.formatQso(qso), null);
    }

    // ==================================================================
    // 导入
    // ==================================================================

    /**
     * {@code POST /api/v2/qso}。
     *
     * @param importType {@code adif}（默认 adif，取 {@code adif} 字段）或 {@code json}
     */
    @PostMapping("/qso")
    public ResponseEntity<String> createQso(@RequestParam(required = false) String import_type,
                                            @RequestBody(required = false) String raw,
                                            HttpServletRequest request) {
        JsonNode body = WavelogBody.parse(raw, request);
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, body));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        if (!credential.writable()) {
            return error(403, "insufficient_scope", "Token is missing the required scope: qso:write");
        }
        if (body == null || body.isNull() || !body.isObject()) {
            return error(400, "validation_error", "Request body must be a JSON object");
        }
        Long stationId = asLong(body.get("station_profile_id"));
        if (stationId == null || wavelog.stationOf(credential.userId(), stationId) == null) {
            return error(403, "forbidden", "station_profile_id does not belong to the API key owner");
        }
        String type = import_type != null && !import_type.isBlank()
                ? import_type.trim().toLowerCase(Locale.ROOT)
                : text(body, "import_type", "adif");
        String adif = text(body, "adif");
        if (!type.equals("adif")) {
            return error(400, "validation_error",
                    "Only import_type=adif is supported; send ADIF text in \"adif\"");
        }
        if (adif == null) {
            return error(400, "validation_error", "import_type=adif requires a non-empty \"adif\" string");
        }
        try {
            Map<String, Object> result = wavelog.importQso(credential, stationId, adif);
            int imported = num(result.get("imported"));
            int duplicated = num(result.get("duplicated"));
            int failed = num(result.get("failed"));
            @SuppressWarnings("unchecked")
            List<String> messages = (List<String>) result.get("messages");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("parsed", imported + duplicated + failed);
            data.put("imported", imported);
            data.put("skipped", duplicated);
            data.put("messages", messages == null ? List.of() : messages);
            return json(201, data, null);
        } catch (WavelogApiException e) {
            return error(e.getStatus(), "forbidden", e.getMessage());
        }
    }

    // ==================================================================
    // 删除
    // ==================================================================

    /** {@code DELETE /api/v2/qso/{id}}。 */
    @DeleteMapping("/qso/{id}")
    public ResponseEntity<String> deleteQso(@PathVariable String id, HttpServletRequest request) {
        WavelogAuthService.Credential credential = auth.authenticate(
                WavelogAuthService.extractKey(request, null));
        if (credential == null) {
            return error(401, "unauthorized", "Missing API token");
        }
        if (!credential.writable()) {
            return error(403, "insufficient_scope", "Token is missing the required scope: qso:write");
        }
        Long qsoId = numeric(id);
        if (qsoId == null) {
            return error(400, "validation_error", "id must be numeric");
        }
        if (wavelog.qsoOf(credential.authUser(), qsoId) == null) {
            return error(404, "not_found", "QSO not found");
        }
        wavelog.deleteQso(qsoId, credential);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deleted", qsoId);
        return ok(data, null);
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private List<Station> resolveStations(Long userId, String stationId) {
        List<Station> all = wavelog.stationsOf(userId);
        if (stationId == null || stationId.isBlank()) {
            return all;
        }
        List<Long> wanted = new ArrayList<>();
        for (String part : stationId.split(",")) {
            Long id = numericQuiet(part);
            if (id != null) {
                wanted.add(id);
            }
        }
        List<Station> out = new ArrayList<>();
        for (Station station : all) {
            if (wanted.contains(station.getId())) {
                out.add(station);
            }
        }
        return out;
    }

    private static Map<String, Object> meta(int page, int perPage, int count, long total) {
        int totalPages = perPage > 0 ? (int) Math.ceil((double) total / perPage) : 0;
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("page", page);
        meta.put("per_page", perPage);
        meta.put("count", count);
        meta.put("total", total);
        meta.put("total_pages", totalPages);
        meta.put("has_more", page < totalPages);
        return meta;
    }

    private ResponseEntity<String> ok(Object data, Map<String, Object> meta) {
        return json(200, data, meta);
    }

    private ResponseEntity<String> json(int status, Object data, Map<String, Object> meta) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", data);
        if (meta != null) {
            out.put("meta", meta);
        }
        try {
            return ResponseEntity.status(status)
                    .contentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8))
                    .body(JSON.writeValueAsString(out));
        } catch (JsonProcessingException e) {
            return ResponseEntity.status(500).body("{\"error\":{\"code\":\"internal_error\",\"message\":\"serialize error\"}}");
        }
    }

    private ResponseEntity<String> error(int status, String code, String message) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("code", code);
        err.put("message", message == null ? code : message);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("error", err);
        try {
            return ResponseEntity.status(status)
                    .contentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8))
                    .body(JSON.writeValueAsString(out));
        } catch (JsonProcessingException e) {
            return ResponseEntity.status(500).body("{\"error\":{\"code\":\"internal_error\",\"message\":\"serialize error\"}}");
        }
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
        return v == null || v.isBlank() ? null : v;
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
        return numericQuiet(node.asText());
    }

    private static Long numericQuiet(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long numeric(String value) {
        return numericQuiet(value);
    }

    private static int num(Object v) {
        return v instanceof Number n ? n.intValue() : 0;
    }

    private static String normalizeBand(String band) {
        if (band == null || band.isBlank()) {
            return null;
        }
        String b = band.trim().toLowerCase(Locale.ROOT);
        return b.equals("sat") ? "SAT" : b;
    }
}
