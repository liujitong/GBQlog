package xyz.mlxkj.gbqlog.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 认证相关 DTO 集合。使用嵌套 record，保持接口契约集中、可读。
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank(message = "用户名不能为空") String username,
            @NotBlank(message = "密码不能为空") String password,
            boolean encrypted
    ) {
    }

    public record RegisterRequest(
            @NotBlank(message = "用户名不能为空") @Size(min = 3, max = 32) String username,
            @NotBlank(message = "密码不能为空") @Size(min = 6, max = 64) String password,
            @NotBlank(message = "昵称不能为空") @Size(max = 32) String nickname,
            @Email(message = "邮箱格式不正确") String email,
            String code,
            boolean encrypted
    ) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record TokenResponse(String accessToken, String refreshToken, UserView user) {
    }

    public record UserView(
            Long id,
            String username,
            String nickname,
            String email,
            String role,
            String status,
            Boolean emailVerified,
            LocalDateTime createdAt
    ) {
    }

    public record ProfileRequest(
            @NotBlank(message = "昵称不能为空") @Size(max = 32) String nickname,
            @Email(message = "邮箱格式不正确") String email
    ) {
    }

    public record PasswordRequest(
            @NotBlank String oldPassword,
            @NotBlank @Size(min = 6, max = 64) String newPassword,
            boolean encrypted
    ) {
    }

    public record CodeRequest(@NotBlank @Email String email, String purpose) {
    }

    public record AddressRequest(
            String name,
            String address,
            String telephone,
            String zipCode,
            String country,
            String province,
            String city
    ) {
    }

    public record SettingRequest(String locale, String theme, String timezone, Long defaultLogbookId, Boolean publicQso) {
    }
}
