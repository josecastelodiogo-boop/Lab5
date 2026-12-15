package org.tecsolution.service.service.impl;

import org.tecsolution.service.service.NotificationService;

/**
 * Имитация отправки письма. ЛР 5: «долгая сетевая отправка» (по умолчанию 2 секунды)
 * с выводом имени потока - так видно, что письмо уходит в фоновом потоке пула,
 * а HTTP-ответ клиенту возвращается сразу.
 */
public class EmailNotification implements NotificationService {
    private static final long DEFAULT_DELAY_MS = 2000;

    private final long delayMs;

    public EmailNotification() {
        this(DEFAULT_DELAY_MS);
    }

    public EmailNotification(long delayMs) {
        this.delayMs = delayMs;
    }

    @Override
    public void sendNotification(String message, String recipient) {
        System.out.println("[" + Thread.currentThread().getName() + "] Начинаем отправку чека...");
        try {
            Thread.sleep(delayMs); // Имитация долгой сетевой отправки (по умолчанию 2 секунды)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println("[" + Thread.currentThread().getName() + "] Чек успешно отправлен!");
    }
}