package com.serviceflow.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.serviceflow.audit.AuditService;
import com.serviceflow.auth.entity.UserEntity;
import com.serviceflow.auth.mapper.UserMapper;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AuthService {

    private static final Set<String> RESTRICTED_ROLES = Set.of("DISPATCHER", "ENGINEER");

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;
    private final DataScopeResolver dataScopeResolver;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder,
                       JwtService jwtService, AuditService auditService,
                       DataScopeResolver dataScopeResolver) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditService = auditService;
        this.dataScopeResolver = dataScopeResolver;
    }

    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest request) {
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getUsername, request.username()));

        if (!canAuthenticate(user, request.password())) {
            auditService.record("anonymous", "LOGIN", "AUTH", request.username(), "FAILED",
                    Map.of("username", request.username()));
            throw new ServiceFlowException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }

        List<String> roles = userMapper.findRoleCodes(user.getId());
        List<String> permissions = userMapper.findPermissionCodes(user.getId());
        List<String> regions = userMapper.findRegionCodes(user.getId());
        boolean allRegions = roles.stream().anyMatch(role -> !RESTRICTED_ROLES.contains(role));

        AuthenticatedUser authenticated = new AuthenticatedUser(
                user.getId(), user.getUsername(), user.getDisplayName(),
                roles, permissions, regions, allRegions);
        String token = jwtService.issue(authenticated);

        auditService.record(user.getUsername(), "LOGIN", "AUTH", String.valueOf(user.getId()),
                "SUCCESS", Map.of("username", user.getUsername()));
        return new AuthDtos.LoginResponse(token, "Bearer", jwtService.expiresIn(), profile(authenticated));
    }

    public AuthDtos.UserProfileResponse me() {
        return profile(dataScopeResolver.current());
    }

    private boolean canAuthenticate(UserEntity user, String rawPassword) {
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return false;
        }
        String hash = user.getPasswordHash();
        if (hash == null || hash.startsWith("!") || hash.length() < 20) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, hash);
    }

    private static AuthDtos.UserProfileResponse profile(AuthenticatedUser user) {
        return new AuthDtos.UserProfileResponse(
                user.userId(), user.username(), user.displayName(),
                user.roles(), user.permissions(), user.regions(), user.allRegions());
    }
}
