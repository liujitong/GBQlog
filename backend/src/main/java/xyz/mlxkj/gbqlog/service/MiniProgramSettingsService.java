package xyz.mlxkj.gbqlog.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * 微信小程序运行时配置：存 app_setting，管理端改完立即生效；
 * 没有配置的键回落到环境变量（GBQLOG_WX_MP_*）。
 *
 * <p>AppSecret 只写入不回显；管理端视图只返回是否已配置、是否来自数据库。</p>
 */
@Service
@RequiredArgsConstructor
public class MiniProgramSettingsService {

    public static final String KEY_ENABLED = "wxmp.enabled";
    public static final String KEY_APP_ID = "wxmp.appId";
    public static final String KEY_APP_SECRET = "wxmp.appSecret";
    public static final String KEY_PAGE = "wxmp.page";
    public static final String KEY_ENV_VERSION = "wxmp.envVersion";
    public static final String KEY_WIDTH = "wxmp.width";
    public static final String KEY_WECHAT_REDIRECT = "wxmp.wechatRedirect";

    private static final int DEFAULT_WIDTH = 430;
    private static final int MIN_WIDTH = 280;
    private static final int MAX_WIDTH = 1280;
    private static final String DEFAULT_PAGE = "pages/gateway/gateway";
    private static final String DEFAULT_API_BASE = "https://api.weixin.qq.com";
    private static final Pattern APPID_PATTERN = Pattern.compile("^wx[0-9a-fA-F]{16}$");
    private static final Pattern PAGE_PATTERN = Pattern.compile("^[A-Za-z0-9_][A-Za-z0-9_./-]{0,127}$");

    private final AppProperties props;
    private final AppSettingService settings;
    private final AtomicLong version = new AtomicLong();

    /** 配置变更版本号：用于让小程序码链接缓存、URL Link 缓存立即失效。 */
    public long version() {
        return version.get();
    }

    /** 当前生效配置（数据库覆盖环境变量）。 */
    public RuntimeConfig effective() {
        AppProperties.MiniProgram env = envConfig();
        String envAppId = trim(env == null ? null : env.getAppId());
        String envSecret = trim(env == null ? null : env.getAppSecret());
        String envPage = trim(env == null ? null : env.getPage());
        String envVersionRaw = trim(env == null ? null : env.getEnvVersion());
        int envWidth = env == null ? DEFAULT_WIDTH : env.getWidth();
        String envApiBase = trim(env == null ? null : env.getApiBase());

        String dbEnabled = settings.get(KEY_ENABLED);
        String dbAppId = settings.get(KEY_APP_ID);
        String dbSecret = settings.get(KEY_APP_SECRET);
        String dbPage = settings.get(KEY_PAGE);
        String dbEnvVersion = settings.get(KEY_ENV_VERSION);
        String dbWidth = settings.get(KEY_WIDTH);
        String dbRedirect = settings.get(KEY_WECHAT_REDIRECT);

        String appId = dbAppId != null ? dbAppId : envAppId;
        String appSecret = dbSecret != null ? dbSecret : envSecret;
        boolean configured = !appId.isBlank() && !appSecret.isBlank();
        boolean enabled = dbEnabled == null ? configured : parseBool(dbEnabled, true);
        boolean wechatRedirect = dbRedirect == null || parseBool(dbRedirect, true);
        String page = normalizePage(dbPage != null ? dbPage : envPage);
        String envVersion = normalizeEnvVersion(dbEnvVersion != null ? dbEnvVersion : envVersionRaw);
        int width = clampWidth(parseInt(dbWidth, envWidth, DEFAULT_WIDTH));
        String apiBase = envApiBase.isBlank() ? DEFAULT_API_BASE : envApiBase;
        boolean anyDb = dbEnabled != null || dbAppId != null || dbSecret != null
                || dbPage != null || dbEnvVersion != null || dbWidth != null || dbRedirect != null;
        String source = anyDb ? "DB" : (configured ? "ENV" : "NONE");
        return new RuntimeConfig(
                enabled, configured, enabled && configured, wechatRedirect,
                appId, appSecret, page, envVersion, width, apiBase, dbSecret != null, source);
    }

    /** 管理端视图：绝不返回 AppSecret 明文。 */
    public Map<String, Object> adminView() {
        RuntimeConfig cfg = effective();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", cfg.enabled());
        out.put("configured", cfg.configured());
        out.put("available", cfg.available());
        out.put("wechatRedirect", cfg.wechatRedirect());
        out.put("appId", cfg.appId());
        out.put("hasAppSecret", !cfg.appSecret().isBlank());
        out.put("appSecretFromDb", cfg.secretFromDb());
        out.put("page", cfg.page());
        out.put("envVersion", cfg.envVersion());
        out.put("width", cfg.width());
        out.put("apiBase", cfg.apiBase());
        out.put("source", cfg.source());
        return out;
    }

