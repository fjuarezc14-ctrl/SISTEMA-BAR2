package com.percy.cursos.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class CierreCajaRequest {

    @NotNull(message = "El conteo físico de efectivo es obligatorio para el arqueo ciego")
    @PositiveOrZero(message = "El monto contado no puede ser negativo")
    private BigDecimal conteoEfectivoCiego;

    // Confirmación explícita para cerrar aunque queden cuentas sin cobrar (opcional, por defecto false)
    private Boolean forzarCierre = false;

    // Multicaja: turno a cerrar. Opcional: por defecto se cierra el turno propio del operador;
    // solo el Administrador puede indicar el turno de otro cajero (ej. turno abandonado)
    @Positive(message = "El turno indicado no es válido")
    private Integer shiftId;

    public CierreCajaRequest() {}

    public CierreCajaRequest(BigDecimal conteoEfectivoCiego) {
        this.conteoEfectivoCiego = conteoEfectivoCiego;
    }

    public BigDecimal getConteoEfectivoCiego() { return conteoEfectivoCiego; }
    public void setConteoEfectivoCiego(BigDecimal conteoEfectivoCiego) { this.conteoEfectivoCiego = conteoEfectivoCiego; }

    public Boolean getForzarCierre() { return forzarCierre; }
    public void setForzarCierre(Boolean forzarCierre) { this.forzarCierre = forzarCierre; }

    public Integer getShiftId() { return shiftId; }
    public void setShiftId(Integer shiftId) { this.shiftId = shiftId; }
}
