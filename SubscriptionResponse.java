package org.tecsolution.service.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.tecsolution.service.billing.SubscriptionEntry;
import org.tecsolution.service.model.Boat;
import org.tecsolution.service.model.CorporateBoatRental;
import org.tecsolution.service.model.PromoCode;
import org.tecsolution.service.model.RentalType;

import java.util.List;

/**
 * Исходящий JSON: подписка вместе с email и итоговой ценой.
 * Доменные сущности наружу не отдаются (в них нет email, есть LocalDate и служебные геттеры).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SubscriptionResponse(
        String email,
        String phone,
        String ownerName,
        String type,
        String tariff,
        double basePrice,
        double balance,
        Integer licenses,
        Double corporateDiscountPercent,
        boolean paid,
        double totalPrice,
        List<OptionDto> options,
        List<PromoInfo> promoCodes) {

    public record PromoInfo(String code, double discountPercent, String expiresAt, boolean expired) {
        static PromoInfo from(PromoCode promo) {
            return new PromoInfo(promo.getCode(), promo.getDiscountPercent(),
                    promo.getExpiresAt().toString(), promo.isExpired());
        }
    }

    public static SubscriptionResponse from(SubscriptionEntry entry) {
        Boat boat = entry.subscription();
        Integer licenses = null;
        Double discountPercent = null;
        if (boat instanceof CorporateBoatRental corporate) {
            licenses = corporate.getLicenses();
            discountPercent = Math.round(corporate.getCorporateDiscount() * 10_000.0) / 100.0;
        }
        return new SubscriptionResponse(
                entry.email(),
                boat.getPhone(),
                boat.getOwnerName(),
                boat.getRentalType() == RentalType.CORPORATE ? "CORPORATE" : "USER",
                boat.getTariff().name(),
                boat.getBasePrice(),
                boat.getBalance(),
                licenses,
                discountPercent,
                boat.isPaid(),
                boat.calculateBillingPrice(),
                boat.getAppliedOptions().stream().map(o -> new OptionDto(o.getName(), o.getPrice())).toList(),
                boat.getAppliedPromos().stream().map(PromoInfo::from).toList());
    }
}
