package com.urlshortener.dto;

import java.time.LocalDate;

public record DailyCountEntry(LocalDate date, long count) {
}
