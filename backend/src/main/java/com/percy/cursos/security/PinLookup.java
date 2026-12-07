package com.percy.cursos.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PinLookup {
    private final SecretKeySpec key;

    public PinLookup(@Value("${app.pin-pepper:${jwt.secret}}") String pepper) {
        byte[] secret = Base64.getDecoder().decode(pepper);
        if (secret.length < 32) throw new IllegalArgumentException("La clave de PIN requiere al menos 32 bytes.");
        key = new SecretKeySpec(secret, "HmacSHA256");
    }

    public String digest(String pin) {
        if (pin == null || !pin.matches("[0-9]{4}")) throw new IllegalArgumentException("PIN inválido");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(("BAR-V4/PIN/v1/" + pin).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo proteger el PIN", e);
        }
    }
}
