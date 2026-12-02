package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonBackReference;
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

/**
 * Registro de cobro multi-método: Efectivo con vuelto, Yape/Plin o Tarjeta.
 */
@Entity
@Table(name = "pagos")
public class Pago {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "venta_id", nullable = false)
    @JsonBackReference(value = "venta-pagos")
    private Venta venta;

    // Oculto en JSON: serializar el turno exponía al cajero los totales del sistema (rompía el arqueo ciego)
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "turno_caja_id", nullable = false)
    private TurnoCaja turnoCaja;

    @Column(name = "metodo_pago", nullable = false, length = 20)
    private String metodoPago; // EFECTIVO, YAPE, PLIN, TARJETA

    @Column(name = "monto_pagado", nullable = false, precision = 10, scale = 2)
    private BigDecimal montoPagado;

    @Column(name = "monto_recibido", precision = 10, scale = 2)
    private BigDecimal montoRecibido;

    @Column(name = "vuelto_entregado", precision = 10, scale = 2)
    private BigDecimal vueltoEntregado = BigDecimal.ZERO;

    @Column(name = "referencia_operacion", length = 50)
    private String referenciaOperacion;

    @Column(name = "fecha_hora_pago", nullable = false)
    private LocalDateTime fechaHoraPago;

    @PrePersist
    public void prePersist() {
        if (this.fechaHoraPago == null) {
            this.fechaHoraPago = LocalDateTime.now();
        }
        if (this.vueltoEntregado == null) {
            this.vueltoEntregado = BigDecimal.ZERO;
        }
    }

    public Pago() {}

    public Pago(TurnoCaja turnoCaja, String metodoPago, BigDecimal montoPagado, BigDecimal montoRecibido, BigDecimal vueltoEntregado, String referenciaOperacion) {
        this.turnoCaja = turnoCaja;
        this.metodoPago = metodoPago;
        this.montoPagado = montoPagado;
        this.montoRecibido = montoRecibido;
        this.vueltoEntregado = (vueltoEntregado != null) ? vueltoEntregado : BigDecimal.ZERO;
        this.referenciaOperacion = referenciaOperacion;
        this.fechaHoraPago = LocalDateTime.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Venta getVenta() { return venta; }
    public void setVenta(Venta venta) { this.venta = venta; }

    public TurnoCaja getTurnoCaja() { return turnoCaja; }

    // Solo el identificador del turno se expone en JSON
    public Integer getCashShiftId() { return turnoCaja != null ? turnoCaja.getId() : null; }
    public void setTurnoCaja(TurnoCaja turnoCaja) { this.turnoCaja = turnoCaja; }

    public String getMetodoPago() { return metodoPago; }
    public void setMetodoPago(String metodoPago) { this.metodoPago = metodoPago; }

    public BigDecimal getMontoPagado() { return montoPagado; }
    public void setMontoPagado(BigDecimal montoPagado) { this.montoPagado = montoPagado; }

    public BigDecimal getMontoRecibido() { return montoRecibido; }
    public void setMontoRecibido(BigDecimal montoRecibido) { this.montoRecibido = montoRecibido; }

    public BigDecimal getVueltoEntregado() { return vueltoEntregado; }
    public void setVueltoEntregado(BigDecimal vueltoEntregado) { this.vueltoEntregado = vueltoEntregado; }

    public String getReferenciaOperacion() { return referenciaOperacion; }
    public void setReferenciaOperacion(String referenciaOperacion) { this.referenciaOperacion = referenciaOperacion; }

    public LocalDateTime getFechaHoraPago() { return fechaHoraPago; }
    public void setFechaHoraPago(LocalDateTime fechaHoraPago) { this.fechaHoraPago = fechaHoraPago; }
}