    /**
     * 保存配置。appId/page/envVersion/width 传空串表示清除数据库覆盖并回落到环境变量；
     * appSecret 留空表示保持不变，clearSecret=true 表示清除已保存的数据库密钥。
     */
    @Transactional
    public Map<String, Object> save(Map<String, String> body) {
        Map<String, String> b = body == null ? Map.of() : body;
        RuntimeConfig current = effective();
        AppProperties.MiniProgram env = envConfig();
        String envAppId = trim(env == null ? null : env.getAppId());
        String envSecret = trim(env == null ? null : env.getAppSecret());

        boolean hasEnabled = b.containsKey("enabled");
        boolean newEnabled = hasEnabled ? parseBool(b.get("enabled"), current.enabled()) : current.enabled();
        boolean hasRedirect = b.containsKey("wechatRedirect");
        boolean newRedirect = hasRedirect
                ? parseBool(b.get("wechatRedirect"), current.wechatRedirect())
                : current.wechatRedirect();

        boolean appIdPresent = b.containsKey("appId");
        String appIdInput = null;
        if (appIdPresent) {
            appIdInput = trimToNull(b.get("appId"));
            if (appIdInput != null && !APPID_PATTERN.matcher(appIdInput).matches()) {
                throw new BizException(400, "AppID 格式不正确，应为 wx 开头的 18 位小程序 AppID");
            }
        }

        String secretInput = trimToNull(b.get("appSecret"));
        if (secretInput != null) {
            if (secretInput.length() > 256 || hasControlChar(secretInput)) {
                throw new BizException(400, "AppSecret 格式不正确");
            }
        }
        boolean clearSecret = parseBool(b.get("clearSecret"), false);

        boolean pagePresent = b.containsKey("page");
        String pageInput = null;
        if (pagePresent) {
            pageInput = trimToNull(b.get("page"));
            if (pageInput != null) {
                pageInput = stripLeadingSlash(pageInput);
                if (pageInput.contains("..") || !PAGE_PATTERN.matcher(pageInput).matches()) {
                    throw new BizException(400, "生码落地页格式不正确，应类似 pages/gateway/gateway");
                }
            }
        }

        boolean envPresent = b.containsKey("envVersion");
        String envVersionInput = null;
        if (envPresent) {
            envVersionInput = trimToNull(b.get("envVersion"));
            if (envVersionInput != null) {
                envVersionInput = envVersionInput.toLowerCase(Locale.ROOT);
                if (!isValidEnvVersion(envVersionInput)) {
                    throw new BizException(400, "小程序环境只能是 release、trial 或 develop");
                }
            }
        }

        boolean widthPresent = b.containsKey("width");
        Integer widthInput = null;
        if (widthPresent) {
            String rawWidth = trimToNull(b.get("width"));
            if (rawWidth != null) {
                int w;
                try {
                    w = Integer.parseInt(rawWidth);
                } catch (NumberFormatException e) {
                    throw new BizException(400, "小程序码尺寸必须是 280–1280 的整数");
                }
                if (w < MIN_WIDTH || w > MAX_WIDTH) {
                    throw new BizException(400, "小程序码尺寸必须在 280–1280 之间");
                }
                widthInput = w;
            }
        }

        String candidateAppId;
        if (appIdPresent) {
            candidateAppId = appIdInput == null ? envAppId : appIdInput;
        } else {
            candidateAppId = current.appId();
        }
        String candidateSecret;
        if (clearSecret) {
            candidateSecret = envSecret;
        } else if (secretInput != null) {
            candidateSecret = secretInput;
        } else {
            candidateSecret = current.appSecret();
        }
        boolean candidateConfigured = !candidateAppId.isBlank() && !candidateSecret.isBlank();
        if (newEnabled && !candidateConfigured) {
            throw new BizException(400, "启用微信小程序需要填写 AppID 和 AppSecret（或由环境变量提供）");
        }

        if (hasEnabled) {
            settings.put(KEY_ENABLED, newEnabled ? "true" : "false");
        }
        if (appIdPresent) {
            settings.put(KEY_APP_ID, appIdInput);
        }
        if (clearSecret) {
            settings.remove(KEY_APP_SECRET);
        } else if (secretInput != null) {
            settings.put(KEY_APP_SECRET, secretInput);
        }
        if (pagePresent) {
            settings.put(KEY_PAGE, pageInput);
        }
        if (envPresent) {
            settings.put(KEY_ENV_VERSION, envVersionInput);
        }
        if (widthPresent) {
            settings.put(KEY_WIDTH, widthInput == null ? null : String.valueOf(widthInput));
        }
        if (hasRedirect) {
            settings.put(KEY_WECHAT_REDIRECT, newRedirect ? "true" : "false");
        }
        version.incrementAndGet();
        return adminView();
    }

    private AppProperties.MiniProgram envConfig() {
        return props.getWechat() == null ? null : props.getWechat().getMiniProgram();
    }

    private static String normalizePage(String raw) {
        String page = stripLeadingSlash(trim(raw));
        return page.isBlank() ? DEFAULT_PAGE : page;
    }

    private static String stripLeadingSlash(String s) {
        String out = s == null ? "" : s;
        while (out.startsWith("/")) {
            out = out.substring(1);
        }
        return out;
    }

    private static String normalizeEnvVersion(String raw) {
        String v = trim(raw).toLowerCase(Locale.ROOT);
        return isValidEnvVersion(v) ? v : "release";
    }

    private static boolean isValidEnvVersion(String v) {
        return "release".equals(v) || "trial".equals(v) || "develop".equals(v);
    }

    private static int clampWidth(int width) {
        if (width <= 0) {
            return DEFAULT_WIDTH;
        }
        return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width));
    }

    private static int parseInt(String raw, int fallback, int defaultVal) {
        if (raw == null || raw.isBlank()) {
            return fallback > 0 ? fallback : defaultVal;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback > 0 ? fallback : defaultVal;
        }
    }

    private static boolean parseBool(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(v) || "1".equals(v) || "yes".equals(v) || "on".equals(v)) {
            return true;
        }
        if ("false".equals(v) || "0".equals(v) || "no".equals(v) || "off".equals(v)) {
            return false;
        }
        return fallback;
    }

    private static boolean hasControlChar(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String trimToNull(String s) {
        String out = trim(s);
        return out.isEmpty() ? null : out;
    }

    public record RuntimeConfig(
            boolean enabled,
            boolean configured,
            boolean available,
            boolean wechatRedirect,
            String appId,
            String appSecret,
            String page,
            String envVersion,
            int width,
            String apiBase,
            boolean secretFromDb,
            String source
    ) {
    }
}
