package xyz.mlxkj.gbqlog.security;

/**
 * 认证主体：仅保存必要信息，避免把整个实体放入 SecurityContext。
 *
 * <p>{@code scopes} 只对 API 令牌（{@code X-API-Token}）有值，是令牌自己的授权范围；
 * 用 Bearer 会话（JWT）登录时为空，表示"按账号角色走"，不受令牌范围约束。</p>
 *
 * <p><b>不要把 scope 塞进 {@code role}</b>：角色是账号属性，scope 是"这一把钥匙"的属性，
 * 两者混在一起会让同一账号在不同入口拿到不同角色，权限判定就没法收敛。</p>
 */
public record AuthUser(Long id, String username, String role, String scopes) {

    /** 会话用户（JWT / 内部调用）没有 scope 限制。 */
    public AuthUser(Long id, String username, String role) {
        this(id, username, role, null);
    }

    public boolean isAdmin() {
        return "SYSTEM_ADMIN".equals(role);
    }

    /** 已审批的操作员（全局账号类型）。 */
    public boolean isOperator() {
        return "OPERATOR".equals(role);
    }

    /** 访客/待审批账号：只能看公开信息，或被授予 VIEWER 的日志簿。 */
    public boolean isVisitor() {
        return "VISITOR".equals(role);
    }

    /** true 表示这个主体来自 API 令牌，需要按 {@link #scopes} 收窄权限。 */
    public boolean isApiToken() {
        return scopes != null;
    }
}
