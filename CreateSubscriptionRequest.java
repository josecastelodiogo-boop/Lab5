package org.tecsolution.service.web.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** Входящий JSON для POST /api/subscriptions. */
@Data
@NoArgsConstructor
public class CreateSubscriptionRequest {
    private String email;
    private String phone;
    private String ownerName;
    /** "USER" (физлицо, допустим и "INDIVIDUAL") или "CORPORATE". */
    private String type;
    /** Название тарифа: BASIC / STANDARD / PREMIUM (если не задан - BASIC). */
    private String planName;
    private double basePrice;
    /** Начальный баланс клиента (если не задан - 100000). */
    private Double balance = 100_000.0;
    /** Количество лицензий (только для CORPORATE). */
    private int licensesCount = 1;
    /** Корпоративная скидка в процентах (только для CORPORATE; если не задана - 10). */
    private Double corporateDiscountPercent = 10.0;
    private List<OptionDto> options = new ArrayList<>();
}
