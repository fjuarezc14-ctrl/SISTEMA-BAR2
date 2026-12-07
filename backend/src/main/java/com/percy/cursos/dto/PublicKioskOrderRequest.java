package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Solicitud enviada desde el kiosco QR de una mesa (parte JSON del multipart/form-data).
 */
public record PublicKioskOrderRequest(
        @NotEmpty(message = "El carrito no puede estar vacío")
        @Valid
        List<@NotNull CartItem> items,

        @NotBlank(message = "Debe seleccionar la modalidad de pago (DIGITAL, CASH o MIXED)")
        String paymentMode,

        String digitalChannel,

        @DecimalMin(value = "0.00", message = "El monto digital no puede ser negativo")
        @Digits(integer = 8, fraction = 2) BigDecimal digitalAmount,

        @DecimalMin(value = "0.00", message = "El monto en efectivo no puede ser negativo")
        @Digits(integer = 8, fraction = 2) BigDecimal cashAmount,

        @DecimalMin(value = "0.00", message = "El efectivo recibido no puede ser negativo")
        @Digits(integer = 8, fraction = 2) BigDecimal cashReceived,

        @Size(max = 100, message = "El nombre del pagador no debe exceder 100 caracteres")
        String payerName,

        @Size(max = 60, message = "El código de operación no debe exceder 60 caracteres")
        String operationCode,

        @Size(max = 80, message = "La referencia del cliente no debe exceder 80 caracteres")
        String customerReference) {

    public record CartItem(
            @NotNull(message = "El producto es obligatorio")
            Integer productId,

            @NotNull(message = "La cantidad es obligatoria")
            @Min(value = 1, message = "La cantidad mínima es 1")
            Integer quantity,

            @Size(max = 150, message = "La nota no debe exceder 150 caracteres")
            String notes) {}
}
