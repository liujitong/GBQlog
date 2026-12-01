package xyz.mlxkj.gbqlog.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * CORS 允许来源的唯一判定处。
 *
 * <p>允许来源 = {@code GBQLOG_CORS_ORIGINS} 列表 + {@code GBQLOG_PUBLIC_URL} 的 origin
 * + 本地回环（localhost / 127.0.0.1 任意端口，方便开发时换端口）。</p>
 *
 * <p><b>为什么单独抽一个类</b>：{@link SecurityConfig} 用它装配 CORS，
 * {@link CorsRejectLogger} 用它判断要不要打日志。两边共用一份规则，
 * 才不会出现「放行的和记日志的口径不一致」。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CorsOrigins {

    private final AppProperties props;

    /** 已解析的允许来源（配置 + publicBaseUrl 的 origin）。 */
    public List<String> allowed() {
        Set<String> origins = new LinkedHashSet<>(props.getCors().getAllowedOrigins());
        String o = originOf(props.getPublicBaseUrl());
        if (o != null) {
            origins.add(o);
        }
        return List.copyOf(origins);
    }

    /** 本地回环：不限端口。 */
    public List<String> loopbackPatterns() {
        return List.of("http://localhost:[*]", "http://127.0.0.1:[*]");
    }

    /**
     * 这个 Origin 是否允许。
     *
     * <p>没有 Origin（同源 GET、curl、服务端调用）一律放行 —— CORS 本来就只管带 Origin 的请求。</p>
     */
    public boolean isAllowed(String origin) {
        if (!StringUtils.hasText(origin)) {
            return true;
        }
        String o = origin.trim().toLowerCase(Locale.ROOT);
        for (String allowed : allowed()) {
            if (allowed != null && allowed.trim().toLowerCase(Locale.ROOT).equals(o)) {
                return true;
            }
        }
        String host = o;
        int idx = host.indexOf("://");
        if (idx > 0) {
            host = host.substring(idx + 3);
        }
        String hostOnly = host.contains(":") ? host.substring(0, host.lastIndexOf(':')) : host;
        return hostOnly.equals("localhost") || hostOnly.equals("127.0.0.1");
    }

    /** {@code http://host:port/path} → {@code http://host:port}，非法输入返回 null。 */
    public static String originOf(String url) {
        if (!StringUtils.hasText(url)) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
