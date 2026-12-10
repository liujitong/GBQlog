package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.service.AuthService;
import xyz.mlxkj.gbqlog.service.EmailService;
import xyz.mlxkj.gbqlog.service.RsaService;
import xyz.mlxkj.gbqlog.config.AppProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailService emailService;
    private final RsaService rsaService;
    private final AppProperties props;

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
    public ApiResponse<Map<String, Object>> emailCode(@Valid @RequestBody AuthDtos.CodeRequest req) {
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
