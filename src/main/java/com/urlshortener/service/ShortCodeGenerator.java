package com.urlshortener.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Objects;

/**
 * Generates random Base62 short codes.
 *
 * <p><b>Why random Base62, rather than a sequential/database-ID-derived
 * code or a UUID:</b>
 * <ul>
 *   <li>Sequential/ID-derived codes are enumerable — an attacker can walk
 *       {@code 1, 2, 3...} to discover other users' links and infer link
 *       creation volume. Random codes avoid this (see
 *       docs/architecture-decisions.md ADR-002).</li>
 *   <li>A UUID (36 characters, with hyphens) defeats the purpose of a
 *       "short" URL and is unnecessarily long for this use case.</li>
 *   <li>{@link SecureRandom} (a cryptographically strong RNG), not
 *       {@link java.util.Random}, is used specifically so short codes are
 *       not predictable/guessable from observed output or a guessable
 *       seed — closing an attack vector a weaker PRNG would leave open.</li>
 * </ul>
 * Collision handling (retry) is intentionally NOT implemented here — this
 * class only produces a candidate code; checking for collisions and
 * retrying is the persistence-aware {@code ShortUrlService}'s
 * responsibility, since only it knows what already exists in the database.
 */
@Component
public class ShortCodeGenerator {

    private static final String BASE62_ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int MIN_LENGTH = 4;

    private final SecureRandom secureRandom;
    private final int codeLength;

    @Autowired
    public ShortCodeGenerator(@Value("${app.short-code.length:7}") int codeLength) {
        this(codeLength, new SecureRandom());
    }

    ShortCodeGenerator(int codeLength, SecureRandom secureRandom) {
        if (codeLength < MIN_LENGTH) {
            throw new IllegalArgumentException(
                    "codeLength must be at least " + MIN_LENGTH + " but was " + codeLength);
        }
        this.codeLength = codeLength;
        this.secureRandom = Objects.requireNonNull(secureRandom, "secureRandom must not be null");
    }

    public String generate() {
        StringBuilder builder = new StringBuilder(codeLength);
        for (int i = 0; i < codeLength; i++) {
            builder.append(BASE62_ALPHABET.charAt(secureRandom.nextInt(BASE62_ALPHABET.length())));
        }
        return builder.toString();
    }

    public int getCodeLength() {
        return codeLength;
    }
}
