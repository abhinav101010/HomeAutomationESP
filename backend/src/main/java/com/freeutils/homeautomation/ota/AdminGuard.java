package com.freeutils.homeautomation.ota;

import org.springframework.security.access.AccessDeniedException;
import com.freeutils.homeautomation.security.UserPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Smallest compatible admin authorization: a configured allow-list of user IDs.
 * Reuses normal JWT user authentication and does not alter registration/login roles.
 */
@Component
public class AdminGuard {

    private final Set<Long> adminUserIds;

    public AdminGuard(@org.springframework.beans.factory.annotation.Value("${app.ota.admin-user-ids:}") String adminUserIds) {
        this.adminUserIds = Arrays.stream(adminUserIds.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::parseLong)
                .collect(Collectors.toSet());
    }

    public void requireAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal)) {
            throw new AccessDeniedException("Administrator access required");
        }
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        if (!adminUserIds.contains(principal.getId())) {
            throw new AccessDeniedException("Administrator access required");
        }
    }
}
