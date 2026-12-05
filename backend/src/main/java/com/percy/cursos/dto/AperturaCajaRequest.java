package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.util.Map;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class AperturaCajaRequest {

    @NotNull(message = "El fondo inicial en efectivo es obligatorio")
    @PositiveOrZero(message = "El fondo inicial no puede ser negativo")
    @Digits(integer = 8, fraction = 2)
    private BigDecimal fondoInicial;

    @Size(max = 12)
    private Map<String, BigDecimal> denominations;

    @Size(max = 200)
    private String openingNote;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Size(max = 32)
    private String adminPin;

    public Map<String, BigDecimal> getDenominations() { return denominations; }
    public void setDenominations(Map<String, BigDecimal> value) { denominations = value; }
    public String getOpeningNote() { return openingNote; }
    public void setOpeningNote(String value) { openingNote = value; }
    public String getAdminPin() { return adminPin; }
    public void setAdminPin(String value) { adminPin = value; }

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
