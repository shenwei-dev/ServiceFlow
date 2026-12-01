package com.serviceflow.shared.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveDataMaskerTest {

    @Test
    void phoneIsMaskedByDefault() {
        assertThat(SensitiveDataMasker.maskPhone("13800000001")).isEqualTo("138****0001");
        assertThat(SensitiveDataMasker.maskPhone("123")).isEqualTo("****");
        assertThat(SensitiveDataMasker.maskPhone(null)).isNull();
    }

    @Test
    void addressIsMasked() {
        String masked = SensitiveDataMasker.maskAddress("演示地址-华东-01");
        assertThat(masked).endsWith("****").doesNotContain("华东-01");
        assertThat(SensitiveDataMasker.maskAddress("短地址")).isEqualTo("****");
    }
}
