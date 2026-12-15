package org.tecsolution.service.web;

import io.javalin.http.Context;
import org.tecsolution.service.billing.Billing;
import org.tecsolution.service.billing.PaymentSummary;
import org.tecsolution.service.exception.DuplicateSubscriptionException;
import org.tecsolution.service.exception.InsufficientFundsException;
import org.tecsolution.service.exception.InvalidSubscriptionException;
import org.tecsolution.service.exception.PromoCodeExpiredException;
import org.tecsolution.service.exception.SubscriptionNotFoundException;
import org.tecsolution.service.model.Boat;
import org.tecsolution.service.model.CorporateBoatRental;
import org.tecsolution.service.model.IndividualBoatRental;
import org.tecsolution.service.model.Option;
import org.tecsolution.service.model.Tariff;
import org.tecsolution.service.web.dto.CreateSubscriptionRequest;
import org.tecsolution.service.web.dto.OptionDto;
import org.tecsolution.service.web.dto.PaymentRequest;
import org.tecsolution.service.web.dto.SubscriptionResponse;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletionException;

/**
 * REST-контроллер: принимает HTTP-запросы, преобразует JSON <-> объекты и обращается
 * ТОЛЬКО к сервисному слою Billing (без SubscriptionRepository и SQL).
 * Исключения не перехватываются здесь: их превращает в HTTP-статусы TecSolutionWebApp (Exception Mapping).
 */
public class SubscriptionController {
    private static final double DEFAULT_VIP_MIN = 1000.0;

    private final Billing billing;

    public SubscriptionController(Billing billing) {
        this.billing = billing;
    }

    /** GET /api/subscriptions - все клиенты. */
    public void getAll(Context ctx) {
        List<SubscriptionResponse> body = billing.listSubscriptions().stream()
                .map(SubscriptionResponse::from)
                .toList();
        ctx.status(200).json(body);
    }

    /** GET /api/subscriptions/vip?min=1000 - клиенты с ценой выше порога (Stream API в Billing). */
    public void getVip(Context ctx) {
        double min = parseMin(ctx.queryParam("min"));
        List<SubscriptionResponse> body = billing.findVipSubscriptions(min).stream()
                .map(SubscriptionResponse::from)
                .toList();
        ctx.status(200).json(body);
    }

    /** POST /api/subscriptions - регистрация новой подписки (201 Created). */
    public void create(Context ctx) throws DuplicateSubscriptionException {
        CreateSubscriptionRequest req = readBody(ctx, CreateSubscriptionRequest.class);
        if (req.getEmail() == null || req.getEmail().isBlank()) {
            throw new InvalidSubscriptionException("Поле 'email' обязательно для заполнения");
        }
        String email = req.getEmail().trim();
        Boat boat = buildBoat(req);

        billing.registerSubscription(email, boat);

        ctx.status(201).json(Map.of(
                "message", "Подписка успешно зарегистрирована",
                "email", email,
                "totalPrice", boat.calculateBillingPrice()));
    }

    /** POST /api/billing/pay - оплата по email (200 OK + списанная сумма). */
    public void pay(Context ctx)
            throws SubscriptionNotFoundException, PromoCodeExpiredException, InsufficientFundsException {
        PaymentRequest req = readBody(ctx, PaymentRequest.class);
        if (req.getEmail() == null || req.getEmail().isBlank()) {
            throw new IllegalArgumentException("Укажите 'email' для проведения оплаты");
        }
        String email = req.getEmail().trim();

        long start = System.nanoTime();
        double charged = billing.processPaymentByEmail(email);   // письмо уйдёт в фоновом потоке
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        ctx.status(200).json(Map.of(
                "status", "PAID",
                "message", "Оплата для " + email + " успешно проведена",
                "chargedAmount", charged,
                "responseTimeMs", elapsedMs));
    }

    /** POST /api/billing/pay-all - массовая параллельная оплата (CompletableFuture в пуле потоков). */
    public void payAll(Context ctx) {
        try {
            PaymentSummary summary = billing.processAllPaymentsAsync().join();
            ctx.status(200).json(Map.of("paid", summary.paid(), "failed", summary.failed()));
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;           // например DataAccessException -> 500 в обработчике исключений
            }
            throw e;
        }
    }

    // ---------- вспомогательные методы ----------

    /** Читает тело запроса; некорректный/пустой JSON -> IllegalArgumentException (HTTP 400). */
    private static <T> T readBody(Context ctx, Class<T> type) {
        if (ctx.body().isBlank()) {
            throw new IllegalArgumentException("Тело запроса пустое: ожидается JSON");
        }
        try {
            return ctx.bodyAsClass(type);
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName()
                    : e.getMessage().lines().findFirst().orElse("");
            throw new IllegalArgumentException("Некорректный JSON в теле запроса: " + reason);
        }
    }

    private static double parseMin(String minParam) {
        if (minParam == null || minParam.isBlank()) {
            return DEFAULT_VIP_MIN;
        }
        try {
            double value = Double.parseDouble(minParam.trim().replace(',', '.'));
            if (!Double.isFinite(value)) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Параметр 'min' должен быть числом, получено: " + minParam);
        }
    }

    /** Собирает нужный наследник Boat по полю type и добавляет опции. */
    private static Boat buildBoat(CreateSubscriptionRequest req) {
        String type = req.getType() == null ? "" : req.getType().trim().toUpperCase(Locale.ROOT);
        double balance = req.getBalance() == null ? 100_000.0 : req.getBalance();

        Boat boat = switch (type) {
            case "CORPORATE" -> {
                double discountPercent = req.getCorporateDiscountPercent() == null
                        ? 10.0 : req.getCorporateDiscountPercent();
                CorporateBoatRental corporate = new CorporateBoatRental(req.getOwnerName(), req.getPhone(),
                        req.getBasePrice(), balance, discountPercent / 100.0);
                corporate.setLicenses(req.getLicensesCount());
                yield corporate;
            }
            case "USER", "INDIVIDUAL" -> new IndividualBoatRental(req.getOwnerName(), req.getPhone(),
                    req.getBasePrice(), balance);
            default -> throw new InvalidSubscriptionException("Неизвестный тип подписки: " + req.getType()
                    + ". Ожидается USER или CORPORATE");
        };

        boat.setTariff(parseTariff(req.getPlanName()));

        if (req.getOptions() != null) {
            for (OptionDto option : req.getOptions()) {
                if (option == null || option.getName() == null || option.getName().isBlank()) {
                    throw new InvalidSubscriptionException("У каждой опции должно быть поле 'name'");
                }
                if (option.getPrice() < 0) {
                    throw new InvalidSubscriptionException("Цена опции не может быть отрицательной: " + option.getName());
                }
                boat.addOption(new Option(option.getName(), option.getPrice()));
            }
        }
        return boat;
    }

    private static Tariff parseTariff(String planName) {
        if (planName == null || planName.isBlank()) {
            return Tariff.BASIC;
        }
        try {
            return Tariff.valueOf(planName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidSubscriptionException(
                    "Неизвестный тариф: " + planName + ". Ожидается BASIC, STANDARD или PREMIUM");
        }
    }
}
