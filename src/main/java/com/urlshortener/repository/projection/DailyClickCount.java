package com.urlshortener.repository.projection;

import java.time.LocalDate;

/**
 * Projection for a single day's click count (see
 * {@code ClickEventRepository#countClicksByDay}).
 */
public interface DailyClickCount {

    LocalDate getDay();

    long getClickCount();
}
