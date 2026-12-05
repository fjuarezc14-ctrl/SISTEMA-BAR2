package com.percy.cursos.model;

import java.math.BigDecimal;
import org.hibernate.annotations.ColumnDefault;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Caja registradora física o canal virtual de cobro (Multicaja).
 * Cada caja admite como máximo un turno ABIERTO a la vez; el campo version se incrementa
 * al abrir un turno para serializar aperturas simultáneas sobre la misma caja (bloqueo optimista
 * compatible con datos de cajas existentes).
 */
@Entity
@Table(name = "cash_registers")
public class CashRegister {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(length = 80)
    private String location;

    // true para canales sin efectivo físico (ej. CAJA-DIGITAL de cobros QR)
    @Column(name = "virtual_channel", nullable = false)
    private boolean virtualChannel;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public static final BigDecimal DEFAULT_OPENING_TOLERANCE = new BigDecimal("5.00");

    @Column(precision = 10, scale = 2)
    private BigDecimal suggestedOpeningFloat;

    @ColumnDefault("5.00")
    @Column(precision = 10, scale = 2)
    private BigDecimal openingTolerance = DEFAULT_OPENING_TOLERANCE;

    public BigDecimal getSuggestedOpeningFloat() { return suggestedOpeningFloat; }
    public void setSuggestedOpeningFloat(BigDecimal value) { suggestedOpeningFloat = value; }
    public BigDecimal getOpeningTolerance() {
        return openingTolerance == null ? DEFAULT_OPENING_TOLERANCE : openingTolerance;
    }
    public void setOpeningTolerance(BigDecimal value) { openingTolerance = value; }

    @JsonIgnore
    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
    }

    public CashRegister() {}

    public CashRegister(String code, String name, String location, boolean virtualChannel) {
        this.code = code;
        this.name = name;
        this.location = location;
        this.virtualChannel = virtualChannel;
        this.active = true;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public boolean isVirtualChannel() { return virtualChannel; }
    public void setVirtualChannel(boolean virtualChannel) { this.virtualChannel = virtualChannel; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public Long getVersion() { return version; }
}
