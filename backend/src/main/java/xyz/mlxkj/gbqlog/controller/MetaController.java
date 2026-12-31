package xyz.mlxkj.gbqlog.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.service.MiniProgramSettingsService;
import xyz.mlxkj.gbqlog.service.RefDataService;
import xyz.mlxkj.gbqlog.service.SatelliteDataService;
import xyz.mlxkj.gbqlog.service.SiteSettingsService;
import xyz.mlxkj.gbqlog.service.SpotService;
import xyz.mlxkj.gbqlog.service.StatService;
import xyz.mlxkj.gbqlog.service.UpdateService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 无需登录即可获取的公共配置与参考数据。
 */
@RestController
@RequestMapping("/api/meta")
@RequiredArgsConstructor
public class MetaController {

    private final AppProperties props;
    private final RefDataService refDataService;
    private final SatelliteDataService satelliteDataService;
    private final SiteSettingsService siteSettingsService;
    private final SpotService spotService;
    private final UpdateService updateService;
    private final StatService statService;
    private final MiniProgramSettingsService miniProgramSettingsService;

    @GetMapping("/config")
    public ApiResponse<Map<String, Object>> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", props.getVersion());
        m.put("allowRegistration", props.getAuth().isAllowRegistration());
        m.put("emailVerification", props.getAuth().isEmailVerification());
        m.put("rsaEnabled", props.getAuth().isRsaEnabled());
        m.put("publicBaseUrl", props.getPublicBaseUrl());
        MiniProgramSettingsService.RuntimeConfig mp = miniProgramSettingsService.effective();
        m.put("miniprogramEnabled", mp.available());
        m.put("miniprogramWechatRedirect", mp.available() && mp.wechatRedirect());
        m.put("bands", refDataService.bands());
        m.put("modes", refDataService.modes());
        return ApiResponse.ok(m);
    }

    /** 检查 GitHub/Gitee Releases 是否有新版本；force=true 跳过缓存。 */
    @GetMapping("/update")
    public ApiResponse<Map<String, Object>> update(@RequestParam(required = false) Boolean force) {
        return ApiResponse.ok(updateService.check(Boolean.TRUE.equals(force)));
    }

    /** 呼号 Spot（公开页只读）。 */
    @GetMapping("/spots")
    public ApiResponse<List<Map<String, Object>>> spots(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(spotService.latest(limit));
    }

    /** 卫星名称参考库（QSO 表单下拉），空库时前端仍可用 allow-create。 */
    /** 站点名称/标题/首页内容（公开页读取） */
    @GetMapping("/site")
    public ApiResponse<Map<String, Object>> site() {
        return ApiResponse.ok(siteSettingsService.publicView());
    }

    @GetMapping("/satellites")
    public ApiResponse<List<Map<String, Object>>> satellites() {
        return ApiResponse.ok(satelliteDataService.satellites());
    }

    @GetMapping("/bands")
    public ApiResponse<?> bands() {
        return ApiResponse.ok(refDataService.bands());
    }

    @GetMapping("/modes")
    public ApiResponse<?> modes() {
        return ApiResponse.ok(refDataService.modes());
    }

    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(statService.publicStats());
    }

    /**
     * Wavelog 兼容 API 的接入信息，供前端「API 密钥」页面直接展示可复制的地址。
     *
     * <p>地址刻意保留 {@code /index.php/api} 这一段：第三方工具（WLGate、WSJT-X 插件等）
     * 的配置项就是照着 Wavelog 的 URL 填的，去掉 {@code index.php} 反而要用户手工改。</p>
     */
    @GetMapping("/wavelog-api")
    public ApiResponse<Map<String, Object>> wavelogApi() {
        String base = props.getPublicBaseUrl();
        if (base == null || base.isBlank()) {
            base = "";
        } else if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("siteBaseUrl", base + "/");
        m.put("v1BaseUrl", base + "/index.php/api");
        m.put("v2BaseUrl", base + "/index.php/api/v2");
        m.put("v2ShortUrl", base + "/api/v2");
        m.put("aliasBaseUrl", base + "/wavelog/api");
        m.put("endpoints", java.util.List.of(
                "POST   /index.php/api/qso",
                "POST   /index.php/api/get_contacts_adif",
                "GET    /index.php/api/station_info/{key}",
                "GET    /index.php/api/statistics/{key}",
                "POST   /index.php/api/logbook_check_callsign",
                "POST   /index.php/api/logbook_check_grid",
                "POST   /index.php/api/version",
                "POST   /index.php/api/check_auth/{key}",
                "POST   /index.php/api/radio",
                "POST   /index.php/api/lookup"));
        m.put("v2Resources", java.util.List.of("GET /api/v2/status", "GET /api/v2/qso",
                "GET /api/v2/qso/{id}", "POST /api/v2/qso", "DELETE /api/v2/qso/{id}"));
        return ApiResponse.ok(m);
    }
}
