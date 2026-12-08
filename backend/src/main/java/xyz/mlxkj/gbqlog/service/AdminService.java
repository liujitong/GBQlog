package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.common.PageResult;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.AuditLog;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.AuditLogMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;


import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final AppUserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final PasswordEncoder passwordEncoder;
    private final xyz.mlxkj.gbqlog.mapper.UserAddressMapper userAddressMapper;
    private final xyz.mlxkj.gbqlog.mapper.StationMapper stationMapper;
    private final AuditService auditService;

    public PageResult<AppUser> users(String keyword, int page, int size) {
        var wrapper = Wrappers.<AppUser>lambdaQuery().orderByDesc(AppUser::getId);
        if (keyword != null && !keyword.isBlank()) {
            wrapper.and(w -> w.like(AppUser::getUsername, keyword).or().like(AppUser::getNickname, keyword)
                    .or().like(AppUser::getEmail, keyword));
        }
        Page<AppUser> result = userMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(size, 100)), wrapper);
        result.getRecords().forEach(u -> u.setPasswordHash(null));
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 管理端查看某用户的 QSL 通信地址。
     *
     * <p>老版本有独立的「用户地址管理」页（管理员可改所有人的地址）；新版本把地址
     * 归为本人维护，管理员只保留**只读**查看，用于寄卡时核对收件信息。
     * 写操作仍然只能由本人通过 `/api/me/address` 完成。
     */
    public Map<String, Object> userAddress(Long id) {
        AppUser user = userMapper.selectById(id);
        if (user == null) {
            throw BizException.notFound("用户");
        }
        var addr = userAddressMapper.selectById(id);
        List<Map<String, Object>> stations = new ArrayList<>();
        for (var st : stationMapper.selectList(Wrappers.<xyz.mlxkj.gbqlog.domain.entity.Station>lambdaQuery()
                .eq(xyz.mlxkj.gbqlog.domain.entity.Station::getOwnerUserId, id)
                .orderByAsc(xyz.mlxkj.gbqlog.domain.entity.Station::getId))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", st.getId());
            m.put("callsign", st.getCallsign());
            m.put("name", st.getName());
            m.put("grid", st.getGrid());
            m.put("qth", st.getQth());
            m.put("address", st.getAddress());
            stations.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", id);
        out.put("username", user.getUsername());
        out.put("nickname", user.getNickname());
        out.put("email", user.getEmail());
        out.put("address", addr);
        out.put("stations", stations);
        return out;
    }

    @Transactional
    public void updateUser(Long id, String role, String status, Long operatorId) {
        AppUser user = userMapper.selectById(id);
        if (user == null) {
            throw BizException.notFound("用户");
        }
        if (id.equals(operatorId) && ((status != null && !"ACTIVE".equals(status))
                || (role != null && !"SYSTEM_ADMIN".equals(role)))) {
            throw new BizException(400, "不能禁用或降级当前登录的管理员账号");
        }
        if (role != null && !role.isBlank()) {
            String r = role.toUpperCase(Locale.ROOT);
            if (!List.of("SYSTEM_ADMIN", "OPERATOR", "VISITOR").contains(r)) {
                throw new BizException(400, "角色仅支持 SYSTEM_ADMIN/OPERATOR/VISITOR");
            }
            user.setRole(r);
        }
        if (status != null && !status.isBlank()) {
            String s = status.toUpperCase(Locale.ROOT);
            if (!List.of("ACTIVE", "DISABLED").contains(s)) {
                throw new BizException(400, "状态仅支持 ACTIVE/DISABLED");
            }
            user.setStatus(s);
        }
        user.setUpdatedAt(Times.now());
        userMapper.updateById(user);
        auditService.log("USER_UPDATE", "user", id, "role=" + user.getRole() + " status=" + user.getStatus());
    }

    @Transactional
    public void resetPassword(Long id, String newPassword) {
        if (newPassword == null || newPassword.length() < 8) {
            throw new BizException(400, "新密码至少 8 位");
        }
        AppUser user = userMapper.selectById(id);
        if (user == null) {
            throw BizException.notFound("用户");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userMapper.updateById(user);
        auditService.log("USER_RESET_PASSWORD", "user", id, user.getUsername());
    }

    @Transactional
    public void deleteUser(Long id, AuthUser operator) {
        if (id.equals(operator.id())) {
            throw new BizException(400, "不能删除当前登录账号");
        }
        userMapper.deleteById(id);
        auditService.log("USER_DELETE", "user", id, "删除用户");
    }

    public PageResult<AuditLog> auditLogs(String action, int page, int size) {
        var w = Wrappers.<AuditLog>lambdaQuery()
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getId);
        Page<AuditLog> result = auditLogMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(size, 200)), w);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }
}
