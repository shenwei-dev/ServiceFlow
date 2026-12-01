package com.serviceflow.auth;

import com.serviceflow.auth.entity.UserEntity;
import com.serviceflow.auth.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;




@Component
public class DevUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevUserInitializer.class);
    private static final String UNINITIALIZED_HASH = "!UNINITIALIZED";

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final String password;

    public DevUserInitializer(UserMapper userMapper, PasswordEncoder passwordEncoder,
                              @Value("${serviceflow.dev-user-password:}") String password) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password == null || password.isBlank()) {
            log.warn("SF_DEV_USER_PASSWORD 未设置，虚构演示用户保持未初始化状态，登录不可用");
            return;
        }
        List<Long> ids = userMapper.findUninitializedUserIds();
        if (ids.isEmpty()) {
            return;
        }
        String hash = passwordEncoder.encode(password);
        for (Long id : ids) {
            UserEntity entity = new UserEntity();
            entity.setId(id);
            entity.setPasswordHash(hash);
            entity.setStatus("ACTIVE");
            entity.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            userMapper.updateById(entity);
        }
        log.info("已用环境变量口令初始化 {} 个虚构演示用户（口令未写入仓库与日志）", ids.size());
    }
}
