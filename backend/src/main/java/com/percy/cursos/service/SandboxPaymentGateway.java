package com.percy.cursos.service;

import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationPaymentStatus;
import com.percy.cursos.model.ReservationPolicy;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;

@Service
@Profile("!prod & (dev | test)")
@ConditionalOnProperty(name = "payment.provider", havingValue = "sandbox")
public class SandboxPaymentGateway implements PaymentGateway {
    private final byte[] secret;

    public SandboxPaymentGateway(@Value("${PAYMENT_WEBHOOK_SECRET}") String key) {
        if (key.isBlank()) throw new IllegalArgumentException("Falta la firma de pruebas");
        this.secret = key.getBytes(StandardCharsets.UTF_8);
    }

    public record Event(String reference, String operation, String status, String currency, BigDecimal amount) {}

    public Event verify(byte[] body, String signature) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            if (signature == null || !signature.matches("[0-9a-fA-F]{64}")
                    || !MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature))) {
                throw new BadCredentialsException("Firma inválida");
            }
            return new tools.jackson.databind.ObjectMapper().readValue(body, Event.class);
        } catch (GeneralSecurityException | tools.jackson.core.JacksonException ex) {
            throw new BadCredentialsException("Notificación inválida");
        }
    }

    public List<Destination> destinations(ReservationPolicy policy) {
        return List.of(new Destination("SANDBOX", "Pruebas", "", null, null));
    }

    public void requestRefund(Reservation reservation) {
        reservation.setPaymentStatus(ReservationPaymentStatus.REFUNDED);
    }
}
