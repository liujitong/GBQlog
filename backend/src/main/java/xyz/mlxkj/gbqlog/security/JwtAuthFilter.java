package xyz.mlxkj.gbqlog.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import xyz.mlxkj.gbqlog.domain.entity.ApiToken;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.mapper.ApiTokenMapper;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.service.AccessService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final ApiTokenMapper apiTokenMapper;
    private final AppUserMapper appUserMapper;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, java.io.IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            // Bearer 会话优先：会话代表"人"，不受 API 令牌的 scope 约束
            AuthUser user = resolveFromBearer(request);
            if (user == null) {
                user = resolveFromApiToken(request);
                // 只读令牌不能写：统一在这里判一次，别指望每个 Controller 都记得
                if (user != null && requiresWrite(request.getMethod()) && !scopeAllowsWrite(request, user)) {
                    denyReadOnlyToken(response);
                    return;
                }
            }
            if (user != null) {
                var authority = new SimpleGrantedAuthority("ROLE_" + user.role());
                var authentication = new UsernamePasswordAuthenticationToken(user, null, List.of(authority));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }
        chain.doFilter(request, response);
    }

    /** 安全方法不需要写权限。 */
    private static boolean requiresWrite(String method) {
        return !("GET".equalsIgnoreCase(method)
                || "HEAD".equalsIgnoreCase(method)
                || "OPTIONS".equalsIgnoreCase(method)
                || "TRACE".equalsIgnoreCase(method));
    }

    /**
     * 这些路径自带鉴权（Wavelog 兼容层按自己的 {@code Credential} 判读写），
     * 或压根不消费令牌（登录/公开页），不能在这里按 scope 一刀切。
     */
    private static final List<String> SCOPE_EXEMPT_PREFIXES = List.of(
            "/index.php/", "/wavelog/", "/api/v2", "/api/auth/", "/api/public/");

    private static boolean scopeAllowsWrite(HttpServletRequest request, AuthUser user) {
        String path = request.getRequestURI();
        for (String prefix : SCOPE_EXEMPT_PREFIXES) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return AccessService.tokenAllowsWrite(user);
    }

    private static void denyReadOnlyToken(HttpServletResponse response) throws java.io.IOException {
        response.setStatus(403);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(
                "{\"code\":403,\"message\":\"该 API 令牌只有读取权限，不能执行写操作\"}");
    }

    private AuthUser resolveFromBearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        AuthUser parsed = jwtService.parseAccessUser(header.substring(7).trim());
        if (parsed == null) {
            return null;
        }
        // 角色/状态以数据库为准：管理员刚降权、禁用或审批通过的账号，
        // 旧 JWT 不能继续带着旧权限使用。
        AppUser current = appUserMapper.selectById(parsed.id());
        if (current == null || !"ACTIVE".equals(current.getStatus())) {
            return null;
        }
        return new AuthUser(current.getId(), current.getUsername(), current.getRole());
    }

    private AuthUser resolveFromApiToken(HttpServletRequest request) {
        String raw = request.getHeader("X-API-Token");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        ApiToken token = apiTokenMapper.findByTokenHash(sha256(raw.trim()));
        if (token == null) {
            return null;
        }
        AppUser user = appUserMapper.selectById(token.getUserId());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return null;
        }
        // scopes 为空串/NULL 的存量令牌：保留原始值让 AccessService 按"只读"处理，
        // 绝不在这里兜底成"全量权限"（那正是 P0-3 的权限绕过形态）
        String scopes = token.getScopes();
        if (scopes == null || scopes.isBlank()) {
            warnBlankScopeOnce(token);
        }
        return new AuthUser(user.getId(), user.getUsername(), user.getRole(), scopes == null ? "" : scopes);
    }

    private static final java.util.concurrent.atomic.AtomicBoolean BLANK_SCOPE_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** 存量令牌 scope 为空的告警只打一次，避免刷屏；语义见 {@link AccessService#legacyScopeLevel()}。 */
    private static void warnBlankScopeOnce(ApiToken token) {
        if (BLANK_SCOPE_WARNED.compareAndSet(false, true)) {
            log.warn("API 令牌 id={} 的 scopes 为空，按【只读】处理（存量令牌不静默给全量权限）；"
                    + "如需写权限请重新签发令牌", token.getId());
        }
    }

    public static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
