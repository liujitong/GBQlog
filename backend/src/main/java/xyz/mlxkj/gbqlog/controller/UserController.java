package xyz.mlxkj.gbqlog.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import xyz.mlxkj.gbqlog.common.ApiResponse;
import xyz.mlxkj.gbqlog.domain.entity.ApiToken;
import xyz.mlxkj.gbqlog.domain.entity.UserAddress;
import xyz.mlxkj.gbqlog.domain.entity.UserSetting;
import xyz.mlxkj.gbqlog.dto.AuthDtos;
import xyz.mlxkj.gbqlog.security.AuthUser;
import xyz.mlxkj.gbqlog.security.SecurityUtils;
import xyz.mlxkj.gbqlog.service.AuthService;
import xyz.mlxkj.gbqlog.service.RsaService;
import xyz.mlxkj.gbqlog.service.UserService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final AuthService authService;
    private final RsaService rsaService;

    @GetMapping
    public ApiResponse<Map<String, Object>> profile() {
        return ApiResponse.ok(userService.profile(SecurityUtils.requireUser()));
    }

    @PutMapping
    public ApiResponse<Void> updateProfile(@Valid @RequestBody AuthDtos.ProfileRequest req) {
        userService.updateProfile(SecurityUtils.requireUser(), req);
        return ApiResponse.ok();
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody AuthDtos.PasswordRequest req) {
        AuthUser user = SecurityUtils.requireUser();
        String oldPassword = rsaService.maybeDecrypt(req.oldPassword(), req.encrypted());
        String newPassword = rsaService.maybeDecrypt(req.newPassword(), req.encrypted());
        authService.changePassword(user.id(), oldPassword, newPassword);
        return ApiResponse.ok();
    }

    @GetMapping("/address")
    public ApiResponse<UserAddress> address() {
        return ApiResponse.ok((UserAddress) userService.profile(SecurityUtils.requireUser()).get("address"));
    }

    @PutMapping("/address")
    public ApiResponse<UserAddress> updateAddress(@RequestBody AuthDtos.AddressRequest req) {
        return ApiResponse.ok(userService.updateAddress(SecurityUtils.requireUser(), req));
    }

    @GetMapping("/settings")
    public ApiResponse<UserSetting> settings() {
        return ApiResponse.ok((UserSetting) userService.profile(SecurityUtils.requireUser()).get("setting"));
    }

    @PutMapping("/settings")
    public ApiResponse<UserSetting> updateSettings(@RequestBody AuthDtos.SettingRequest req) {
        return ApiResponse.ok(userService.updateSettings(SecurityUtils.requireUser(), req));
    }

    @GetMapping("/tokens")
    public ApiResponse<List<ApiToken>> tokens() {
        List<ApiToken> list = userService.listTokens(SecurityUtils.requireUser());
        list.forEach(t -> t.setTokenHash(null));
        return ApiResponse.ok(list);
    }

    @PostMapping("/tokens")
    public ApiResponse<Map<String, Object>> createToken(@RequestBody Map<String, String> body) {
        return ApiResponse.ok(userService.createToken(SecurityUtils.requireUser(),
                body.get("name"), body.get("rights")));
    }

    @DeleteMapping("/tokens/{id}")
    public ApiResponse<Void> deleteToken(@PathVariable Long id) {
        userService.deleteToken(id, SecurityUtils.requireUser());
        return ApiResponse.ok();
    }
}
