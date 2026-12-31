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
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 微信小程序码与微信内直达链接：
 * <ul>
 *   <li>小程序码：把长令牌压缩成 10 位短码写入 mp_link，再调用微信接口生成不限量小程序码；</li>
 *   <li>URL Link：微信内置浏览器打开公开网页时，按当前通联/卡片记录生成 wxaurl.cn 直达链接，
 *       自动拉起小程序对应页面；网页版仍可并行使用。</li>
 * </ul>
 * 未配置或已停用微信小程序时明确拒绝，不发起任何外部请求。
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
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{8,512}$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long URL_LINK_CACHE_MS = 24 * 3600 * 1000L;
    private static final int URL_LINK_CACHE_MAX = 2048;
    private static final String PAGE_CONFIRM = "pages/confirm/confirm";
    private static final String PAGE_CARD_SIGN = "pages/card-sign/card-sign";

    private final AppProperties props;
    private final MpLinkMapper linkMapper;
    private final WechatMiniProgramClient wechatClient;
    private final MiniProgramSettingsService settings;

    private volatile String cachedToken;
    private volatile long cachedTokenExpireEpoch = 0;
    private volatile String cachedTokenKey = "";
    private final Map<String, CachedUrlLink> urlLinkCache = new ConcurrentHashMap<>();

    /** 是否已配置 AppID/AppSecret（不管启用开关）。 */
    public boolean isConfigured() {
        return settings.effective().configured();
    }

    /** 是否已启用且已配置。 */
    public boolean isAvailable() {
        return settings.effective().available();
    }

    /** 是否开启「微信内打开网页自动跳小程序」。 */
    public boolean isWechatRedirectEnabled() {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        return cfg.available() && cfg.wechatRedirect();
    }

    /** 生成指向公开确认/签收页面的小程序码。 */
    public Map<String, Object> generate(String targetType, String targetToken) {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        if (!cfg.configured()) {
            throw new BizException(400, "本站尚未配置微信小程序 AppID/AppSecret，请改用网页二维码");
        }
        if (!cfg.enabled()) {
            throw new BizException(400, "本站已停用微信小程序码，请改用网页二维码");
        }
        if (targetToken == null || targetToken.isBlank()) {
            throw new BizException(400, "公开链接令牌为空");
        }
        cleanupExpired();
        String scene = createShortLink(targetType, targetToken);
        byte[] png = requestCode(scene);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scene", scene);
        out.put("page", cfg.page());
        out.put("mimeType", "image/png");
        String b64 = Base64.getEncoder().encodeToString(png);
        out.put("imageBase64", b64);
        out.put("dataUrl", "data:image/png;base64," + b64);
        return out;
    }

    /** 管理端「测试生码」：验证 access_token 与 getwxacodeunlimit 配置，不写入 mp_link。 */
    public Map<String, Object> testConnection() {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        if (!cfg.configured()) {
            throw new BizException(400, "请先填写微信小程序 AppID 和 AppSecret");
        }
        if (!cfg.enabled()) {
            throw new BizException(400, "请先启用微信小程序");
        }
        byte[] png = requestCode("gbqtest");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("page", cfg.page());
        out.put("envVersion", cfg.envVersion());
        out.put("width", cfg.width());
        out.put("mimeType", "image/png");
        String b64 = Base64.getEncoder().encodeToString(png);
        out.put("imageBase64", b64);
        out.put("dataUrl", "data:image/png;base64," + b64);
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

    /**
     * 生成微信内打开网页后自动进入小程序的 URL Link。
     * 只返回 wxaurl.cn 官方直达链接；令牌必须已经过公开接口校验。
     */
    public Map<String, Object> wechatEntryUrl(String targetType, String targetToken) {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        if (!cfg.configured()) {
            throw new BizException(400, "本站尚未配置微信小程序");
        }
        if (!cfg.enabled()) {
            throw new BizException(400, "本站已停用微信小程序");
        }
        if (!cfg.wechatRedirect()) {
            throw new BizException(400, "未开启微信内自动打开小程序");
        }
        if (targetToken == null || !TOKEN_PATTERN.matcher(targetToken).matches()) {
            throw new BizException(400, "公开链接令牌无效");
        }
        String path;
        String query;
        switch (targetType) {
            case TARGET_QSO_CONFIRM -> {
                path = PAGE_CONFIRM;
                query = "token=" + targetToken;
            }
            case TARGET_QSO_CARD -> {
                path = PAGE_CONFIRM;
                query = "token=" + targetToken + "&mode=card";
            }
            case TARGET_CARD_SIGN -> {
                path = PAGE_CARD_SIGN;
                query = "token=" + targetToken;
            }
            default -> throw new BizException(400, "不支持的跳转目标");
        }
        long cfgVersion = settings.version();
        long now = System.currentTimeMillis();
        cleanUrlLinkCache(now, cfgVersion);
        String cacheKey = targetType + ":" + targetToken;
        CachedUrlLink cached = urlLinkCache.get(cacheKey);
        if (cached != null && cached.configVersion() == cfgVersion && cached.expiresAt() > now) {
            return Map.of("urlLink", cached.url());
        }
        String urlLink = requestUrlLink(path, query);
        if (urlLinkCache.size() >= URL_LINK_CACHE_MAX) {
            cleanUrlLinkCache(now, cfgVersion);
            if (urlLinkCache.size() >= URL_LINK_CACHE_MAX) {
                urlLinkCache.clear();
            }
        }
        urlLinkCache.put(cacheKey, new CachedUrlLink(urlLink, now + URL_LINK_CACHE_MS, cfgVersion));
        return Map.of("urlLink", urlLink);
    }

    private String requestUrlLink(String path, String query) {
        try {
            return wechatClient.fetchUrlLink(currentAccessToken(false), path, query, 30);
        } catch (WechatMiniProgramClient.WechatApiException e) {
            if (isTokenError(e.errcode())) {
                try {
                    return wechatClient.fetchUrlLink(currentAccessToken(true), path, query, 30);
                } catch (WechatMiniProgramClient.WechatApiException retryErr) {
                    throw new BizException(502, "生成微信小程序直达链接失败：" + retryErr.getMessage());
                }
            }
            throw new BizException(502, "生成微信小程序直达链接失败：" + e.getMessage());
        }
    }

    private void cleanUrlLinkCache(long now, long cfgVersion) {
        urlLinkCache.entrySet().removeIf(e ->
                e.getValue().configVersion() != cfgVersion || e.getValue().expiresAt() <= now);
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
            if (isTokenError(e.errcode())) {
                try {
                    return wechatClient.fetchUnlimitedCode(currentAccessToken(true), scene);
                } catch (WechatMiniProgramClient.WechatApiException retryErr) {
                    throw new BizException(502, "生成小程序码失败：" + retryErr.getMessage());
                }
            }
            throw new BizException(502, "生成小程序码失败：" + e.getMessage());
        }
    }

    private static boolean isTokenError(int errcode) {
        return errcode == 40001 || errcode == 40014 || errcode == 42001;
    }

    private synchronized String currentAccessToken(boolean forceRefresh) {
        MiniProgramSettingsService.RuntimeConfig cfg = settings.effective();
        String key = cfg.appId() + "|" + cfg.appSecret() + "|" + cfg.apiBase();
        long now = Instant.now().getEpochSecond();
        if (!forceRefresh && cachedToken != null
                && key.equals(cachedTokenKey)
                && now + 300 < cachedTokenExpireEpoch) {
            return cachedToken;
        }
        WechatMiniProgramClient.WechatToken token = wechatClient.fetchAccessToken();
        cachedToken = token.token();
        cachedTokenExpireEpoch = now + Math.max(60, token.expiresInSeconds());
        cachedTokenKey = key;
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

    private record CachedUrlLink(String url, long expiresAt, long configVersion) {
    }
}
