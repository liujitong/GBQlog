package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 站点外观 / 首页内容配置。值存 app_setting，管理员在「站点设置」修改。
 */
@Service
@RequiredArgsConstructor
public class SiteSettingsService {

    private static final String K = "site.";

    private final AppSettingService settings;

    public Map<String, Object> publicView() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", get("name", "GBQlog"));
        m.put("title", get("title", "业余无线电通联日志"));
        m.put("subtitle", get("subtitle", "记录每一通 QSO、管理 QSL 卡片与 LoTW 确认，支持 ADIF 导入导出、地图与统计分析。"));
        m.put("brandSubtitle", get("brandSubtitle", "Amateur Radio Logbook"));
        m.put("timezone", get("timezone", "Asia/Shanghai"));
        m.put("mapProvider", get("mapProvider", "gaode"));
        m.put("icon", get("icon", ""));
        m.put("background", get("background", ""));
        m.put("heroBgColor", get("heroBgColor", ""));
        m.put("heroBgImage", get("heroBgImage", ""));
        m.put("heroTextColor", get("heroTextColor", ""));
        m.put("bookBgColor", get("bookBgColor", ""));
        m.put("bookBgImage", get("bookBgImage", ""));
        m.put("markdown", get("markdown", ""));
        m.put("qrzUrl", get("qrzUrl", ""));
        m.put("spotCallsigns", get("spotCallsigns", ""));
        m.put("spotSources", get("spotSources", "pota,pskreporter"));
        m.put("openTime", get("openTime", ""));
        m.put("filingNo", get("filingNo", ""));
        m.put("homeStats", get("homeStats", "uptime,qso,dxcc,grids4").replace("vucc", "grids4"));
        m.put("autoUpdate", get("autoUpdate", "true"));
        m.put("showPublicLogs", bool("showPublicLogs", true));
        m.put("showStats", bool("showStats", true));
        m.put("showQrz", bool("showQrz", true));
        m.put("showSpots", bool("showSpots", true));
        m.put("showMarkdown", bool("showMarkdown", true));
        return m;
    }

    /** 管理端视图：附带不在公开页暴露的配置（如天地图 token）。 */
    public Map<String, Object> adminView() {
        Map<String, Object> m = new LinkedHashMap<>(publicView());
        m.put("mapTiandituKey", get("mapTiandituKey", ""));
        return m;
    }

    /** 天地图 token：优先数据库配置，其次环境变量。 */
    public String tiandituKey(String fallback) {
        String v = get("mapTiandituKey", null);
        return v == null || v.isBlank() ? fallback : v;
    }

    @Transactional
    public void save(Map<String, String> body) {
        for (String key : new String[]{"name", "title", "subtitle", "brandSubtitle", "timezone", "mapProvider", "icon", "background",
                "heroBgColor", "heroBgImage", "heroTextColor", "bookBgColor", "bookBgImage", "markdown",
                "qrzUrl", "spotCallsigns", "spotSources", "openTime", "filingNo", "homeStats", "autoUpdate",
                "mapTiandituKey"}) {
            if (body.containsKey(key)) {
                settings.put(K + key, trim(body.get(key)));
            }
        }
        for (String key : new String[]{"showPublicLogs", "showStats", "showQrz", "showSpots", "showMarkdown"}) {
            if (body.containsKey(key)) {
                settings.put(K + key, "true".equalsIgnoreCase(String.valueOf(body.get(key))) ? "true" : "false");
            }
        }
    }

    private String get(String key, String def) {
        String v = settings.get(K + key);
        return v == null || v.isBlank() ? def : v;
    }

    private boolean bool(String key, boolean def) {
        String v = settings.get(K + key);
        return v == null ? def : "true".equalsIgnoreCase(v);
    }

    private static String trim(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        return s.isEmpty() ? null : s;
    }
}
