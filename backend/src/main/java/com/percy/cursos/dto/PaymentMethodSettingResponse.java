package com.percy.cursos.dto;

import java.time.LocalDateTime;

/**
 * Vista de administración de un canal digital. qrImageUrl apunta al endpoint protegido de administración
 * (permite previsualizar el QR aunque el canal esté deshabilitado).
 */
public record PaymentMethodSettingResponse(
        String channel,
        String holderName,
        String phoneNumber,
        boolean enabled,
        boolean reservationsEnabled,
        boolean hasQrImage,
        String qrImageUrl,
        LocalDateTime updatedAt) {
}
