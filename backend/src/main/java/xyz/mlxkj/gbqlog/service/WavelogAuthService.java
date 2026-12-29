package xyz.mlxkj.gbqlog.service;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.domain.entity.ApiToken;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.mapper.ApiTokenMapper;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.JwtAuthFilter;
import xyz.mlxkj.gbqlog.util.Times;

import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Wavelog 兼容 API 的密钥校验。
 *
 * <p><b>复用而非另建</b>：密钥存储沿用项目已有的 {@code api_token} 表
 * （SHA-256 哈希、可设过期、{@code X-API-Token} 头已可用），不新建 {@code api_key} 表。
 * Wavelog 的 {@code rights="r"/"rw"} 用 {@code scopes} 表达：</p>
 * <ul>
 *   <li>{@code qso:write}（或 {@code wavelog:rw}、{@code *}）→ 读写，等价 Wavelog 的 {@code rw}</li>
 *   <li>{@code qso:read} → 只读，等价 Wavelog 的 {@code r}</li>
 * </ul>
 *
 * <p>与 Wavelog 一致，{@code authorize()} 的语义是：0 = 无效，1 = 只读，2 = 读写。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WavelogAuthService {

    /** 最近使用时间最多每分钟刷一次，避免高频轮询把库写热。 */
    private static final long TOUCH_INTERVAL_SECONDS = 60;

    private final ApiTokenMapper tokenMapper;
    private final AppUserMapper userMapper;
    private final JdbcTemplate jdbc;

    /**
     * 已认证的调用方。
     *
     * @param level 0 无效 / 1 只读 / 2 读写，与 Wavelog 的 authorize() 返回值同义
     */
    public record Credential(Long tokenId, Long userId, String username, String role, int level) {

        public boolean readable() {
            return level > 0;
        }

        public boolean writable() {
            return level >= 2;
        }

        public String rights() {
            return level >= 2 ? "rw" : "r";
        }

        public AuthUser authUser() {
            return new AuthUser(userId, username, role);
        }
    }

    /**
     * 校验明文密钥。
     *
     * @return 校验通过返回调用方信息；密钥不存在、已过期或用户被禁用返回 {@code null}
     */
    public Credential authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        ApiToken token = tokenMapper.findByTokenHash(JwtAuthFilter.sha256(rawKey.trim()));
        if (token == null) {
            return null;
        }
        AppUser user = userMapper.selectById(token.getUserId());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return null;
        }
        int level = levelOf(token.getScopes());
        if (level == 0) {
            return null;
        }
        // 标记本次请求来自第三方 Wavelog 接口，审计操作人统一显示 OUT、真实账号写入 actorAccount
        xyz.mlxkj.gbqlog.security.AuditRequestContext.markExternalAccount(user.getUsername());
        return new Credential(token.getId(), user.getId(), user.getUsername(), user.getRole(), level);
    }

    /** 刷新 last_used_at（节流：一分钟内不重复写）。 */
    public void touch(Credential credential) {
        if (credential == null) {
            return;
        }
        try {
            LocalDateTime now = Times.now();
            jdbc.update("UPDATE api_token SET last_used_at = ? WHERE id = ? "
                            + "AND (last_used_at IS NULL OR last_used_at < ?)",
                    now, credential.tokenId(), now.minusSeconds(TOUCH_INTERVAL_SECONDS));
        } catch (Exception e) {
            log.debug("刷新 API 密钥使用时间失败：{}", e.getMessage());
        }
    }

    /**
     * 从请求里取明文密钥，兼容第三方工具的几种常见传法：
     * {@code Authorization: Bearer xxx}、{@code X-API-Key}、{@code X-API-Token}，
     * 以及 Wavelog 原生做法 —— JSON 体里的 {@code key} 字段。
     */
    public static String extractKey(HttpServletRequest request, JsonNode body) {
        String bearer = bearer(request);
        if (bearer != null) {
            return bearer;
        }
        String header = request.getHeader("X-API-Key");
        if (header == null || header.isBlank()) {
            header = request.getHeader("X-API-Token");
        }
        if (header != null && !header.isBlank()) {
            return header.trim();
        }
        if (body != null) {
            JsonNode node = body.get("key");
            if (node != null && !node.isNull()) {
                return node.asText();
            }
        }
        return null;
    }

    /** 只取 Authorization: Bearer。 */
    public static String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String value = header.substring(7).trim();
        return value.isEmpty() ? null : value;
    }

    /**
     * {@code scopes} → 权限等级。
     *
     * <p>取所有条目里最高的一个：{@code *}、{@code wavelog:rw}、任意 {@code :write}
     * 视为读写；{@code :read} 视为只读。存量令牌的 {@code qso:write} 自然落到读写。</p>
     */
    static int levelOf(String scopes) {
        if (scopes == null || scopes.isBlank()) {
            return 0;
        }
        int level = 0;
        for (String part : scopes.toLowerCase(Locale.ROOT).split(",")) {
            String s = part.trim();
            if (s.isEmpty()) {
                continue;
            }
            if (s.equals("*") || s.equals("wavelog:rw") || s.endsWith(":write") || s.equals("write")) {
                return 2;
            }
            if (s.endsWith(":read") || s.equals("read")) {
                level = Math.max(level, 1);
            }
        }
        return level;
    }
}
