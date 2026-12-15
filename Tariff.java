package org.tecsolution.service.model;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Тарифный план: множитель к базовой стоимости; хранится в колонке rentals.tariff. */
@Getter
@RequiredArgsConstructor
public enum Tariff {
    BASIC(1.0),
    STANDARD(1.25),
    PREMIUM(1.5);

    private final double multiplier;
}
