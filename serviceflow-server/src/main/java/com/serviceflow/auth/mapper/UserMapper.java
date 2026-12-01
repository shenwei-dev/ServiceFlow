package com.serviceflow.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.serviceflow.auth.entity.UserEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UserMapper extends BaseMapper<UserEntity> {

    @Select("SELECT r.code FROM sf_role r JOIN sf_user_role ur ON ur.role_id = r.id " +
            "WHERE ur.user_id = #{userId} ORDER BY r.code")
    List<String> findRoleCodes(@Param("userId") Long userId);

    @Select("SELECT DISTINCT p.code FROM sf_permission p " +
            "JOIN sf_role_permission rp ON rp.permission_id = p.id " +
            "JOIN sf_user_role ur ON ur.role_id = rp.role_id " +
            "WHERE ur.user_id = #{userId} ORDER BY p.code")
    List<String> findPermissionCodes(@Param("userId") Long userId);

    @Select("SELECT region_code FROM sf_user_region WHERE user_id = #{userId} ORDER BY region_code")
    List<String> findRegionCodes(@Param("userId") Long userId);

    @Select("SELECT id FROM sf_user WHERE password_hash = '!UNINITIALIZED' ORDER BY id")
    List<Long> findUninitializedUserIds();
}
