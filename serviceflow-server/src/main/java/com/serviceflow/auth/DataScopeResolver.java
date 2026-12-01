package com.serviceflow.auth;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.List;





@Service
public class DataScopeResolver {

    public AuthenticatedUser current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new ServiceFlowException(ErrorCode.UNAUTHORIZED, "需要有效的认证凭据");
        }
        return user;
    }

    
    public List<String> regionFilterOrNull() {
        AuthenticatedUser user = current();
        return user.allRegions() ? null : user.regions();
    }

    public void assertRegion(String regionCode) {
        if (!current().canAccessRegion(regionCode)) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "资源不存在或不在数据范围内");
        }
    }

    public void assertEngineerCanRead(Long userId, Long engineerUserId) {
        AuthenticatedUser user = current();
        if (user.isEngineer() && (userId == null || !userId.equals(engineerUserId))) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "资源不存在或不在数据范围内");
        }
    }
}
