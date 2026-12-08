package xyz.mlxkj.gbqlog.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * 公开确认/签收链接令牌：HMAC-SHA256 签名，链接不可枚举。
 *
 * <p><b>v2 格式</b>（默认签发）：{@code base64url("v2.<qsoId>.<签发秒>.<hmac>")}。
 * 带上签发时间才能做 TTL 校验；改 qsoId、改时间戳都会让签名对不上，直接拒绝。</p>
 *
 * <p><b>v1 格式</b>（历史链接）：{@code base64url("<qsoId>.<hmac>")}，<b>不含时间因子，
 * 永久有效</b>。只有运维显式配置了 {@code gbqlog.qso-token-legacy-secret}（且
 * {@code qso-token-legacy-enabled} 未关闭）时才校验旧格式，否则一律拒绝 —— 默认保守，
 * 避免"升级后旧链接永久可用"这条后门一直开着。</p>
 */
@Slf4j
@Service
public class QsoTokenService {

    /** v2 令牌的版本前缀，用来和 v1 的 {@code qsoId.sig} 区分。 */
    private static final String V2 = "v2";

    /**
     * 允许的时钟偏移（秒）。签发时间晚于当前时间超过这个值就视为伪造，
     * 免得误杀容器间几十秒的时钟差，又挡得住把时间戳往前改的玩法。
     */
    private static final long CLOCK_SKEW_SECONDS = 300;

    private final byte[] secret;

    /** 旧格式（v1）的校验密钥；{@code null} 表示不接受 v1 令牌。 */
    private final byte[] legacySecret;

    private final long ttlSeconds;

    public QsoTokenService(AppProperties props) {
        this.secret = bytes(props.getQsoTokenSecret());
        String legacy = props.getQsoTokenLegacySecret();
        boolean legacyOn = props.isQsoTokenLegacyEnabled() && legacy != null && !legacy.isBlank();
        this.legacySecret = legacyOn ? bytes(legacy) : null;
        // 至少 1 秒，避免配置成 0 变成"永远刚过期"这种难排查的状态
        this.ttlSeconds = Math.max(1, props.getQsoTokenTtlSeconds());
        if (legacySecret != null) {
            log.warn("公开链接仍接受 v1 旧格式令牌（qso-token-legacy-secret 已配置）；"
                    + "旧格式不带过期时间，确认存量链接失效后请清空该配置");
        }
    }

    /** 签发 v2 令牌（带签发时间，受 TTL 约束）。 */
    public String create(Long qsoId) {
        String payload = V2 + "." + qsoId + "." + Instant.now().getEpochSecond();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((payload + "." + sign(secret, payload)).getBytes(StandardCharsets.UTF_8));
    }

    /** 签发卡片签收令牌（v2 卡片前缀 c2），签收链接绑定 qsl_card 而不是 QSO。 */
    public String createCard(Long cardId) {
        String payload = "c2." + cardId + "." + Instant.now().getEpochSecond();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((payload + "." + sign(secret, payload)).getBytes(StandardCharsets.UTF_8));
    }

    /** 解析卡片签收令牌，返回 qsl_card id。 */
    public Long parseCard(String token) {
        try {
            String text = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = text.split("\\.");
            if (parts.length != 4 || !"c2".equals(parts[0])) {
                throw invalid();
            }
            String cardId = parts[1];
            String issued = parts[2];
            if (!signatureMatches(sign(secret, "c2." + cardId + "." + issued), parts[3])) {
                throw invalid();
            }
            long ts;
            try {
                ts = Long.parseLong(issued);
            } catch (NumberFormatException e) {
                throw invalid();
            }
            long now = Instant.now().getEpochSecond();
            if (ts > now + CLOCK_SKEW_SECONDS) {
                throw invalid();
            }
            if (now - ts > ttlSeconds) {
                throw new BizException(400, "链接已过期，请向对方索取新的链接");
            }
            return Long.valueOf(cardId);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw invalid();
        }
    }

    /** 解析令牌，返回 QSO id；签名不符、超期、格式不认识一律 400。 */
    public Long parse(String token) {
        try {
            String text = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            return text.startsWith(V2 + ".") ? parseV2(text) : parseV1(text);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw invalid();
        }
    }

    private Long parseV2(String text) {
        String[] parts = text.split("\\.");
        if (parts.length != 4) {
            throw invalid();
        }
        String qsoId = parts[1];
        String issued = parts[2];
        String signature = parts[3];
        // 先验签再信时间戳：否则改一下时间戳就能绕过 TTL
        if (!signatureMatches(sign(secret, V2 + "." + qsoId + "." + issued), signature)) {
            throw invalid();
        }
        long ts;
        try {
            ts = Long.parseLong(issued);
        } catch (NumberFormatException e) {
            throw invalid();
        }
        long now = Instant.now().getEpochSecond();
        if (ts > now + CLOCK_SKEW_SECONDS) {
            throw invalid();
        }
        if (now - ts > ttlSeconds) {
            throw new BizException(400, "链接已过期，请向对方索取新的链接");
        }
        try {
            return Long.valueOf(qsoId);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    /**
     * v1 旧格式：{@code <qsoId>.<hmac>}。
     *
     * <p>没有时间因子，只能靠独立密钥把关：没配 {@code legacy-secret} 就当作普通无效链接，
     * 配了才用那把旧密钥验签 —— 这样运维随时可以把通道关掉，而不用改代码。</p>
     */
    private Long parseV1(String text) {
        int dot = text.lastIndexOf('.');
        if (dot <= 0) {
            throw invalid();
        }
        if (legacySecret == null) {
            throw new BizException(400, "该链接已停用，请向对方索取新链接");
        }
        String payload = text.substring(0, dot);
        String signature = text.substring(dot + 1);
        if (!signatureMatches(sign(legacySecret, payload), signature)) {
            throw invalid();
        }
        try {
            return Long.valueOf(payload);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private static BizException invalid() {
        return new BizException(400, "链接无效或已过期");
    }

    private static byte[] bytes(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
    }

    /** 定长比较，避免按前缀逐字节比较带来的时间侧信道。 */
    private static boolean signatureMatches(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static String sign(byte[] key, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : raw) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
