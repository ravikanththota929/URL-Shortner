package com.urlshortener.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ValidCustomAliasValidatorTest {

    private final ValidCustomAliasValidator validator = new ValidCustomAliasValidator();

    @ParameterizedTest
    @ValueSource(strings = {"abc", "my-alias", "my_alias_123", "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"})
    void acceptsAllowedAliases(String alias) {
        assertThat(validator.isValid(alias, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ab", "a!b", "has space", "has/slash", "toolongtoolongtoolongtoolongtoolong123456"})
    void rejectsDisallowedAliases(String alias) {
        assertThat(validator.isValid(alias, null)).isFalse();
    }

    @Test
    void treatsNullAndBlankAsValidSinceAliasIsOptional() {
        assertThat(validator.isValid(null, null)).isTrue();
        assertThat(validator.isValid("", null)).isTrue();
        assertThat(validator.isValid("   ", null)).isTrue();
    }
}
