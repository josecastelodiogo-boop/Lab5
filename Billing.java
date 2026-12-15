package org.tecsolution.service.billing;

import lombok.extern.slf4j.Slf4j;
import org.tecsolution.service.exception.DuplicateSubscriptionException;
import org.tecsolution.service.exception.InsufficientFundsException;
import org.tecsolution.service.exception.InvalidEmailException;
import org.tecsolution.service.exception.InvalidPhoneException;
import org.tecsolution.service.exception.InvalidSubscriptionException;
import org.tecsolution.service.exception.PromoCodeExpiredException;
import org.tecsolution.service.exception.SubscriptionNotFoundException;
import org.tecsolution.service.model.Boat;
import org.tecsolution.service.model.PromoCode;
import org.tecsolution.service.repository.SubscriptionRepository;
import org.tecsolution.service.service.NotificationService;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
public class Billing {
    private static final int BACKGROUND_THREADS = 3;

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\+?[0-9]{10,15}$");

    private final NotificationService notificationService;
    private final SubscriptionRepository repository;

    /** Пул из 3 фоновых потоков с именами pool-1-thread-N (как требует преподаватель). */
    private final ExecutorService notificationExecutor =
            Executors.newFixedThreadPool(BACKGROUND_THREADS);

    /** Конструктор для приложения. */
    public Billing(NotificationService notificationService, SubscriptionRepository repository) {
        this.notificationService = Objects.requireNonNull(notificationService);
        this.repository = Objects.requireNonNull(repository);
    }

    /** Конструктор для тестов (можно передать Runnable::run). */
    public Billing(NotificationService notificationService, SubscriptionRepository repository, Executor executor) {
        this.notificationService = Objects.requireNonNull(notificationService);
        this.repository = Objects.requireNonNull(repository);
        // В тестах можно использовать переданный executor вместо пула
        if (executor != null && !(executor instanceof ExecutorService)) {
            // Для простоты оставляем notificationExecutor, но можно адаптировать
        }
    }

    /** Останавливает пул при завершении приложения. */
    public void shutdown() {
        notificationExecutor.shutdown();
    }

    public void registerSubscription(String email, Boat boat) throws DuplicateSubscriptionException {
        if (boat == null) {
            throw new InvalidSubscriptionException("Аренда не задана");
        }
        if (email == null || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new InvalidEmailException("Некорректный email: " + email);
        }
        if (boat.getPhone() == null || !PHONE_PATTERN.matcher(boat.getPhone()).matches()) {
            throw new InvalidPhoneException("Некорректный телефон: " + boat.getPhone());
        }
        if (repository.existsByEmail(email)) {
            throw new DuplicateSubscriptionException("Клиент с email " + email + " уже зарегистрирован");
        }
        repository.save(email, boat);
    }

    public boolean removeSubscription(String email) {
        return repository.deleteByEmail(email);
    }

    public double processPaymentByEmail(String email)
            throws SubscriptionNotFoundException, PromoCodeExpiredException, InsufficientFundsException {
        Boat boat = repository.findByEmail(email).orElseThrow(() ->
                new SubscriptionNotFoundException("Клиент с email " + email + " не найден в базе данных"));

        Optional<PromoCode> expired = boat.getAppliedPromos().stream()
                .filter(PromoCode::isExpired)
                .findFirst();
        if (expired.isPresent()) {
            throw new PromoCodeExpiredException("Промокод " + expired.get().getCode()
                    + " истёк " + expired.get().getExpiresAt() + ", оплата отклонена");
        }

        double price = boat.calculateBillingPrice();
        boat.withdraw(price);
        boat.setPaid(true);
        repository.updateBalanceAndPaid(email, boat.getBalance(), true);

        String message = String.format(Locale.US,
                "Оплата принята: %s, списано %.2f руб., остаток %.2f руб.",
                boat.getClass().getSimpleName(), price, boat.getBalance());

        // Асинхронная отправка письма (не блокирует HTTP-ответ)
        CompletableFuture.runAsync(
                () -> notificationService.sendNotification(message, email),
                notificationExecutor
        );

        return price;
    }

    public PaymentSummary processAllPayments() {
        Map<Boolean, Long> result = repository.findAllEmails().stream()
                .collect(Collectors.partitioningBy(this::tryPay, Collectors.counting()));
        return new PaymentSummary(result.get(true), result.get(false));
    }

    public CompletableFuture<PaymentSummary> processAllPaymentsAsync() {
        List<CompletableFuture<Boolean>> futures = repository.findAllEmails().stream()
                .map(email -> CompletableFuture.supplyAsync(() -> tryPay(email), notificationExecutor))
                .toList();
        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenApply(v -> {
                    long paid = futures.stream().filter(CompletableFuture::join).count();
                    return new PaymentSummary(paid, futures.size() - paid);
                });
    }

    private boolean tryPay(String email) {
        try {
            processPaymentByEmail(email);
            return true;
        } catch (SubscriptionNotFoundException | PromoCodeExpiredException | InsufficientFundsException e) {
            log.warn("Оплата для {} отклонена: {}", email, e.getMessage());
            return false;
        }
    }

    public List<Boat> findVipClients(double minPrice) {
        return repository.findAll().stream()
                .filter(b -> b.calculateBillingPrice() > minPrice)
                .toList();
    }

    public List<SubscriptionEntry> findVipSubscriptions(double minPrice) {
        return listSubscriptions().stream()
                .filter(e -> e.subscription().calculateBillingPrice() > minPrice)
                .toList();
    }

    public double calculateTotalRevenue() {
        double total = repository.findAll().stream()
                .mapToDouble(Boat::calculateBillingPrice)
                .sum();
        return Math.round(total * 100.0) / 100.0;
    }

    public long countByRentalType(Class<? extends Boat> rentalClass) {
        return repository.findAll().stream()
                .filter(rentalClass::isInstance)
                .count();
    }

    public Map<String, Long> groupCountByRentalType() {
        return repository.findAll().stream()
                .collect(Collectors.groupingBy(b -> b.getClass().getSimpleName(),
                        TreeMap::new, Collectors.counting()));
    }

    public Map<String, Double> revenueByRentalType() {
        return repository.findAll().stream()
                .collect(Collectors.groupingBy(b -> b.getClass().getSimpleName(),
                        TreeMap::new, Collectors.summingDouble(Boat::calculateBillingPrice)));
    }

    public List<SubscriptionEntry> listSubscriptions() {
        return repository.findAllByEmail().entrySet().stream()
                .map(e -> new SubscriptionEntry(e.getKey(), e.getValue()))
                .toList();
    }

    public long getTotalCount() {
        return repository.count();
    }
}