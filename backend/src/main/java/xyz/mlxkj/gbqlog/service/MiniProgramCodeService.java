package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.MpLink;
import xyz.mlxkj.gbqlog.mapper.MpLinkMapper;
import xyz.mlxkj.gbqlog.util.Times;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 微信小程序码：把长令牌压缩成 10 位短码写入 mp_link，再调用微信接口生成不限量小程序码。
 * 未配置 AppID/AppSecret 时明确拒绝，不发起任何外部请求。
 */
@Service
@RequiredArgsConstructor
public class MiniProgramCodeService {

    public static final String TARGET_QSO_CONFIRM = "QSO_CONFIRM";
    public static final String TARGET_QSO_CARD = "QSO_CARD";
    public static final String TARGET_CARD_SIGN = "CARD_SIGN";

    private static final char[] ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789".toCharArray();
    private static final int CODE_LENGTH = 10;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z0-9]{6,32}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppProperties props;
    private final MpLinkMapper linkMapper;
    private final WechatMiniProgramClient wechatClient;

    private volatile String cachedToken;
    private volatile long cachedTokenExpireEpoch = 0;

    public boolean isConfigured() {
        AppProperties.MiniProgram cfg = props.getWechat().getMiniProgram();
        return cfg != null
                && cfg.getAppId() != null && !cfg.getAppId().isBlank()
                && cfg.getAppSecret() != null && !cfg.getAppSecret().isBlank();
    }

    /** 生成指向公开确认/签收页面的小程序码。 */
    public Map<String, Object> generate(String targetType, String targetToken) {
        if (!isConfigured()) {
            throw new BizException(400, "本站尚未配置微信小程序 AppID/AppSecret，请改用网页二维码");
        }
        if (targetToken == null || targetToken.isBlank()) {
            throw new BizException(400, "公开链接令牌为空");
        }
        cleanupExpired();
        String scene = createShortLink(targetType, targetToken);
        byte[] png = requestCode(scene);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scene", scene);
        out.put("page", props.getWechat().getMiniProgram().getPage());
        out.put("mimeType", "image/png");
        out.put("imageBase64", Base64.getEncoder().encodeToString(png));
        out.put("dataUrl", "data:image/png;base64," + Base64.getEncoder().encodeToString(png));
        return out;
    }

    /** 小程序 gateway 页解析 scene：返回跳转所需的页面类型与目标令牌。 */
    public Map<String, Object> resolve(String scene) {
        String code = scene == null ? "" : scene.trim().toLowerCase(Locale.ROOT);
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new BizException(404, "二维码无效或已过期");
        }
        MpLink link = linkMapper.selectById(code);
        if (link == null) {
            throw new BizException(404, "二维码无效或已过期");
        }
        if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Times.now())) {
            throw new BizException(404, "二维码无效或已过期");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scene", code);
        out.put("token", link.getTargetToken());
        switch (link.getTargetType()) {
            case TARGET_QSO_CONFIRM -> {
                out.put("type", "confirm");
                out.put("route", "/pages/confirm/confirm?token=" + link.getTargetToken());
            }
            case TARGET_QSO_CARD -> {
                out.put("type", "qso-card");
                out.put("route", "/pages/confirm/confirm?token=" + link.getTargetToken() + "&mode=card");
            }
            case TARGET_CARD_SIGN -> {
                out.put("type", "card");
                out.put("route", "/pages/card-sign/card-sign?token=" + link.getTargetToken());
            }
            default -> throw new BizException(404, "二维码无效或已过期");
        }
        return out;
    }

    private String createShortLink(String targetType, String targetToken) {
        for (int attempt = 0; attempt < 5; attempt++) {
            MpLink link = new MpLink();
            link.setCode(randomCode());
            link.setTargetType(targetType);
            link.setTargetToken(targetToken);
            link.setCreatedAt(Times.now());
            long ttl = Math.max(1, props.getQsoTokenTtlSeconds());
            link.setExpiresAt(link.getCreatedAt().plusSeconds(ttl + 86_400L));
            try {
                linkMapper.insert(link);
                return link.getCode();
            } catch (DuplicateKeyException e) {
                // 极低概率短码碰撞，换一个重试
            }
        }
        throw new BizException(500, "生成小程序短码失败，请重试");
    }

    private byte[] requestCode(String scene) {
        try {
            return wechatClient.fetchUnlimitedCode(currentAccessToken(false), scene);
        } catch (WechatMiniProgramClient.WechatApiException e) {
            // access_token 过期/失效时刷新一次再试
            if (e.errcode() == 40001 || e.errcode() == 40014 || e.errcode() == 42001) {
                try {
                    return wechatClient.fetchUnlimitedCode(currentAccessToken(true), scene);
                } catch (WechatMiniProgramClient.WechatApiException retryErr) {
                    throw new BizException(502, "生成小程序码失败：" + retryErr.getMessage());
                }
            }
            throw new BizException(502, "生成小程序码失败：" + e.getMessage());
        }
    }

    private synchronized String currentAccessToken(boolean forceRefresh) {
        long now = Instant.now().getEpochSecond();
        if (!forceRefresh && cachedToken != null && now + 300 < cachedTokenExpireEpoch) {
            return cachedToken;
        }
        WechatMiniProgramClient.WechatToken token = wechatClient.fetchAccessToken();
        cachedToken = token.token();
        cachedTokenExpireEpoch = now + Math.max(60, token.expiresInSeconds());
        return cachedToken;
    }

    private void cleanupExpired() {
        try {
            linkMapper.delete(Wrappers.<MpLink>lambdaQuery().lt(MpLink::getExpiresAt, Times.now()));
        } catch (Exception ignored) {
            // 清理失败不影响当前生成
        }
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}