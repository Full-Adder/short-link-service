package com.shortlink.link.shortcode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShortCodeGeneratorTest {

    @Test
    void generatesTenThousandUniqueSevenCharacterBase62Codes() {
        ShortCodeProperties properties = new ShortCodeProperties();
        properties.setRandomCodeLength(7);
        ShortCodeGenerator generator = new ShortCodeGenerator(properties);

        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            String code = generator.generate();
            assertThat(code).hasSize(7).matches("[0-9A-Za-z]{7}");
            codes.add(code);
        }
        assertThat(codes).hasSize(10_000);
    }

    @Test
    void respectsConfiguredLength() {
        ShortCodeProperties properties = new ShortCodeProperties();
        properties.setRandomCodeLength(12);
        ShortCodeGenerator generator = new ShortCodeGenerator(properties);

        assertThat(generator.length()).isEqualTo(12);
        assertThat(generator.generate()).hasSize(12);
    }

    @Test
    void rejectsInvalidConfiguredLength() {
        ShortCodeProperties properties = new ShortCodeProperties();
        properties.setRandomCodeLength(0);

        assertThatThrownBy(() -> new ShortCodeGenerator(properties))
                .isInstanceOf(IllegalStateException.class);
    }
}
