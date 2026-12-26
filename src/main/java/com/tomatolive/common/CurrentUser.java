package com.tomatolive.common;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentUser {

    private CurrentUser() {
    }

    public static AuthPrincipal require() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal;
    }

    public static AuthPrincipal requireRole(Role... roles) {
        AuthPrincipal principal = require();
        for (Role role : roles) {
            if (principal.role() == role) {
                return principal;
            }
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "This action is not allowed for role " + principal.role());
    }
}
