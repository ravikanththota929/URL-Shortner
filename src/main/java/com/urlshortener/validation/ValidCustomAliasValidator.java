package com.urlshortener.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.regex.Pattern;

public class ValidCustomAliasValidator implements ConstraintValidator<ValidCustomAlias, String> {

    private static final Pattern ALLOWED_ALIAS = Pattern.compile("^[A-Za-z0-9_-]{3,32}$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            // customAlias is optional; absence is valid.
            return true;
        }
        return ALLOWED_ALIAS.matcher(value).matches();
    }
}
