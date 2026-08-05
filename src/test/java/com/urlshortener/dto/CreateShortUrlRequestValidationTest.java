package com.urlshortener.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Infrastructure-independent: exercises the standalone Jakarta Bean
 * Validation runtime directly, without a Spring context.
 */
class CreateShortUrlRequestValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidatorFactory() {
        validatorFactory.close();
    }

    @Test
    void validRequestHasNoViolations() {
        CreateShortUrlRequest request = new CreateShortUrlRequest(
                "https://example.com/page", "my-alias", Instant.now().plus(1, ChronoUnit.DAYS));

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).isEmpty();
    }

    @Test
    void validRequestWithoutOptionalFieldsHasNoViolations() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", null, null);

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).isEmpty();
    }

    @Test
    void blankLongUrlIsRejected() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("", null, null);

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).isNotEmpty();
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("longUrl"));
    }

    @Test
    void disallowedSchemeIsRejected() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("javascript:alert(1)", null, null);

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("longUrl"));
    }

    @Test
    void tooLongUrlIsRejected() {
        String longUrl = "https://example.com/" + "a".repeat(2050);
        CreateShortUrlRequest request = new CreateShortUrlRequest(longUrl, null, null);

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("longUrl"));
    }

    @Test
    void invalidCustomAliasIsRejected() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "a!b", null);

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("customAlias"));
    }

    @Test
    void pastExpirationIsRejected() {
        CreateShortUrlRequest request = new CreateShortUrlRequest(
                "https://example.com", null, Instant.now().minus(1, ChronoUnit.DAYS));

        Set<ConstraintViolation<CreateShortUrlRequest>> violations = validator.validate(request);

        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("expiresAt"));
    }
}
