package xyz.mlxkj.gbqlog.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static AuthUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthUser user)) {
            return null;
        }
        return user;
    }

    public static AuthUser requireUser() {
        AuthUser user = currentUser();
        if (user == null) {
            throw new org.springframework.security.authentication.BadCredentialsException("未登录");
        }
        return user;
    }

    public static Long userId() {
        return requireUser().id();
    }
}
