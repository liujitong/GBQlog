package xyz.mlxkj.gbqlog.service;

import xyz.mlxkj.gbqlog.util.Times;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.config.AppProperties;
import xyz.mlxkj.gbqlog.domain.entity.AppUser;
import xyz.mlxkj.gbqlog.domain.entity.UserSetting;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.mapper.AppUserMapper;
import xyz.mlxkj.gbqlog.mapper.UserSettingMapper;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.JwtService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayDeque;
import java.util.Deque;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int LOGIN_MAX_FAILURES = 5;
    private static final long LOGIN_WINDOW_MS = 15 * 60 * 1000L;
    private final Map<String, Deque<Long>> loginFailures = new ConcurrentHashMap<>();

    private final AppUserMapper userMapper;
    private final UserSettingMapper settingMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RsaService rsaService;
    private final EmailService emailService;
    private final AuditService auditService;
    private final AppProperties props;

    @Transactional
    public AuthDtos.TokenResponse register(AuthDtos.RegisterRequest req) {
        if (!props.getAuth().isAllowRegistration()) {
            throw new BizException(403, "系统已关闭注册，请联系管理员");
        }
        String username = req.username().trim();
        if (!username.matches("[A-Za-z0-9_.-]{3,32}")) {
            throw new BizException(400, "用户名仅支持 3-32 位字母、数字、下划线、点和短横线");
        }
        if (userMapper.selectCount(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getUsername, username)) > 0) {
            throw new BizException(400, "用户名已被占用");
        }
        String email = normalizeEmail(req.email());
        if (email != null && userMapper.selectCount(Wrappers.<AppUser>lambdaQuery().eq(AppUser::getEmail, email)) > 0) {
            throw new BizException(400, "邮箱已被注册");
        }
        if (props.getAuth().isEmailVerification()) {
            if (email == null) {
                throw new BizException(400, "当前要求邮箱验证，请填写邮箱");
            }
            emailService.verify(email, "REGISTER", req.code());
        }
        String rawPassword = rsaService.maybeDecrypt(req.password(), req.encrypted());

        AppUser user = new AppUser();
        user.setUsername(username);
        user.setNickname(req.nickname().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole("VISITOR");
        user.setStatus("ACTIVE");
        user.setEmailVerified(email != null && !props.getAuth().isEmailVerification());
        user.setCreatedAt(Times.now());
        user.setUpdatedAt(Times.now());
        userMapper.insert(user);

        UserSetting setting = new UserSetting();
        setting.setUserId(user.getId());
        setting.setLocale("zh-CN");
        setting.setTheme("light");
        setting.setTimezone("Asia/Shanghai");
        setting.setPublicQso(true);
        setting.setUpdatedAt(Times.now());
        settingMapper.insert(setting);

        auditService.logAs(user.getId(), user.getUsername(), "REGISTER", "user", user.getId(), "新用户注册");
        return issue(user);
    }

    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest req) {
        String throttleKey = req.username().trim().toLowerCase(Locale.ROOT);
        if (loginBlocked(throttleKey)) {
            throw new BizException(429, "登录失败次数过多，请 15 分钟后再试");
        }
        AppUser user = userMapper.selectOne(Wrappers.<AppUser>lambdaQuery()
                .eq(AppUser::getUsername, req.username().trim()));
        if (user == null) {
            recordLoginFailure(throttleKey);
            throw new BizException(401, "用户名或密码错误");
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }
        String rawPassword = rsaService.maybeDecrypt(req.password(), req.encrypted());
        if (!verifyPassword(user, rawPassword)) {
            recordLoginFailure(throttleKey);
            throw new BizException(401, "用户名或密码错误");
        }
        loginFailures.remove(throttleKey);
        user.setLastLoginAt(Times.now());
        userMapper.updateById(user);
        auditService.logAs(user.getId(), user.getUsername(), "LOGIN", "user", user.getId(), "登录成功");
        return issue(user);
    }

    private boolean loginBlocked(String key) {
        Deque<Long> hits = loginFailures.get(key);
        if (hits == null) return false;
        long cutoff = System.currentTimeMillis() - LOGIN_WINDOW_MS;
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() < cutoff) hits.pollFirst();
            return hits.size() >= LOGIN_MAX_FAILURES;
        }
    }

    private void recordLoginFailure(String key) {
        Deque<Long> hits = loginFailures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (hits) {
            long cutoff = System.currentTimeMillis() - LOGIN_WINDOW_MS;
            while (!hits.isEmpty() && hits.peekFirst() < cutoff) hits.pollFirst();
            hits.addLast(System.currentTimeMillis());
        }
    }

    public AuthDtos.TokenResponse refresh(String refreshToken) {
        AuthUser principal = jwtService.parseRefreshUser(refreshToken);
        if (principal == null) {
            throw new BizException(401, "刷新令牌无效或已过期");
        }
        AppUser user = userMapper.selectById(principal.id());
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            throw new BizException(401, "账号状态异常");
        }
        return issue(user);
    }

    private boolean verifyPassword(AppUser user, String rawPassword) {
        String stored = user.getPasswordHash();
        if (stored == null) {
            return false;
        }
        if (stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$")) {
            return passwordEncoder.matches(rawPassword, stored);
        }
        // 兼容老版本 SHA-256 密码：校验通过后自动升级为 BCrypt
        if (stored.matches("[a-fA-F0-9]{64}") && stored.equalsIgnoreCase(sha256(rawPassword))) {
            user.setPasswordHash(passwordEncoder.encode(rawPassword));
            userMapper.updateById(user);
            return true;
        }
        return false;
    }

    public void changePassword(Long userId, String oldPassword, String newPassword) {
        AppUser user = userMapper.selectById(userId);
        if (user == null) {
            throw BizException.notFound("用户");
        }
        if (!verifyPassword(user, oldPassword)) {
            throw new BizException(400, "原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setUpdatedAt(Times.now());
        userMapper.updateById(user);
        auditService.log("CHANGE_PASSWORD", "user", userId, "修改密码");
    }

    private AuthDtos.TokenResponse issue(AppUser user) {
        AuthUser principal = new AuthUser(user.getId(), user.getUsername(), user.getRole());
        return new AuthDtos.TokenResponse(
                jwtService.createAccessToken(principal),
                jwtService.createRefreshToken(principal),
                toView(user));
    }

    public static AuthDtos.UserView toView(AppUser user) {
        return new AuthDtos.UserView(user.getId(), user.getUsername(), user.getNickname(), user.getEmail(),
                user.getRole(), user.getStatus(), user.getEmailVerified(), user.getCreatedAt(),
                user.getLastLoginAt());
    }

    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
