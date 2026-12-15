package org.tecsolution.service.exception;

import lombok.experimental.StandardException;

/** Непроверяемое: некорректные данные аренды. */
@StandardException
public class InvalidSubscriptionException extends RuntimeException {
}
