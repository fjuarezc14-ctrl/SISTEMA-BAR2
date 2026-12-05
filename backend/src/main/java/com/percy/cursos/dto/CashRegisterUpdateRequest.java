package com.percy.cursos.dto;

import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Edición administrativa de caja. El código se conserva como identificador estable. */
public class CashRegisterUpdateRequest {
    @NotBlank(message = "El nombre de la caja es obligatorio")
    @Size(min = 3, max = 60, message = "El nombre debe tener entre 3 y 60 caracteres")
    private String name;

    @Size(max = 80, message = "La ubicación no puede superar 80 caracteres")
    private String location;

    @NotNull(message = "Indique si la caja es un canal virtual")
    private Boolean virtualChannel;

    @NotNull(message = "Indique si la caja está activa")
    private Boolean active;

    @Digits(integer = 8, fraction = 2)
    @PositiveOrZero
    private BigDecimal suggestedOpeningFloat;

    @Digits(integer = 8, fraction = 2)
    @PositiveOrZero
    private BigDecimal openingTolerance;

    private boolean suggestedOpeningFloatProvided;

    public CashRegisterUpdateRequest() {}

    public CashRegisterUpdateRequest(String name, String location, Boolean virtualChannel, Boolean active) {
        this.name = name;
        this.location = location;
        this.virtualChannel = virtualChannel;
        this.active = active;
    }

    @JsonSetter
    public void setName(String value) { name = value; }

    @JsonSetter
    public void setLocation(String value) { location = value; }

    @JsonSetter
    public void setVirtualChannel(Boolean value) { virtualChannel = value; }

    @JsonSetter
    public void setActive(Boolean value) { active = value; }

    @JsonSetter
    public void setSuggestedOpeningFloat(BigDecimal value) {
        suggestedOpeningFloat = value;
        suggestedOpeningFloatProvided = true;
    }

    @JsonSetter
    public void setOpeningTolerance(BigDecimal value) { openingTolerance = value; }

    public String name() { return name; }
    public String location() { return location; }
    public Boolean virtualChannel() { return virtualChannel; }
    public Boolean active() { return active; }
    public BigDecimal suggestedOpeningFloat() { return suggestedOpeningFloat; }
    public BigDecimal openingTolerance() { return openingTolerance; }
    public boolean hasSuggestedOpeningFloat() { return suggestedOpeningFloatProvided; }
}
