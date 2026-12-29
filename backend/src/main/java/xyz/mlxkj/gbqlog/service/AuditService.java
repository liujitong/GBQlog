package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import xyz.mlxkj.gbqlog.domain.entity.AuditLog;
import xyz.mlxkj.gbqlog.mapper.AuditLogMapper;
import xyz.mlxkj.gbqlog.security.AuditRequestContext;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;


@Service
@RequiredArgsConstructor
public class AuditService {

    public static final String ACTOR_USER = "USER";
    public static final String ACTOR_EXTERNAL = "EXTERNAL";
    public static final String ACTOR_SYSTEM = "SYSTEM";
    public static final String ACTOR_PUBLIC = "PUBLIC";

    /** 第三方操作人统一标识；真实账号保存在 actor_account。 */
    public static final String EXTERNAL_OPERATOR = "OUT";
    public static final String PUBLIC_OPERATOR = "PUBLIC";
    public static final String SYSTEM_OPERATOR = "System";

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper json;
    private final GeoIpService geoIpService;

    public void log(String action, String entity, Object entityId, String detail) {
        AuditLog log = new AuditLog();
        HttpServletRequest request = AuditRequestContext.currentRequest();
        AuthUser user = SecurityUtils.currentUser();
        String client = AuditRequestContext.resolveClient(request);
        String version = AuditRequestContext.resolveClientVersion(request);
        String externalAccount = AuditRequestContext.externalAccount(request);
        boolean wavelog = AuditRequestContext.isWavelogPath(request);

        if (user != null && user.isApiToken()) {
            // API 令牌：第三方程序调用，统一显示 OUT，真实账号保留在 actorAccount
            applyExternal(log, user.id(), user.username(),
                    wavelog ? AuditRequestContext.CLIENT_WAVELOG : AuditRequestContext.CLIENT_API, version);
        } else if (wavelog) {
            // Wavelog 兼容接口：密钥在请求体/请求头里，SecurityContext 可能为空
            String account = externalAccount != null ? externalAccount : (user == null ? null : user.username());
            applyExternal(log, user == null ? null : user.id(), account,
                    AuditRequestContext.CLIENT_WAVELOG, version);
        } else if (user != null) {
            String resolvedClient = client != null ? client
                    : (request == null ? AuditRequestContext.CLIENT_SYSTEM : AuditRequestContext.CLIENT_UNKNOWN);
            applyUser(log, user.id(), user.username(), resolvedClient, version);
        } else if (request != null && AuditRequestContext.isPublicPath(request)) {
            applyPublic(log, client != null ? client : AuditRequestContext.CLIENT_UNKNOWN, version);
        } else {
            applySystem(log);
        }

        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId == null ? null : String.valueOf(entityId));
        log.setDetail(detail != null && detail.length() > 900 ? detail.substring(0, 900) : detail);
        setSource(log);
        log.setCreatedAt(Times.now());
        auditLogMapper.insert(log);
        trim();
    }

    public void logAs(Long userId, String username, String action, String entity, Object entityId, String detail) {
        logAs(userId, username, action, entity, entityId, detail, null, null);
    }

    public void logAs(Long userId, String username, String action, String entity, Object entityId, String detail,
                      String clientType, String clientVersion) {
        AuditLog log = new AuditLog();
        HttpServletRequest request = AuditRequestContext.currentRequest();
        String account = username == null || username.isBlank() ? SYSTEM_OPERATOR : username;
        String resolvedClient = clientType != null && !clientType.isBlank()
                ? clientType
                : AuditRequestContext.resolveClient(request);
        String resolvedVersion = clientVersion != null && !clientVersion.isBlank()
                ? clientVersion
                : AuditRequestContext.resolveClientVersion(request);

        if (userId == null && SYSTEM_OPERATOR.equals(account)) {
            applySystem(log);
        } else {
            String finalClient = resolvedClient != null ? resolvedClient
                    : (request == null ? AuditRequestContext.CLIENT_SYSTEM : AuditRequestContext.CLIENT_UNKNOWN);
            applyUser(log, userId, account, finalClient, resolvedVersion);
        }

        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId == null ? null : String.valueOf(entityId));
        log.setDetail(detail);
        setSource(log);
        log.setCreatedAt(Times.now());
        auditLogMapper.insert(log);
        trim();
    }

    private void applyUser(AuditLog log, Long userId, String username, String clientType, String clientVersion) {
        log.setUserId(userId);
        log.setUsername(username);
        log.setActorType(ACTOR_USER);
        log.setActorAccount(username);
        log.setClientType(clientType);
        log.setClientVersion(clientVersion);
    }

    private void applyExternal(AuditLog log, Long userId, String account, String clientType, String clientVersion) {
        log.setUserId(userId);
        log.setUsername(EXTERNAL_OPERATOR);
        log.setActorType(ACTOR_EXTERNAL);
        log.setActorAccount(account);
        log.setClientType(clientType);
        log.setClientVersion(clientVersion);
    }

    private void applyPublic(AuditLog log, String clientType, String clientVersion) {
        log.setUsername(PUBLIC_OPERATOR);
        log.setActorType(ACTOR_PUBLIC);
        log.setActorAccount(null);
        log.setClientType(clientType);
        log.setClientVersion(clientVersion);
    }

    private void applySystem(AuditLog log) {
        log.setUsername(SYSTEM_OPERATOR);
        log.setActorType(ACTOR_SYSTEM);
        log.setActorAccount(null);
        log.setClientType(AuditRequestContext.CLIENT_SYSTEM);
        log.setClientVersion(null);
    }

    public String currentClientType() {
        return AuditRequestContext.resolveClient(AuditRequestContext.currentRequest());
    }

    public String currentClientVersion() {
        return AuditRequestContext.resolveClientVersion(AuditRequestContext.currentRequest());
    }

    /**
     * 审计只保留最近 5 天且最多 1000 条；任一条件超限都清理。
     * 用 id 作为第二排序，避免同一秒写入导致保留边界不稳定。
     */
    private void trim() {
        LocalDateTime cutoff = Times.now().minusDays(5);
        auditLogMapper.delete(Wrappers.<AuditLog>lambdaQuery()
                .lt(AuditLog::getCreatedAt, cutoff));
        List<AuditLog> keep = auditLogMapper.selectList(Wrappers.<AuditLog>lambdaQuery()
                .orderByDesc(AuditLog::getId)
                .last("LIMIT 1 OFFSET 999"));
        if (!keep.isEmpty()) {
            auditLogMapper.delete(Wrappers.<AuditLog>lambdaQuery()
                    .lt(AuditLog::getId, keep.get(0).getId()));
        }
    }

    private void setSource(AuditLog log) {
        String ip = clientIp();
        if (ip == null || ip.isBlank()) {
            log.setIp("local");
            log.setIpLocation("本机");
        } else {
            log.setIp(ip);
            log.setIpLocation(geoIpService.lookup(ip));
        }
    }

    public byte[] export(String format) {
        return export(format, 5000, null, null, null);
    }

    public byte[] export(String format, Integer limit, Integer days) {
        return export(format, limit, days, null, null);
    }

    public byte[] export(String format, Integer limit, Integer days, String clientType, String actorType) {
        int max = limit == null || limit <= 0 ? 5000 : Math.min(limit, 5000);
        var query = Wrappers.<AuditLog>lambdaQuery()
                .orderByDesc(AuditLog::getCreatedAt).orderByDesc(AuditLog::getId);
        if (days != null && days > 0) {
            query.ge(AuditLog::getCreatedAt, Times.now().minusDays(Math.min(days, 3650)));
        }
        if (clientType != null && !clientType.isBlank()) {
            query.eq(AuditLog::getClientType, clientType.trim().toUpperCase(Locale.ROOT));
        }
        if (actorType != null && !actorType.isBlank()) {
            query.eq(AuditLog::getActorType, actorType.trim().toUpperCase(Locale.ROOT));
        }
        query.last("LIMIT " + max);
        List<AuditLog> logs = auditLogMapper.selectList(query);
        if ("txt".equalsIgnoreCase(format)) {
            StringBuilder sb = new StringBuilder();
            for (AuditLog l : logs) {
                sb.append(l.getCreatedAt()).append('\t')
                        .append(l.getUsername() == null ? "-" : l.getUsername()).append('\t')
                        .append(l.getAction()).append('\t')
                        .append(l.getEntity() == null ? "-" : l.getEntity())
                        .append(l.getEntityId() == null ? "" : "#" + l.getEntityId()).append('\t')
                        .append(l.getDetail() == null ? "" : l.getDetail()).append('\t')
                        .append(l.getIp() == null ? "-" : l.getIp())
                        .append(l.getIpLocation() == null ? "" : "（" + l.getIpLocation() + "）")
                        .append('\t')
                        .append(l.getClientType() == null ? AuditRequestContext.CLIENT_UNKNOWN : l.getClientType())
                        .append(l.getClientVersion() == null || l.getClientVersion().isBlank()
                                ? "" : " " + l.getClientVersion())
                        .append('\t')
                        .append(l.getActorType() == null ? "" : l.getActorType())
                        .append('\t')
                        .append(l.getActorAccount() == null ? "" : l.getActorAccount())
                        .append('\n');
            }
            return sb.toString().getBytes(StandardCharsets.UTF_8);
        }
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(logs);
        } catch (Exception e) {
            throw new xyz.mlxkj.gbqlog.common.BizException(500, "审计导出失败");
        }
    }

    private String clientIp() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return null;
        }
        HttpServletRequest request = attrs.getRequest();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}