package com.serviceflow.auth;

import java.util.List;




public record AuthenticatedUser(
        Long userId,
        String username,
        String displayName,
        List<String> roles,
        List<String> permissions,
        List<String> regions,
        boolean allRegions) {

    public AuthenticatedUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        regions = regions == null ? List.of() : List.copyOf(regions);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean canAccessRegion(String regionCode) {
        return allRegions || (regionCode != null && regions.contains(regionCode));
    }

    public boolean isEngineer() {
        return hasRole("ENGINEER");
    }

    public boolean isDispatcher() {
        return hasRole("DISPATCHER");
    }
}
