package com.percy.cursos.service;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import com.percy.cursos.exception.TooManyAttemptsException;

/**
 * Control de frecuencia (rate limiting) por IP para envíos públicos desde el kiosco QR.
 * Evita spam de pedidos o abuso de subida de imágenes sin requerir autenticación previa.
 */
@Service
public class KioskRateLimitService {

    private static final int MAX_ORDERS_PER_MINUTE = 12;
    private static final long WINDOW_SECONDS = 60L;

    private final Map<String, Deque<Instant>> requestTimestampsByIp = new ConcurrentHashMap<>();

    public void checkAllowed(String clientIp) {
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(WINDOW_SECONDS);

        Deque<Instant> timestamps = requestTimestampsByIp.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_ORDERS_PER_MINUTE) {
                throw new TooManyAttemptsException(
                        "Has realizado demasiados pedidos en pocos segundos. Espera un momento antes de intentar de nuevo.");
            }
            timestamps.addLast(now);
        }
    }
}
