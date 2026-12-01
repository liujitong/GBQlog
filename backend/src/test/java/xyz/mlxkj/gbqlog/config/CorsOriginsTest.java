package xyz.mlxkj.gbqlog.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CORS 白名单判定。
 *
 * <p>这组断言对应一个真实踩过的坑：测试环境用 {@code http://192.168.242.128:8091}
 * 打开页面，登录 POST 带 Origin 被拒，后端只回一行 {@code Invalid CORS request}，
 * 前端只显示「Request failed with status code 403」，看不出是 CORS 配置问题。</p>
 */
class CorsOriginsTest {

    private AppProperties props(String publicBaseUrl, List<String> allowed) {
        AppProperties p = new AppProperties();
        p.setPublicBaseUrl(publicBaseUrl);
        p.getCors().setAllowedOrigins(allowed);
        return p;
    }

    @Test
    void publicBaseUrlOriginIsAlwaysAllowed() {
        CorsOrigins c = new CorsOrigins(props("http://192.168.242.128:8091", List.of()));
        assertTrue(c.isAllowed("http://192.168.242.128:8091"));
        // 大小写与空白不影响
        assertTrue(c.isAllowed(" HTTP://192.168.242.128:8091 "));
        // 端口不同就是另一个来源
        assertFalse(c.isAllowed("http://192.168.242.128:8090"));
        assertTrue(c.allowed().contains("http://192.168.242.128:8091"));
    }

    @Test
    void configuredOriginsAreAllowed() {
        CorsOrigins c = new CorsOrigins(props(null,
                List.of("https://log.example.com", "http://10.0.0.5:8088")));
        assertTrue(c.isAllowed("https://log.example.com"));
        assertTrue(c.isAllowed("http://10.0.0.5:8088"));
        assertFalse(c.isAllowed("https://evil.example.com"));
    }

    @Test
    void loopbackAnyPortIsAllowed() {
        CorsOrigins c = new CorsOrigins(props(null, List.of()));
        assertTrue(c.isAllowed("http://localhost:5173"));
        assertTrue(c.isAllowed("http://localhost:4173"));
        assertTrue(c.isAllowed("http://127.0.0.1:8080"));
        assertTrue(c.isAllowed("http://127.0.0.1:18082"));
        assertFalse(c.isAllowed("http://192.168.1.9:5173"));
    }

    @Test
    void noOriginMeansNotACorsRequest() {
        CorsOrigins c = new CorsOrigins(props("http://a.example.com", List.of()));
        // curl / 服务端调用 / 同源 GET 都不带 Origin，不受 CORS 约束
        assertTrue(c.isAllowed(null));
        assertTrue(c.isAllowed(""));
        assertTrue(c.isAllowed("   "));
    }

    @Test
    void originOfStripsPathAndHandlesPorts() {
        assertEquals("http://192.168.242.128:8091",
                CorsOrigins.originOf("http://192.168.242.128:8091/login?redirect=/dashboard"));
        assertEquals("https://log.example.com",
                CorsOrigins.originOf("https://log.example.com/"));
        assertEquals("https://log.example.com",
                CorsOrigins.originOf("  https://log.example.com/app  "));
        assertNull(CorsOrigins.originOf("not-a-url"));
        assertNull(CorsOrigins.originOf("/relative/path"));
        assertNull(CorsOrigins.originOf(null));
    }
}
