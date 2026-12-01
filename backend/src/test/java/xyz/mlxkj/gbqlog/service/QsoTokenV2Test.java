package xyz.mlxkj.gbqlog.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P0-4：公开链接令牌带 TTL、篡改即拒，旧格式默认关闭（AC-7）。
 */
class QsoTokenV2Test {

    private static final String SECRET = "unit-test-secret-0123456789";

    private static QsoTokenService service(int ttlSeconds, String legacySecret) {
        AppProperties props = new AppProperties();
        props.setQsoTokenSecret(SECRET);
        props.setQsoTokenTtlSeconds(ttlSeconds);
        props.setQsoTokenLegacySecret(legacySecret == null ? "" : legacySecret);
        props.setQsoTokenLegacyEnabled(true);
        return new QsoTokenService(props);
    }

    @Test
    @DisplayName("v2 令牌可解析，且改签发时间 / 改 qsoId 都会被拒")
    void tamperedPayloadRejected() {
        QsoTokenService svc = service(3600, null);
        String token = svc.create(1001L);
        assertEquals(1001L, svc.parse(token), "正常令牌应解析回原 qsoId");

        // 把签发时间往前挪一年：签名对不上
        String text = decode(token);
        String[] parts = text.split("\\.");
        assertEquals("v2", parts[0], "新令牌必须是 v2 格式（带签发时间）");
        long issued = Long.parseLong(parts[2]);
        String changedTime = encode("v2." + parts[1] + "." + (issued - 31_536_000) + "." + parts[3]);
        BizException e1 = assertThrows(BizException.class, () -> svc.parse(changedTime));
        assertEquals(400, e1.getCode(), "改时间戳应 400");

        // 换 qsoId
        String changedId = encode("v2." + (Long.parseLong(parts[1]) + 1) + "." + parts[2] + "." + parts[3]);
        BizException e2 = assertThrows(BizException.class, () -> svc.parse(changedId));
        assertEquals(400, e2.getCode(), "换 qsoId 应 400");
    }

    @Test
    @DisplayName("超过 TTL 的令牌失效")
    void expiredTokenRejected() throws Exception {
        QsoTokenService svc = service(1, null);
        String token = svc.create(2002L);
        assertEquals(2002L, svc.parse(token), "签发当秒仍应有效");
        Thread.sleep(2_100L);
        BizException e = assertThrows(BizException.class, () -> svc.parse(token));
        assertEquals(400, e.getCode(), "超过 TTL 应 400");
        assertTrue(e.getMessage().contains("过期"), "提示应说明已过期：" + e.getMessage());
    }

    @Test
    @DisplayName("v1 旧格式：未配 legacy-secret 时拒绝，配了才兼容")
    void legacyOnlyWhenConfigured() {
        String legacy = v1Token("3003", SECRET);

        BizException e = assertThrows(BizException.class, () -> service(3600, null).parse(legacy));
        assertEquals(400, e.getCode(), "未配置 legacy-secret 时旧格式必须拒绝");

        assertEquals(3003L, service(3600, SECRET).parse(legacy), "配置了旧密钥应兼容 v1 令牌");

        // 旧密钥不对照样拒
        assertThrows(BizException.class, () -> service(3600, "another-legacy-secret").parse(legacy));
    }

    @Test
    @DisplayName("v1 令牌不因换密钥而误判为新格式")
    void v1AndV2Differ() {
        QsoTokenService svc = service(3600, SECRET);
        assertNotEquals(v1Token("4004", SECRET), svc.create(4004L),
                "v1 与 v2 令牌格式必须不同，否则无法区分是否受 TTL 约束");
        assertEquals(4004L, svc.parse(v1Token("4004", SECRET)));
    }

    // ---------------- helpers ----------------

    private static String decode(String token) {
        return new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /** 按 1.9.1 的老算法手工造一个 v1 令牌：{@code qsoId.hmacHex} */
    private static String v1Token(String qsoId, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            StringBuilder sb = new StringBuilder();
            for (byte b : mac.doFinal(qsoId.getBytes(StandardCharsets.UTF_8))) {
                sb.append(String.format("%02x", b));
            }
            return encode(qsoId + "." + sb);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
