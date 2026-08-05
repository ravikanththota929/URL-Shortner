package com.urlshortener.service;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShortCodeGeneratorTest {

    private static final String BASE62_PATTERN = "^[0-9A-Za-z]+$";

    @Test
    void generatesCodeWithConfiguredLength() {
        ShortCodeGenerator generator = new ShortCodeGenerator(7, new SecureRandom());

        String code = generator.generate();

        assertThat(code).hasSize(7);
    }

    @Test
    void generatesCodeUsingOnlyBase62Characters() {
        ShortCodeGenerator generator = new ShortCodeGenerator(10, new SecureRandom());

        String code = generator.generate();

        assertThat(code).matches(BASE62_PATTERN);
    }

    @Test
    void generatesDistinctCodesAcrossManyCalls() {
        ShortCodeGenerator generator = new ShortCodeGenerator(7, new SecureRandom());
        Set<String> codes = new HashSet<>();

        for (int i = 0; i < 1000; i++) {
            codes.add(generator.generate());
        }

        // 62^7 possible codes makes a collision across 1000 samples negligible;
        // this asserts the generator isn't trivially producing repeats.
        assertThat(codes).hasSize(1000);
    }

    @Test
    void rejectsConfiguredLengthBelowMinimum() {
        assertThatThrownBy(() -> new ShortCodeGenerator(1, new SecureRandom()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullRandomSource() {
        assertThatThrownBy(() -> new ShortCodeGenerator(7, null))
                .isInstanceOf(NullPointerException.class);
    }
}
