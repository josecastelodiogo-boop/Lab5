package org.tecsolution.service;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import lombok.extern.slf4j.Slf4j;
import org.tecsolution.service.billing.Billing;
import org.tecsolution.service.exception.DataAccessException;
import org.tecsolution.service.exception.DuplicateSubscriptionException;
import org.tecsolution.service.exception.InsufficientFundsException;
import org.tecsolution.service.exception.InvalidEmailException;
import org.tecsolution.service.exception.InvalidPhoneException;
import org.tecsolution.service.exception.InvalidPromoCodeException;
import org.tecsolution.service.exception.InvalidSubscriptionException;
import org.tecsolution.service.exception.PromoCodeExpiredException;
import org.tecsolution.service.exception.SubscriptionNotFoundException;
import org.tecsolution.service.repository.SubscriptionRepository;
import org.tecsolution.service.service.impl.EmailNotification;
import org.tecsolution.service.util.UserDataGenerator;
import org.tecsolution.service.web.SubscriptionController;

import java.util.Map;

/**
 * ЛР 5. Точка входа HTTP-сервера (REST API). Заменяет слой ui (JavaFX) слоем web.
 * Запуск: порт 8080 по умолчанию; другой порт - первым аргументом или переменной окружения PORT.
 */
@Slf4j
public class TecSolutionWebApp {
    private static final String JDBC_URL = "jdbc:h2:./data/tecsolution_db";
    private static final String DB_USER = "sa";
    private static final String DB_PASSWORD = "";
    private static final int DEFAULT_PORT = 8080;
    private static final int DEMO_USERS_COUNT = 15;
    private static final long SEED = 2026L;

    public static void main(String[] args) {
        // 1. Слои БД и бизнес-логики (те же, что в GUI-версии)
        SubscriptionRepository repository = new SubscriptionRepository(JDBC_URL, DB_USER, DB_PASSWORD);
        repository.initDatabase();
        Billing billing = new Billing(new EmailNotification(), repository);

        if (billing.getTotalCount() == 0) {
            int created = UserDataGenerator.populate(billing, DEMO_USERS_COUNT, SEED);
            log.info("Первый запуск: сгенерировано клиентов: {}", created);
        }

        // 2. HTTP-сервер
        int port = resolvePort(args);
        Javalin app = createApp(billing).start(port);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            app.stop();
            billing.shutdown();
        }));
        System.out.println("TecSolution REST API запущен: http://localhost:" + port + "/api/subscriptions");
    }

    /** Создаёт (но не запускает) приложение Javalin: маршруты + обработка исключений. Используется и в тестах. */
    public static Javalin createApp(Billing billing) {
        SubscriptionController controller = new SubscriptionController(billing);

        Javalin app = Javalin.create(config ->
                config.http.defaultContentType = "application/json; charset=utf-8");

        // 3. Маршруты (эндпоинты)
        app.get("/api/subscriptions", controller::getAll);
        app.get("/api/subscriptions/vip", controller::getVip);
        app.post("/api/subscriptions", controller::create);
        app.post("/api/billing/pay", controller::pay);
        app.post("/api/billing/pay-all", controller::payAll);

        // 4. Глобальный Exception Mapping: бизнес-исключения -> HTTP-статусы + JSON {"error": "..."}
        // 400 Bad Request - некорректные данные от клиента
        app.exception(InvalidSubscriptionException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(InvalidEmailException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(InvalidPhoneException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(InvalidPromoCodeException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        app.exception(IllegalArgumentException.class, (e, ctx) -> error(ctx, 400, e.getMessage()));
        // 404 Not Found - подписка с таким email не найдена
        app.exception(SubscriptionNotFoundException.class, (e, ctx) -> error(ctx, 404, e.getMessage()));
        // 409 Conflict - email уже зарегистрирован
        app.exception(DuplicateSubscriptionException.class, (e, ctx) -> error(ctx, 409, e.getMessage()));
        // Ошибки оплаты: 402 Payment Required (мало средств), 422 Unprocessable Entity (промокод истёк)
        app.exception(InsufficientFundsException.class, (e, ctx) -> error(ctx, 402, e.getMessage()));
        app.exception(PromoCodeExpiredException.class, (e, ctx) -> error(ctx, 422, e.getMessage()));
        // 500 Internal Server Error - сбои БД и прочие непредвиденные ошибки
        app.exception(DataAccessException.class, (e, ctx) -> {
            log.error("Ошибка базы данных", e);
            error(ctx, 500, "Ошибка базы данных: " + e.getMessage());
        });
        // Стандартные HTTP-ошибки самого Javalin (404 для неизвестного маршрута, 405 и т.д.) - тоже в JSON
        app.exception(HttpResponseException.class, (e, ctx) -> error(ctx, e.getStatus(), e.getMessage()));
        app.exception(Exception.class, (e, ctx) -> {
            log.error("Необработанная ошибка", e);
            error(ctx, 500, "Внутренняя ошибка сервера: " + e.getMessage());
        });
        return app;
    }

    private static void error(Context ctx, int status, String message) {
        ctx.status(status).json(Map.of("error", message == null ? "Неизвестная ошибка" : message));
    }

    private static int resolvePort(String[] args) {
        String raw = args.length > 0 ? args[0] : System.getenv("PORT");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PORT;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Порт должен быть числом, получено: " + raw);
        }
    }
}
