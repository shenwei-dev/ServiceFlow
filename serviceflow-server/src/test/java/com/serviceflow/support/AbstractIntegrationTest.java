package com.serviceflow.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;




public abstract class AbstractIntegrationTest {

    private static final String DB_NAME = "sf_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String JWT_SECRET = UUID.randomUUID() + UUID.randomUUID().toString();
    protected static final String DEV_USER_PASSWORD = "it-" + UUID.randomUUID();

    @DynamicPropertySource
    static void integrationProperties(DynamicPropertyRegistry registry) {
        
        
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:" + DB_NAME + ";MODE=LEGACY;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        registry.add("serviceflow.jwt.secret", () -> JWT_SECRET);
        registry.add("serviceflow.dev-user-password", () -> DEV_USER_PASSWORD);
        registry.add("serviceflow.jwt.expiration-seconds", () -> "3600");
    }

    protected static String devPassword() {
        return DEV_USER_PASSWORD;
    }
}
