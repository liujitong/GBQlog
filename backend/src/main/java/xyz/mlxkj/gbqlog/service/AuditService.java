package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import xyz.mlxkj.gbqlog.domain.entity.AuditLog;
import xyz.mlxkj.gbqlog.mapper.AuditLogMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;



@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper json;
    private final GeoIpService geoIpService;

    public void log(String action, String entity, Object entityId, String detail) {
        AuditLog log = new AuditLog();
        AuthUser user = SecurityUtils.currentUser();
        if (user != null) {
            log.setUserId(user.id());
            log.setUsername(user.username());
        } else {
            // 定时任务/后台线程/API 令牌没有 JWT 上下文：操作人统一标为 System，
            // 来源写 local，避免审计表出现空白操作人和 “—”。
            log.setUsername("System");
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
        AuditLog log = new AuditLog();
        log.setUserId(userId);
        log.setUsername(username == null || username.isBlank() ? "System" : username);
        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId == null ? null : String.valueOf(entityId));
        log.setDetail(detail);
        setSource(log);
        log.setCreatedAt(Times.now());
        auditLogMapper.insert(log);
        trim();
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
        return export(format, 5000, null);
    }

    public byte[] export(String format, Integer limit, Integer days) {
        int max = limit == null || limit <= 0 ? 5000 : Math.min(limit, 5000);
        var query = Wrappers.<AuditLog>lambdaQuery()
                .orderByDesc(AuditLog::getCreatedAt).orderByDesc(AuditLog::getId);
        if (days != null && days > 0) {
            query.ge(AuditLog::getCreatedAt, Times.now().minusDays(Math.min(days, 3650)));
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
