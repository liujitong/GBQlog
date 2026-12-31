package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import xyz.mlxkj.gbqlog.common.BizException;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信开放接口客户端：换取 access_token、生成不限量小程序码（getwxacodeunlimit）
 * 与 URL Link（generate_urllink）。
 * 每次调用都从 {@link MiniProgramSettingsService} 读取当前生效配置（管理端修改后立即生效）。
 * 网络错误统一转成可读的业务异常，测试中可替换为 Mock。
 */
@Component
@RequiredArgsConstructor
public class WechatMiniProgramClient {

    private final ObjectMapper objectMapper;
    private final MiniProgramSettingsService settings;

    private HttpClient client() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    /** 获取小程序接口调用凭证。 */
    public WechatToken fetchAccessToken() {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        if (!cfg.configured()) {
            throw new BizException(400, "本站尚未配置微信小程序 AppID/AppSecret");
        }
        String url = apiBase(cfg.apiBase()) + "/cgi-bin/token?grant_type=client_credential"
                + "&appid=" + encode(cfg.appId())
                + "&secret=" + encode(cfg.appSecret());
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .GET()
                .build();
        String body = send(req, "获取微信 access_token 失败");
        try {
            JsonNode json = objectMapper.readTree(body);
            if (json.has("errcode") && json.path("errcode").asInt() != 0) {
                throw new BizException(502, "获取微信 access_token 失败："
                        + shortMsg(json.path("errmsg").asText("微信返回错误 " + json.path("errcode").asInt())));
            }
            String token = json.path("access_token").asText("");
            if (token.isBlank()) {
                throw new BizException(502, "获取微信 access_token 失败：响应缺少 access_token");
            }
            return new WechatToken(token, json.path("expires_in").asLong(7200));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "解析微信 access_token 响应失败");
        }
    }

    /** 生成不限量小程序码，返回 PNG 字节。 */
    public byte[] fetchUnlimitedCode(String accessToken, String scene) {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        String url = apiBase(cfg.apiBase()) + "/wxa/getwxacodeunlimit?access_token=" + encode(accessToken);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scene", scene);
        payload.put("page", cfg.page());
        payload.put("check_path", false);
        payload.put("env_version", cfg.envVersion());
        payload.put("width", cfg.width());
        HttpResponse<byte[]> res = postJson(url, payload, "生成小程序码失败");
        byte[] body = res.body();
        String contentType = res.headers().firstValue("Content-Type").orElse("");
        boolean looksJson = contentType.toLowerCase().contains("json")
                || (body.length > 0 && body[0] == '{');
        if (looksJson) {
            try {
                JsonNode err = objectMapper.readTree(body);
                int errcode = err.path("errcode").asInt(0);
                String errmsg = err.path("errmsg").asText("未知错误");
                throw new WechatApiException(errcode, errmsg);
            } catch (WechatApiException e) {
                throw e;
            } catch (Exception e) {
                throw new BizException(502, "生成小程序码失败：微信返回无法解析的内容");
            }
        }
        if (body.length == 0) {
            throw new BizException(502, "生成小程序码失败：微信返回空内容");
        }
        return body;
    }

    /**
     * 生成小程序 URL Link（用于在微信内网页自动拉起小程序）。
     * path 必须是已发布小程序存在的页面且不能带 query；env_version 取自当前配置。
     */
    public String fetchUrlLink(String accessToken, String path, String query, int expireIntervalDays) {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        String url = apiBase(cfg.apiBase()) + "/wxa/generate_urllink?access_token=" + encode(accessToken);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("path", path);
        if (query != null && !query.isBlank()) {
            payload.put("query", query);
        }
        payload.put("expire_type", 1);
        payload.put("expire_interval", Math.max(1, Math.min(30, expireIntervalDays)));
        payload.put("env_version", cfg.envVersion());
        HttpResponse<byte[]> res = postJson(url, payload, "生成微信小程序直达链接失败");
        JsonNode json;
        try {
            json = objectMapper.readTree(res.body());
        } catch (Exception e) {
            throw new BizException(502, "解析微信小程序直达链接响应失败");
        }
        int errcode = json.path("errcode").asInt(0);
        if (errcode != 0) {
            throw new WechatApiException(errcode, json.path("errmsg").asText("微信返回错误 " + errcode));
        }
        String link = json.path("url_link").asText("");
        if (link.isBlank() || !link.startsWith("https://wxaurl.cn/")) {
            throw new BizException(502, "生成微信小程序直达链接失败：返回链接格式异常");
        }
        return link;
    }

    private HttpResponse<byte[]> postJson(String url, Map<String, Object> payload, String fallback) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BizException(502, fallback + "：构造请求失败");
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> res;
        try {
            res = client().send(req, HttpResponse.BodyHandlers.ofByteArray());
        } catch (Exception e) {
            throw new BizException(502, "请求微信接口失败：" + shortMsg(e.getMessage()));
        }
        if (res.statusCode() != 200) {
            throw new BizException(502, "微信接口 HTTP " + res.statusCode());
        }
        return res;
    }

    private String send(HttpRequest req, String fallback) {
        HttpResponse<String> res;
        try {
            res = client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BizException(502, fallback + "：" + shortMsg(e.getMessage()));
        }
        if (res.statusCode() != 200) {
            throw new BizException(502, fallback + "：HTTP " + res.statusCode());
        }
        return res.body();
    }

    private static String apiBase(String base) {
        String b = base == null || base.isBlank() ? "https://api.weixin.qq.com" : base.trim();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static String shortMsg(String s) {
        if (s == null || s.isBlank()) return "网络异常";
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    public record WechatToken(String token, long expiresInSeconds) {
    }

    /** 微信接口返回 JSON 错误时抛出，便于服务层针对 token 失效重试。 */
    public static class WechatApiException extends RuntimeException {
        private final int errcode;

        public WechatApiException(int errcode, String message) {
            super(message);
            this.errcode = errcode;
        }

        public int errcode() {
            return errcode;
        }
    }
}
