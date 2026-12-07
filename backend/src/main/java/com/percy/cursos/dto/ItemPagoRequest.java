package com.percy.cursos.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class ItemPagoRequest {

    @NotBlank(message = "El método de pago es obligatorio (EFECTIVO, YAPE, PLIN, TARJETA)")
    private String metodoPago;

    @NotNull(message = "El monto a pagar es obligatorio")
    @Positive(message = "El monto a pagar debe ser mayor a 0")
    @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
    private BigDecimal montoPagado;

    @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
    private BigDecimal montoRecibido; // Solo para efectivo, para calcular vuelto
    private String referenciaOperacion; // Código de Yape o voucher POS

    public ItemPagoRequest() {}

    public ItemPagoRequest(String metodoPago, BigDecimal montoPagado, BigDecimal montoRecibido, String referenciaOperacion) {
        this.metodoPago = metodoPago;
        this.montoPagado = montoPagado;
        this.montoRecibido = montoRecibido;
        this.referenciaOperacion = referenciaOperacion;
    }

    public String getMetodoPago() { return metodoPago; }
    public void setMetodoPago(String metodoPago) { this.metodoPago = metodoPago; }

    public BigDecimal getMontoPagado() { return montoPagado; }
    public void setMontoPagado(BigDecimal montoPagado) { this.montoPagado = montoPagado; }

    public BigDecimal getMontoRecibido() { return montoRecibido; }
    public void setMontoRecibido(BigDecimal montoRecibido) { this.montoRecibido = montoRecibido; }

    public String getReferenciaOperacion() { return referenciaOperacion; }
    public void setReferenciaOperacion(String referenciaOperacion) { this.referenciaOperacion = referenciaOperacion; }
}
