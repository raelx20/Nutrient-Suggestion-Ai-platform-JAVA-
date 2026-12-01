package com.vitaledge.security;

import com.vitaledge.domain.user.Role;
import com.vitaledge.domain.user.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * Spring Security principal wrapping the authenticated {@link User}.
 */
@SuppressWarnings("null")
public record UserPrincipal(
        UUID userId,
        String email,
        String fullName,
        boolean active,
        boolean verified,
        Integer version,
        Collection<? extends GrantedAuthority> authorities
) {

    public static UserPrincipal from(User user) {
        List<GrantedAuthority> authorities = new java.util.ArrayList<>(user.getRoles().stream()
                .map(Role::getName)
                .filter(java.util.Objects::nonNull)
                .map(name -> new SimpleGrantedAuthority("ROLE_" + name))
                .map(a -> (GrantedAuthority) a)
                .toList());
        // D-35: the seeded role->permission mapping (V2) is now live - permission names
        // become authorities alongside the coarse ROLE_* ones, so method-level checks
        // like @PreAuthorize("hasAuthority('product.manage')") can be enforced.
        // Callers must load roles.permissions (see UserRepository.findWithRolesAndPermissionsById).
        user.getRoles().stream()
                .flatMap(role -> role.getPermissions().stream())
                .filter(com.vitaledge.domain.user.Permission::isActive)
                .map(com.vitaledge.domain.user.Permission::getName)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .map(SimpleGrantedAuthority::new)
                .map(a -> (GrantedAuthority) a)
                .forEach(authorities::add);
        return new UserPrincipal(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.isActive(),
                user.isVerified(),
                user.getVersion(),
                authorities);
    }

    public boolean hasRole(String roleName) {
        return authorities.stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + roleName));
    }

    public List<String> roleNames() {
        return authorities.stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.replaceFirst("^ROLE_", ""))
                .toList();
    }
}