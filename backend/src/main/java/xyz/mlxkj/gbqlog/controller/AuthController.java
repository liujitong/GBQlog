package xyz.mlxkj.gbqlog.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.common.BizException;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.service.AuthService;
import xyz.mlxkj.gbqlog.service.EmailService;
import xyz.mlxkj.gbqlog.service.RsaService;
import xyz.mlxkj.gbqlog.config.AppProperties;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailService emailService;
    private final RsaService rsaService;
    private final AppProperties props;

    private static final long CODE_WINDOW_MS = 15 * 60 * 1000L;
    private final Map<String, Deque<Long>> codeRateBuckets = new ConcurrentHashMap<>();

    private void checkCodeRateLimit(String ip, String email) {
        long now = System.currentTimeMillis();
        hitBucket("email:" + ip + ":" + email.toLowerCase(Locale.ROOT), now, 5);
        hitBucket("ip:" + ip, now, 20);
    }

    private void hitBucket(String key, long now, int limit) {
        Deque<Long> bucket = codeRateBuckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && now - bucket.peekFirst() > CODE_WINDOW_MS) {
                bucket.pollFirst();
            }
            if (bucket.size() >= limit) {
                throw new BizException(429, "验证码请求过于频繁，请稍后再试");
            }
            bucket.addLast(now);
        }
        if (codeRateBuckets.size() > 5000) {
            codeRateBuckets.entrySet().removeIf(e -> {
                Deque<Long> q = e.getValue();
                synchronized (q) {
                    return q.isEmpty() || now - q.peekLast() > CODE_WINDOW_MS;
                }
            });
        }
    }

    @PostMapping("/login")
    public ApiResponse<AuthDtos.TokenResponse> login(@Valid @RequestBody AuthDtos.LoginRequest req) {
        return ApiResponse.ok(authService.login(req));
    }

    @PostMapping("/register")
    public ApiResponse<AuthDtos.TokenResponse> register(@Valid @RequestBody AuthDtos.RegisterRequest req) {
        return ApiResponse.ok(authService.register(req));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthDtos.TokenResponse> refresh(@Valid @RequestBody AuthDtos.RefreshRequest req) {
        return ApiResponse.ok(authService.refresh(req.refreshToken()));
    }

    @PostMapping("/email-code")
    public ApiResponse<Map<String, Object>> emailCode(@Valid @RequestBody AuthDtos.CodeRequest req,
                                                      HttpServletRequest request) {
        String ip = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String email = req.email() == null ? "" : req.email().trim();
        checkCodeRateLimit(ip, email);
        String purpose = req.purpose() == null || req.purpose().isBlank() ? "REGISTER" : req.purpose();
        String devCode = emailService.sendCode(req.email(), purpose, props.getAuth().getCodeMinutes(), req.lang());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sent", true);
        if (devCode != null) {
            m.put("devCode", devCode);
        }
        return ApiResponse.ok(m);
    }

    @GetMapping("/public-key")
    public ApiResponse<Map<String, Object>> publicKey() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", props.getAuth().isRsaEnabled());
        m.put("algorithm", "RSA/ECB/PKCS1Padding");
        m.put("publicKey", rsaService.publicKeyPem());
        return ApiResponse.ok(m);
    }

    @GetMapping("/config")
    public ApiResponse<Map<String, Object>> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", props.getVersion());
        m.put("allowRegistration", props.getAuth().isAllowRegistration());
        m.put("emailVerification", props.getAuth().isEmailVerification());
        m.put("rsaEnabled", props.getAuth().isRsaEnabled());
        return ApiResponse.ok(m);
    }
}
