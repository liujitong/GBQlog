package xyz.mlxkj.gbqlog.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;

/**
 * 审计上下文：从请求头 / User-Agent / 路径识别操作端，并保存第三方接口（Wavelog / API 令牌）的真实账号。
 *
 * <p>操作端以官方客户端主动发送的 {@code X-GBQ-Client} 与 {@code X-GBQ-Client-Version} 为准；
 * 旧版客户端没有这两个头时，再回退 User-Agent 与路径判断。</p>
 */
public final class AuditRequestContext {

    public static final String HEADER_CLIENT = "X-GBQ-Client";
    public static final String HEADER_CLIENT_VERSION = "X-GBQ-Client-Version";

    public static final String CLIENT_WEB = "WEB";
    public static final String CLIENT_ANDROID = "ANDROID";
    public static final String CLIENT_MINIPROGRAM = "MINIPROGRAM";
    public static final String CLIENT_API = "API";
    public static final String CLIENT_WAVELOG = "WAVELOG";
    public static final String CLIENT_SYSTEM = "SYSTEM";
    public static final String CLIENT_UNKNOWN = "UNKNOWN";

    public static final String ATTR_EXTERNAL_ACCOUNT = AuditRequestContext.class.getName() + ".EXTERNAL_ACCOUNT";

    private static final ThreadLocal<BackgroundClient> BACKGROUND = new ThreadLocal<>();

    private AuditRequestContext() {
    }

    private record BackgroundClient(String clientType, String clientVersion) {
    }

    public static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    /** Wavelog 密钥校验通过后记录真实密钥所属账号；操作人显示仍统一为 OUT。 */
    public static void markExternalAccount(String username) {
        HttpServletRequest request = currentRequest();
        if (request != null && username != null && !username.isBlank()) {
            request.setAttribute(ATTR_EXTERNAL_ACCOUNT, username);
        }
    }

    public static String externalAccount(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        Object value = request.getAttribute(ATTR_EXTERNAL_ACCOUNT);
        return value == null ? null : String.valueOf(value);
    }

    /** 后台线程（异步任务）沿用触发任务的客户端类型，通过 ThreadLocal 传递。 */
    public static void setBackgroundClient(String clientType, String clientVersion) {
        if (clientType == null || clientType.isBlank()) {
            BACKGROUND.remove();
        } else {
            BACKGROUND.set(new BackgroundClient(clientType, clientVersion));
        }
    }

    public static void clearBackgroundClient() {
        BACKGROUND.remove();
    }

    public static String resolveClient(HttpServletRequest request) {
        if (request != null) {
            return resolveFromRequest(request);
        }
        BackgroundClient bg = BACKGROUND.get();
        return bg == null ? null : bg.clientType();
    }

    public static String resolveClientVersion(HttpServletRequest request) {
        if (request != null) {
            return resolveVersionFromRequest(request);
        }
        BackgroundClient bg = BACKGROUND.get();
        return bg == null ? null : bg.clientVersion();
    }

    private static String resolveFromRequest(HttpServletRequest request) {
        if (isWavelogPath(request)) {
            return CLIENT_WAVELOG;
        }
        String mapped = mapClientHeader(request.getHeader(HEADER_CLIENT));
        if (mapped != null) {
            return mapped;
        }
        String ua = request.getHeader("User-Agent");
        if (ua != null) {
            String lower = ua.toLowerCase(Locale.ROOT);
            if (lower.contains("gbqlog-android")) {
                return CLIENT_ANDROID;
            }
            if (lower.contains("miniprogram") || lower.contains("mini program")) {
                return CLIENT_MINIPROGRAM;
            }
            if (lower.contains("mozilla/")) {
                return CLIENT_WEB;
            }
        }
        // 非浏览器 UA（curl / 脚本 / 测试客户端）：归为第三方 API，具体操作人仍由鉴权方式决定
        return CLIENT_API;
    }

    private static String mapClientHeader(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "web", "browser" -> CLIENT_WEB;
            case "android", "app" -> CLIENT_ANDROID;
            case "miniprogram", "mini-program", "mini_program", "wx", "wx_miniprogram",
                 "wechat-miniprogram", "wechat_miniprogram" -> CLIENT_MINIPROGRAM;
            case "api", "external" -> CLIENT_API;
            case "wavelog" -> CLIENT_WAVELOG;
            default -> null;
        };
    }

    private static String resolveVersionFromRequest(HttpServletRequest request) {
        String raw = request.getHeader(HEADER_CLIENT_VERSION);
        if (raw == null || raw.isBlank()) {
            String ua = request.getHeader("User-Agent");
            if (ua != null && ua.startsWith("GBQlog-Android/")) {
                raw = ua.substring("GBQlog-Android/".length());
                int end = raw.indexOf(' ');
                if (end > 0) {
                    raw = raw.substring(0, end);
                }
            }
        }
        return sanitizeVersion(raw);
    }

    private static String sanitizeVersion(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim().replaceAll("[^0-9A-Za-z._+-]", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 32 ? cleaned.substring(0, 32) : cleaned;
    }

    public static boolean isWavelogPath(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String path = pathOf(request);
        return path.equals("/index.php/api") || path.startsWith("/index.php/api/")
                || path.equals("/wavelog/api") || path.startsWith("/wavelog/api/")
                || path.equals("/api/v2") || path.startsWith("/api/v2/");
    }

    public static boolean isPublicPath(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String path = pathOf(request);
        return path.equals("/api/public") || path.startsWith("/api/public/");
    }

    private static String pathOf(HttpServletRequest request) {
        String path = request.getRequestURI() == null ? "" : request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return path;
    }
}