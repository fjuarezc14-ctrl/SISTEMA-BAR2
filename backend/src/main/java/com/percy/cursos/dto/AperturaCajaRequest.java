package com.percy.cursos.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class AperturaCajaRequest {

    @NotNull(message = "El fondo inicial en efectivo es obligatorio")
    @PositiveOrZero(message = "El fondo inicial no puede ser negativo")
    private BigDecimal fondoInicial;

    // Multicaja: caja donde se abre el turno. Opcional por compatibilidad: si no se envía,
    // se usa la primera caja física activa y libre (CAJA-01, CAJA-02...)
    @Positive(message = "La caja seleccionada no es válida")
    private Integer cashRegisterId;

    public AperturaCajaRequest() {}

    public AperturaCajaRequest(BigDecimal fondoInicial) {
        this.fondoInicial = fondoInicial;
    }

    public BigDecimal getFondoInicial() { return fondoInicial; }
    public void setFondoInicial(BigDecimal fondoInicial) { this.fondoInicial = fondoInicial; }

    public Integer getCashRegisterId() { return cashRegisterId; }
    public void setCashRegisterId(Integer cashRegisterId) { this.cashRegisterId = cashRegisterId; }
}
