package org.tecsolution.service.billing;

import org.tecsolution.service.model.Boat;

/** Строка списка клиентов: email (ключ в БД) + подписка. Нужна, т.к. модель Boat не хранит email. */
public record SubscriptionEntry(String email, Boat subscription) {
}
