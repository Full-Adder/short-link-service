package com.shortlink.link.shortcode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ShortCodePropertiesIT {

    @Autowired
    private ShortCodeProperties properties;

    @Test
    void loadsReservedCodesAndRandomLengthFromConfiguration() {
        assertThat(properties.getRandomCodeLength()).isEqualTo(7);
        assertThat(properties.getReservedCodes()).hasSize(17)
                .contains("actuator", "api-docs", "dashboard", "service-worker");
    }
}
