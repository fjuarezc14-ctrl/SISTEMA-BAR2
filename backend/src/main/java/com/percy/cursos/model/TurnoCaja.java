package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Sesión de caja del bar con fondo de sencillo y arqueo ciego final.
 */
@Entity
@Table(name = "turnos_caja")
public class TurnoCaja {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    // Multicaja: caja física o canal donde opera este turno.
    // Nullable por compatibilidad con filas antiguas (DataInitializer las migra a CAJA-01 al arrancar)
    @ManyToOne
    @JoinColumn(name = "cash_register_id", nullable = true)
    private CashRegister cashRegister;

    @Column(name = "fecha_apertura", nullable = false)
    private LocalDateTime fechaApertura;

    @Column(name = "fecha_cierre")
    private LocalDateTime fechaCierre;

    @Column(name = "fondo_inicial", nullable = false, precision = 10, scale = 2)
    private BigDecimal fondoInicial;

    @Column(name = "total_efectivo_sistema", precision = 10, scale = 2)
    private BigDecimal totalEfectivoSistema = BigDecimal.ZERO;

    @Column(name = "total_yape_sistema", precision = 10, scale = 2)
    private BigDecimal totalYapeSistema = BigDecimal.ZERO;

    @Column(name = "total_tarjeta_sistema", precision = 10, scale = 2)
    private BigDecimal totalTarjetaSistema = BigDecimal.ZERO;

    @Column(name = "conteo_efectivo_ciego", precision = 10, scale = 2)
    private BigDecimal conteoEfectivoCiego;

    @Column(precision = 10, scale = 2)
    private BigDecimal diferencia;

    @Column(nullable = false, length = 15)
    private String estado = "ABIERTO"; // ABIERTO, CERRADO

    @Column(precision = 10, scale = 2)
    private BigDecimal openingExpectedFloat;

    @Column(precision = 10, scale = 2)
    private BigDecimal openingDifference;

    @Column(length = 200)
    private String openingNote;

    private Integer previousShiftId;

    @ManyToOne
    @JoinColumn(name = "handover_from_user_id")
    private Usuario handoverFromUser;

    @Column(columnDefinition = "TEXT")
    private String openingDenominations;

    @ManyToOne
    @JoinColumn(name = "opening_authorized_by_id")
    private Usuario openingAuthorizedBy;

    @Column(precision = 12, scale = 2)
    private BigDecimal waiterCashAdjustment;

    @JsonIgnore
    public BigDecimal getWaiterCashAdjustment() {
        return waiterCashAdjustment == null ? BigDecimal.ZERO : waiterCashAdjustment;
    }

    public void adjustWaiterCash(BigDecimal amount) {
        waiterCashAdjustment = getWaiterCashAdjustment().add(amount);
    }

    public BigDecimal getOpeningExpectedFloat() { return openingExpectedFloat; }
    public BigDecimal getOpeningDifference() { return openingDifference; }
    public String getOpeningNote() { return openingNote; }
    public Integer getPreviousShiftId() { return previousShiftId; }
    public Usuario getHandoverFromUser() { return handoverFromUser; }
    public String getOpeningDenominations() { return openingDenominations; }
    public Usuario getOpeningAuthorizedBy() { return openingAuthorizedBy; }

    public void recordOpening(TurnoCaja previousShift, String denominations, String note, Usuario authorizer) {
        openingDenominations = denominations;
        openingNote = note;
        openingAuthorizedBy = authorizer;
        if (previousShift != null) {
            previousShiftId = previousShift.getId();
            handoverFromUser = previousShift.getUsuario();
            openingExpectedFloat = previousShift.getConteoEfectivoCiego();
            if (openingExpectedFloat != null) {
                openingDifference = fondoInicial.subtract(openingExpectedFloat);
            }
        }
    }

    @JsonIgnore
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.fechaApertura == null) {
            this.fechaApertura = LocalDateTime.now();
        }
        if (this.totalEfectivoSistema == null) this.totalEfectivoSistema = BigDecimal.ZERO;
        if (this.totalYapeSistema == null) this.totalYapeSistema = BigDecimal.ZERO;
        if (this.totalTarjetaSistema == null) this.totalTarjetaSistema = BigDecimal.ZERO;
    }

    public TurnoCaja() {}

    public TurnoCaja(Usuario usuario, CashRegister cashRegister, BigDecimal fondoInicial) {
        this(usuario, fondoInicial);
        this.cashRegister = cashRegister;
    }

    public TurnoCaja(Usuario usuario, BigDecimal fondoInicial) {
        this.usuario = usuario;
        this.fondoInicial = fondoInicial;
        this.fechaApertura = LocalDateTime.now();
        this.estado = "ABIERTO";
        this.totalEfectivoSistema = BigDecimal.ZERO;
        this.totalYapeSistema = BigDecimal.ZERO;
        this.totalTarjetaSistema = BigDecimal.ZERO;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }

    public CashRegister getCashRegister() { return cashRegister; }
    public void setCashRegister(CashRegister cashRegister) { this.cashRegister = cashRegister; }

    @JsonIgnore
    public boolean isOpen() { return "ABIERTO".equalsIgnoreCase(estado); }

    public LocalDateTime getFechaApertura() { return fechaApertura; }
    public void setFechaApertura(LocalDateTime fechaApertura) { this.fechaApertura = fechaApertura; }

    public LocalDateTime getFechaCierre() { return fechaCierre; }
    public void setFechaCierre(LocalDateTime fechaCierre) { this.fechaCierre = fechaCierre; }

    public BigDecimal getFondoInicial() { return fondoInicial; }
    public void setFondoInicial(BigDecimal fondoInicial) { this.fondoInicial = fondoInicial; }

    public BigDecimal getTotalEfectivoSistema() { return totalEfectivoSistema; }
    public void setTotalEfectivoSistema(BigDecimal totalEfectivoSistema) { this.totalEfectivoSistema = totalEfectivoSistema; }

    /**
     * Efectivo esperado en cajón: fondo inicial + ventas en efectivo + movimientos de sencillo con mozos.
     * Devuelve null cuando totalEfectivoSistema está oculto (arqueo ciego para no administradores).
     */
    public BigDecimal getEfectivoEsperado() {
        if (totalEfectivoSistema == null) {
            return null;
        }
        BigDecimal fondo = fondoInicial != null ? fondoInicial : BigDecimal.ZERO;
        return fondo.add(totalEfectivoSistema).add(getWaiterCashAdjustment());
    }

    public BigDecimal getTotalYapeSistema() { return totalYapeSistema; }
    public void setTotalYapeSistema(BigDecimal totalYapeSistema) { this.totalYapeSistema = totalYapeSistema; }

    public BigDecimal getTotalTarjetaSistema() { return totalTarjetaSistema; }
    public void setTotalTarjetaSistema(BigDecimal totalTarjetaSistema) { this.totalTarjetaSistema = totalTarjetaSistema; }

    public BigDecimal getConteoEfectivoCiego() { return conteoEfectivoCiego; }
    public void setConteoEfectivoCiego(BigDecimal conteoEfectivoCiego) { this.conteoEfectivoCiego = conteoEfectivoCiego; }

    public BigDecimal getDiferencia() { return diferencia; }
    public void setDiferencia(BigDecimal diferencia) { this.diferencia = diferencia; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }
}
