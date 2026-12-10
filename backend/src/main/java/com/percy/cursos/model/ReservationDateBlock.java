package com.percy.cursos.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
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
 * Cierre o bloqueo de reservas para una fecha específica (todo el local o una zona puntual).
 */
@Entity
@Table(name = "reservation_date_blocks")
public class ReservationDateBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "block_date", nullable = false)
    private LocalDate blockDate;

    /** Si es null, bloquea todo el local en esa fecha. */
    @ManyToOne
    @JoinColumn(name = "zone_id")
    private ReservationZone zone;

    @Column(nullable = false, length = 160)
    private String reason;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
    }

    public ReservationDateBlock() {}

    public ReservationDateBlock(LocalDate blockDate, ReservationZone zone, String reason) {
        this.blockDate = blockDate;
        this.zone = zone;
        this.reason = reason;
        this.active = true;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public LocalDate getBlockDate() { return blockDate; }
    public void setBlockDate(LocalDate blockDate) { this.blockDate = blockDate; }

    public ReservationZone getZone() { return zone; }
    public void setZone(ReservationZone zone) { this.zone = zone; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
