package org.tecsolution.service.web.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

/** Входящий JSON для POST /api/billing/pay: {"email": "user@mail.com"}. */
@Data
@NoArgsConstructor
public class PaymentRequest {
    private String email;
}
