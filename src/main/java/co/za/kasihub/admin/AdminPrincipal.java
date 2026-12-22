package co.za.kasihub.admin;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public record AdminPrincipal(
        UUID adminId,
        String email,
        String fullName,
        AdminLevel adminLevel,
        Instant sessionExpiresAt
) implements Principal {

    @Override
    public String getName() {
        return adminId.toString();
    }

    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        authorities.add(new SimpleGrantedAuthority("ROLE_" + adminLevel.name()));
        for (AdminPermission permission : adminLevel.getPermissions()) {
            authorities.add(new SimpleGrantedAuthority("PERM_" + permission.name()));
        }
        return List.copyOf(authorities);
    }
}
