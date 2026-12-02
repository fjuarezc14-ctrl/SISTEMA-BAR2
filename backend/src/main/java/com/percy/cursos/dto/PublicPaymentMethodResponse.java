package com.percy.cursos.dto;

/**
 * Canal digital habilitado, tal como lo ve el cliente en el kiosco público.
 * Solo datos necesarios para pagar: titular, celular e imagen pública del QR.
 */
public record PublicPaymentMethodResponse(
        String channel,
        String holderName,
        String phoneNumber,
        String qrImageUrl) {
}
