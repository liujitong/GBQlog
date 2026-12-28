package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.StatService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stats")
@RequiredArgsConstructor
public class StatController {

    private final StatService statService;
    private final AppProperties props;
    private final xyz.mlxkj.gbqlog.service.SiteSettingsService siteSettings;

    @GetMapping("/overview")
    public ApiResponse<Map<String, Object>> overview() {
        return ApiResponse.ok(statService.overview(SecurityUtils.requireUser()));
    }

    /** 仪表板：系统运行 / QSL 卡片 / 设备/台站视角。 */
    @GetMapping("/dashboard")
    public ApiResponse<Map<String, Object>> dashboard(@RequestParam(required = false) Long logbookId) {
        return ApiResponse.ok(statService.dashboard(logbookId, SecurityUtils.requireUser()));
    }

    @GetMapping("/logbook/{id}")
    public ApiResponse<Map<String, Object>> logbook(@PathVariable Long id) {
        return ApiResponse.ok(statService.logbookStats(id, SecurityUtils.requireUser()));
    }

    /** 全盘统计：当前用户能读到的所有日志簿合在一起统计 */
    @GetMapping("/all")
    public ApiResponse<Map<String, Object>> all() {
        return ApiResponse.ok(statService.allStats(SecurityUtils.requireUser()));
    }

    /** 通联实验室（实验功能）：活动日历、成就、DXCC 时间线、奖项进度、时段热力图 */
    @GetMapping("/lab")
    public ApiResponse<Map<String, Object>> lab() {
        return ApiResponse.ok(statService.labStats(SecurityUtils.requireUser()));
    }

    /** 地图分布：按呼号聚合的坐标点 + 国家/网格汇总 */
    @GetMapping("/geo")
    public ApiResponse<Map<String, Object>> geo(@RequestParam(defaultValue = "2000") int limit,
                                                @RequestParam(required = false) Long stationId) {
        return ApiResponse.ok(statService.geoPoints(SecurityUtils.requireUser(), limit, stationId));
    }

    /**
     * 三维地球：逐条 QSO 的坐标（画弧线用）+ 台站起点。
     *
     * @param limit     最多返回多少条最近的通联，默认 3000
     * @param stationId 只看某个台站，不传则全部
     */
    /** 网格地图：4/6 位 Maidenhead 覆盖 + DXCC/省份完成度 + 台站坐标。 */
    @GetMapping("/gridmap")
    public ApiResponse<Map<String, Object>> gridmap() {
        return ApiResponse.ok(statService.gridMap(SecurityUtils.requireUser()));
    }

    @GetMapping("/globe")
    public ApiResponse<Map<String, Object>> globe(
            @RequestParam(defaultValue = "3000") int limit,
            @RequestParam(required = false) Long stationId) {
        return ApiResponse.ok(statService.globe(SecurityUtils.requireUser(), limit, stationId));
    }

    /**
     * 地图底图配置。放在需要登录的接口里，不放到 {@code /api/meta/**} 的匿名白名单，
     * 避免密钥对未登录访客可见。密钥本身是浏览器端密钥（靠 Referer 白名单保护），
     * 前端必须能拿到才能加载瓦片，因此这里原样下发。
     */
    /**
     * 底图配置（需登录）。默认高德免 key 瓦片；天地图走 key；都不配也不影响矢量统计表。
     *
     * <p>密钥只发给登录用户，匿名接口拿不到；高德/腾讯瓦片本身不需要 key，
     * 但叠加的业务点是 WGS84，前端会用 {@code coord} 字段决定是否做 GCJ-02 转换。</p>
     */
    @GetMapping("/map-config")
    public ApiResponse<Map<String, Object>> mapConfig(
            @RequestParam(required = false) String provider) {
        AppProperties.MapConfig m = props.getMap();
        String configured = String.valueOf(siteSettings.publicView().getOrDefault("mapProvider", "gaode"))
                .trim().toLowerCase();
        if (configured.isBlank()) {
            configured = m.getProvider() == null ? "gaode" : m.getProvider().trim().toLowerCase();
        }
        String selected = configured;
        // 个人设置里可临时切换底图；卫星图仍走高德同一套瓦片配置
        if (provider != null && !provider.isBlank()) {
            String p = provider.trim().toLowerCase();
            if (p.equals("gaode-satellite")) {
                selected = "gaode";
            } else if (p.equals("gaode") || p.equals("tencent") || p.equals("tianditu") || p.equals("none")) {
                selected = p;
            }
        }
        provider = selected;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("provider", provider);
        r.put("centerLat", m.getCenterLat());
        r.put("centerLon", m.getCenterLon());
        r.put("zoom", m.getZoom());
        r.put("coord", "gcj02");
        r.put("maxZoom", 18);
        switch (provider) {
            case "none" -> {
                r.put("configured", false);
                r.put("tileUrl", "");
                r.put("attribution", "");
            }
            case "tianditu" -> {
                String key = siteSettings.tiandituKey(m.getTiandituKey() == null ? "" : m.getTiandituKey().trim());
                boolean ok = !key.isBlank();
                r.put("configured", ok);
                r.put("key", key);
                r.put("coord", "wgs84");
                r.put("subdomains", List.of("0", "1", "2", "3", "4", "5", "6", "7"));
                r.put("tileUrl", ok ? "https://t{s}.tianditu.gov.cn/vec_w/wmts?SERVICE=WMTS&REQUEST=GetTile"
                        + "&VERSION=1.0.0&LAYER=vec&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles"
                        + "&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=" + key : "");
                r.put("overlayUrl", ok ? "https://t{s}.tianditu.gov.cn/cva_w/wmts?SERVICE=WMTS&REQUEST=GetTile"
                        + "&VERSION=1.0.0&LAYER=cva&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles"
                        + "&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=" + key : "");
                r.put("attribution", "© 天地图");
                r.put("maxZoom", 18);
            }
            case "tencent" -> {
                r.put("configured", true);
                r.put("subdomains", List.of("0", "1", "2", "3"));
                r.put("tileUrl", "https://rt{s}.map.gtimg.com/tile?z={z}&x={x}&y={y}&type=vector&styleid=3");
                r.put("attribution", "© 腾讯地图");
                r.put("maxZoom", 18);
            }
            default -> {
                // 高德免 key 瓦片：GCJ-02，Web 墨卡托；卫星图另给一层
                r.put("configured", true);
                r.put("provider", "gaode");
                r.put("subdomains", List.of("1", "2", "3", "4"));
                r.put("tileUrl", "https://webrd0{s}.is.autonavi.com/appmaptile"
                        + "?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}");
                r.put("satelliteUrl", "https://webst0{s}.is.autonavi.com/appmaptile"
                        + "?style=6&x={x}&y={y}&z={z}");
                r.put("attribution", "© 高德地图");
                r.put("maxZoom", 18);
            }
        }
        return ApiResponse.ok(r);
    }

    @GetMapping("/global")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ApiResponse<Map<String, Object>> global() {
        return ApiResponse.ok(statService.globalStats());
    }
}
