package com.urlshortener.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates an optional custom alias: 3-32 characters, letters/digits/
 * hyphen/underscore only. Null/blank values are treated as valid since the
 * alias itself is optional.
 */
@Documented
@Constraint(validatedBy = ValidCustomAliasValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidCustomAlias {

    String message() default "customAlias must be 3-32 characters long and contain only letters, digits, hyphens, and underscores";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
