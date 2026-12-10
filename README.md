# TecSolution — ЛР 5: REST API (Javalin + Jackson) поверх проекта из ЛР 4

Сервис проката лодок и каяков. В ЛР 5 слой `ui` (JavaFX) дополнен веб-слоем `web`:
бизнес-логика (`Billing`) и БД (`SubscriptionRepository`, H2) используются без изменений.
Стек: Java 17+, Maven, Javalin 6.3.0, Jackson 2.18.1, JDBC (H2), Lombok, slf4j-simple.

## Запуск

    mvn clean package                              # тесты + исполняемый fat JAR
    java -jar target/tecsolution-1.0.jar           # REST-сервер, порт 8080
    java -jar target/tecsolution-1.0.jar 9090      # другой порт (или переменная окружения PORT)

    mvn compile exec:java                          # запуск сервера без JAR
    mvn javafx:run                                 # прежний GUI (JavaFX)
    java -cp target/tecsolution-1.0.jar org.tecsolution.service.Launcher   # GUI из fat JAR

> GUI и REST-сервер используют один и тот же файл БД `./data/tecsolution_db`, а встроенная H2
> не даёт открыть его двум процессам одновременно. Запускайте что-то одно.
> «Port already in use» → завершите старый процесс (`taskkill /F /IM java.exe`) или возьмите другой порт.

## Эндпоинты

| Метод | URL | Описание | Успех | Ошибки |
|-------|-----|----------|-------|--------|
| GET  | `/api/subscriptions` | все клиенты | 200 | 500 |
| GET  | `/api/subscriptions/vip?min=1000` | клиенты с ценой > min (Stream API) | 200 | 400 (min не число) |
| POST | `/api/subscriptions` | регистрация подписки | 201 | 400, 409 (email занят) |
| POST | `/api/billing/pay` | оплата по `{"email": ...}` | 200 + `chargedAmount` | 400, 404, 402, 422 |
| POST | `/api/billing/pay-all` | параллельная оплата всех (`CompletableFuture`) | 200 `{"paid","failed"}` | 500 |

### Exception Mapping (`TecSolutionWebApp.createApp`)

| Исключение | HTTP |
|------------|------|
| `InvalidSubscriptionException`, `InvalidEmailException`, `InvalidPhoneException`, `InvalidPromoCodeException`, `IllegalArgumentException` (в т.ч. битый JSON) | 400 |
| `SubscriptionNotFoundException` | 404 |
| `DuplicateSubscriptionException` | 409 |
| `InsufficientFundsException` | 402 |
| `PromoCodeExpiredException` | 422 |
| `DataAccessException`, любые прочие | 500 |

Тело любой ошибки: `{"error": "Текст ошибки"}`.

### Тело POST /api/subscriptions

    {
      "email": "corp_web@skyservice.ru", "phone": "+79991112233", "ownerName": "ООО Вектор",
      "type": "CORPORATE",          // USER | CORPORATE
      "planName": "PREMIUM",        // BASIC | STANDARD | PREMIUM (по умолчанию BASIC)
      "basePrice": 1500.0,
      "balance": 50000.0,           // необязательно, по умолчанию 100000
      "licensesCount": 5,           // только CORPORATE
      "corporateDiscountPercent": 10, // только CORPORATE, по умолчанию 10
      "options": [ { "name": "4K Ultra HD", "price": 200.0 } ]
    }

(Комментарии `//` в настоящем JSON недопустимы — готовый файл: `requests/test_sub.json`.)

## Тестирование API

* `requests.http` — IntelliJ IDEA Ultimate HTTP Client / VS Code REST Client;
* `scripts/test-api.ps1` (Windows PowerShell, `curl.exe` + JSON из файлов) и `scripts/test-api.sh`;
* автотесты: `mvn test` (`ApiIntegrationTest` поднимает настоящий сервер на свободном порту).

## Многопоточность (оценка «отлично»)

* `EmailNotification` имитирует отправку 2 секунды и печатает имя потока;
* `Billing` держит пул из 3 daemon-потоков (`ExecutorService`); письмо отправляется через
  `CompletableFuture.runAsync(..., executor)` — HTTP-ответ на оплату приходит сразу, а в консоли сервера
  позже появляется `[notify-pool-1] ... Чек отправлен`;
* `processAllPaymentsAsync()` — параллельная массовая оплата (`supplyAsync` + `allOf`);
* сборка в исполняемый JAR — `maven-shade-plugin` (Main-Class = `TecSolutionWebApp`).

## Структура

    org.tecsolution.service
    ├── TecSolutionWebApp   точка входа HTTP-сервера (маршруты + Exception Mapping)   <- НОВОЕ
    ├── TecSolutionApp      точка входа JavaFX (ЛР 4)
    ├── Launcher            запуск GUI из fat JAR
    ├── web/                SubscriptionController + dto/ (запросы и ответы JSON)    <- НОВОЕ
    ├── ui/                 MainController (JavaFX)
    ├── billing/ model/ exception/ repository/ service/ util/   без изменений, кроме Billing и EmailNotification

## Что изменено в коде из ЛР 4

* `Billing`: пул потоков, асинхронное уведомление, `processAllPaymentsAsync()`, `findVipSubscriptions()`,
  `shutdown()`; конструктор с `Executor` (в тестах `Runnable::run`);
* `EmailNotification`: задержка 2 с + имя потока; `TecSolutionApp.stop()` вызывает `billing.shutdown()`;
* `pom.xml`: Javalin, Jackson, exec-maven-plugin, Main-Class fat JAR → `TecSolutionWebApp`;
* `BillingTest`: синхронный `Executor` (иначе проверка письма была бы гонкой).
