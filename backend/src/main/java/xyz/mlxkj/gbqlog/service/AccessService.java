package xyz.mlxkj.gbqlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.domain.entity.LogbookOperator;
import xyz.mlxkj.gbqlog.mapper.LogbookOperatorMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;

import java.util.Locale;

/**
 * 多操作员权限判定：OWNER > OPERATOR > VIEWER，系统管理员拥有全部权限。
 */
@Service
@RequiredArgsConstructor
public class AccessService {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String OPERATOR = "OPERATOR";
    public static final String VIEWER = "VIEWER";

    /** 兼容旧库/旧调用点：OWNER 已改名为 SUPER_ADMIN。 */
    public static final String OWNER = SUPER_ADMIN;

    private final LogbookOperatorMapper operatorMapper;

    public String role(Long logbookId, AuthUser user) {
        if (user == null) {
            return null;
        }
        if (user.isAdmin()) {
            return SUPER_ADMIN;
        }
        LogbookOperator row = operatorMapper.selectOne(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getLogbookId, logbookId)
                .eq(LogbookOperator::getUserId, user.id()));
        if (row == null) {
            return null;
        }
        String memberRole = "OWNER".equals(row.getRole()) ? SUPER_ADMIN : row.getRole();
        // 账号类型是访客时，只承认只读成员关系；防止“降为访客但残留操作员成员行”继续写数据
        if (user.isVisitor()) {
            return VIEWER.equals(memberRole) ? VIEWER : null;
        }
        return memberRole;
    }

    public boolean canRead(Long logbookId, AuthUser user) {
        return role(logbookId, user) != null;
    }

    public boolean canWrite(Long logbookId, AuthUser user) {
        if (user == null || user.isVisitor()) {
            return false;
        }
        String role = role(logbookId, user);
        return SUPER_ADMIN.equals(role) || OPERATOR.equals(role);
    }

    /** 只有日志簿超级管理员（或全局管理员）能管理成员、台站、LoTW 等。 */
    public boolean canManage(Long logbookId, AuthUser user) {
        return SUPER_ADMIN.equals(role(logbookId, user));
    }

    /** 能否看到全量数据；操作员只看自己的 QSO/卡片/统计。 */
    public boolean canSeeAll(Long logbookId, AuthUser user) {
        return canManage(logbookId, user);
    }

    public void requireRead(Long logbookId, AuthUser user) {
        if (!canRead(logbookId, user)) {
            throw BizException.forbidden("无权访问该日志簿");
        }
    }

    public void requireWrite(Long logbookId, AuthUser user) {
        if (!canWrite(logbookId, user)) {
            throw BizException.forbidden("无权修改该日志簿");
        }
    }

    public void requireManage(Long logbookId, AuthUser user) {
        if (!canManage(logbookId, user)) {
            throw BizException.forbidden("仅日志簿超级管理员可执行该操作");
        }
    }

    /** LoTW 证书/签名是呼号级操作：只有全局管理员或任意日志簿超级管理员可用。 */
    public void requireLotwManager(AuthUser user) {
        if (user == null) {
            throw BizException.forbidden("无权操作 LoTW");
        }
        if (user.isAdmin()) {
            return;
        }
        long n = operatorMapper.selectCount(Wrappers.<LogbookOperator>lambdaQuery()
                .eq(LogbookOperator::getUserId, user.id())
                .eq(LogbookOperator::getRole, SUPER_ADMIN));
        if (n == 0) {
            throw BizException.forbidden("仅日志簿超级管理员可操作 LoTW");
        }
    }

    public void requireOperator(AuthUser user) {
        if (user == null || !(user.isAdmin() || user.isOperator())) {
            throw BizException.forbidden("操作员权限不足");
        }
    }

    // ------------------------------------------------------------------
    // API 令牌授权范围（scope）
    // ------------------------------------------------------------------

    /** 只读等级：只允许 GET/HEAD 之类的安全方法。 */
    public static final int SCOPE_READ = 1;

    /** 读写等级：允许写操作。 */
    public static final int SCOPE_WRITE = 2;

    /**
     * {@code api_token.scopes} → 权限等级，语义与 {@code WavelogAuthService.levelOf} 保持一致：
     * {@code *}、{@code wavelog:rw}、{@code xxx:write}、{@code write} → 2；
     * {@code xxx:read}、{@code read} → 1；认不出来 → 0。
     *
     * @param scopes 逗号分隔的 scope 串；{@code null}/空串返回 0（没有任何授权）
     */
    public static int scopeLevel(String scopes) {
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
                return SCOPE_WRITE;
            }
            if (s.endsWith(":read") || s.equals("read")) {
                level = Math.max(level, SCOPE_READ);
            }
        }
        return level;
    }

    /**
     * 存量令牌（{@code scopes} 为 NULL 或空串）的等级：<b>按只读处理</b>。
     *
     * <p>选择只读而不是"默认全量"的理由：这个字段本来就不该为空（V1 建表时有
     * {@code NOT NULL DEFAULT 'qso:write'}），出现空值只可能是历史数据或人工改库，
     * 属于"来源不明"。来源不明的钥匙宁可按最弱的权限放行 —— 读得到东西不会造成破坏，
     * 写操作一旦放行就是不可撤销的权限绕过（P0-3 的原始形态）。</p>
     */
    public static int legacyScopeLevel() {
        return SCOPE_READ;
    }

    /** 令牌这一"把钥匙"能否执行写操作；会话用户（{@code scopes == null}）不受限。 */
    public static boolean tokenAllowsWrite(AuthUser user) {
        if (user == null || !user.isApiToken()) {
            return true;
        }
        String scopes = user.scopes();
        int level = (scopes == null || scopes.isBlank()) ? legacyScopeLevel() : scopeLevel(scopes);
        return level >= SCOPE_WRITE;
    }
}
