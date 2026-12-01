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



@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    public void log(String action, String entity, Object entityId, String detail) {
        AuditLog log = new AuditLog();
        AuthUser user = SecurityUtils.currentUser();
        if (user != null) {
            log.setUserId(user.id());
            log.setUsername(user.username());
        }
        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId == null ? null : String.valueOf(entityId));
        log.setDetail(detail != null && detail.length() > 900 ? detail.substring(0, 900) : detail);
        log.setIp(clientIp());
        log.setCreatedAt(Times.now());
        auditLogMapper.insert(log);
    }

    public void logAs(Long userId, String username, String action, String entity, Object entityId, String detail) {
        AuditLog log = new AuditLog();
        log.setUserId(userId);
        log.setUsername(username);
        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId == null ? null : String.valueOf(entityId));
        log.setDetail(detail);
        log.setIp(clientIp());
        log.setCreatedAt(Times.now());
        auditLogMapper.insert(log);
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
