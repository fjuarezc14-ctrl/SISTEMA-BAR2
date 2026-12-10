package com.percy.cursos.model;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Mesas físicas del bar con estados: LIBRE, OCUPADA, PIDIENDO_CUENTA.
 */
@Entity
@Table(name = "mesas")
public class Mesa {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "numero_mesa", unique = true, nullable = false, length = 30)
    private String numeroMesa;

    @Column(nullable = false)
    private Integer capacidad;

    /** Aforo máximo flexible en grupo (considerando asistentes de pie). */
    @Column(name = "capacidad_maxima")
    private Integer capacidadMaxima;

    /** Zona o salón al que pertenece la mesa (ej. Salón Principal, Catedral, Terraza, Box VIP). */
    @Column(name = "zone_name", length = 50)
    private String zoneName;

    /** Si la mesa puede ser reservada desde la web pública. */
    @Column(name = "reservable")
    private Boolean reservable = Boolean.TRUE;

    @Column(nullable = false, length = 20)
    private String estado = "LIBRE";

    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer openedByWaiterId;

    public Integer getOpenedByWaiterId() { return openedByWaiterId; }
    public void setOpenedByWaiterId(Integer id) { openedByWaiterId = id; }

    // Token único para el código QR físico de la mesa y bandera de habilitación de autopedido
    // (la unicidad se valida en el flujo de asignación de tokens)
    @Column(name = "qr_token", length = 64)
    private String qrToken;

    @Column(name = "qr_enabled")
    private Boolean qrEnabled = Boolean.TRUE;

    @PrePersist
    public void prePersist() {
        if (this.qrToken == null || this.qrToken.isBlank()) {
            this.qrToken = UUID.randomUUID().toString();
        }
        if (this.qrEnabled == null) {
            this.qrEnabled = Boolean.TRUE;
        }
        if (this.reservable == null) {
            this.reservable = Boolean.TRUE;
        }
        if (this.capacidadMaxima == null && this.capacidad != null) {
            this.capacidadMaxima = this.capacidad;
        }
    }

    public Mesa() {}

    public Mesa(String numeroMesa, Integer capacidad, String estado) {
        this.numeroMesa = numeroMesa;
        this.capacidad = capacidad;
        this.estado = (estado != null) ? estado : "LIBRE";
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getNumeroMesa() { return numeroMesa; }
    public void setNumeroMesa(String numeroMesa) { this.numeroMesa = numeroMesa; }

    public Integer getCapacidad() { return capacidad; }
    public void setCapacidad(Integer capacidad) { this.capacidad = capacidad; }

    public Integer getCapacidadMaxima() { return capacidadMaxima; }
    public void setCapacidadMaxima(Integer capacidadMaxima) { this.capacidadMaxima = capacidadMaxima; }

    public int getCapacidadMaximaEfectiva() {
        if (capacidadMaxima != null && capacidadMaxima > 0) {
            return capacidadMaxima;
        }
        return capacidad != null ? capacidad : 0;
    }

    public String getZoneName() { return zoneName; }
    public void setZoneName(String zoneName) { this.zoneName = zoneName; }

    public boolean isReservable() { return reservable == null || reservable; }
    public void setReservable(Boolean reservable) { this.reservable = reservable; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) {
        this.estado = estado;
        if ("LIBRE".equals(estado)) openedByWaiterId = null;
    }

    public String getQrToken() { return qrToken; }
    public void setQrToken(String qrToken) { this.qrToken = qrToken; }

    public boolean isQrEnabled() { return qrEnabled == null || qrEnabled; }
    public void setQrEnabled(Boolean qrEnabled) { this.qrEnabled = qrEnabled; }
}
