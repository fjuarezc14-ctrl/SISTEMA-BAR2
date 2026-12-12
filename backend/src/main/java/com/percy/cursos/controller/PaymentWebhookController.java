package com.percy.cursos.controller;

import com.percy.cursos.service.ReservationPayments;
import com.percy.cursos.service.SandboxPaymentGateway;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("!prod & (dev | test)")
@ConditionalOnProperty(name = "payment.provider", havingValue = "sandbox")
public class PaymentWebhookController {
    private final SandboxPaymentGateway gateway;
    private final ReservationPayments payments;

    public PaymentWebhookController(SandboxPaymentGateway gateway, ReservationPayments payments) {
        this.gateway = gateway;
        this.payments = payments;
    }

    @PostMapping("/api/v1/public/payments/webhook")
    public void receive(@RequestBody byte[] body,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        payments.confirmSandbox(gateway.verify(body, signature));
    }
}
