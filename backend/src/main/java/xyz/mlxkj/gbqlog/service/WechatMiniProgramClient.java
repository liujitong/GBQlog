package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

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
 * 微信开放接口客户端：只负责换取 access_token 与生成不限量小程序码（getwxacodeunlimit）。
 * 网络错误统一转成可读的业务异常，测试中可替换为 Mock。
 */
@Component
@RequiredArgsConstructor
public class WechatMiniProgramClient {

    private final AppProperties props;
    private final ObjectMapper objectMapper;

    private HttpClient client() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    /** 获取小程序接口调用凭证。 */
    public WechatToken fetchAccessToken() {
        AppProperties.MiniProgram cfg = props.getWechat().getMiniProgram();
        String apiBase = trimBase(cfg.getApiBase());
        String url = apiBase + "/cgi-bin/token?grant_type=client_credential"
                + "&appid=" + encode(cfg.getAppId())
                + "&secret=" + encode(cfg.getAppSecret());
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
        AppProperties.MiniProgram cfg = props.getWechat().getMiniProgram();
        String apiBase = trimBase(cfg.getApiBase());
        String url = apiBase + "/wxa/getwxacodeunlimit?access_token=" + encode(accessToken);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scene", scene);
        payload.put("page", cfg.getPage());
        payload.put("check_path", false);
        payload.put("env_version", cfg.getEnvVersion());
        payload.put("width", cfg.getWidth());
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BizException(502, "构造小程序码请求失败");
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
            throw new BizException(502, "请求微信小程序码接口失败：" + shortMsg(e.getMessage()));
        }
        if (res.statusCode() != 200) {
            throw new BizException(502, "微信小程序码接口 HTTP " + res.statusCode());
        }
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

    private static String encode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static String trimBase(String base) {
        String b = base == null || base.isBlank() ? "https://api.weixin.qq.com" : base.trim();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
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