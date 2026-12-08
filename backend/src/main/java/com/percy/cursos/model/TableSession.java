package com.percy.cursos.model;

import java.time.LocalDateTime;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Sesión de atención en mesa física: agrupa todas las rondas de un grupo
 * bajo un único mozo asignado y evita colisiones mediante bloqueo optimista (@Version).
 */
@Entity
@Table(name = "table_sessions")
public class TableSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "mesa_id", nullable = false)
    private Mesa mesa;

    // Nulo mientras está en la bolsa general esperando al primer mozo que reclame la mesa
    @ManyToOne
    @JoinColumn(name = "assigned_waiter_id")
    private Usuario assignedWaiter;

    @ManyToOne
    @JoinColumn(name = "reservation_id", nullable = true)
    private Reservation reservation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private TableSessionStatus status = TableSessionStatus.WAITING_WAITER;

    @Column(name = "opened_at", nullable = false)
    private LocalDateTime openedAt;

    @Column(name = "claimed_at")
    private LocalDateTime claimedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "session_token", length = 64, unique = true)
    private String sessionToken;

    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.openedAt == null) {
            this.openedAt = LocalDateTime.now();
        }
        if (this.status == null) {
            this.status = TableSessionStatus.WAITING_WAITER;
        }
        if (this.sessionToken == null || this.sessionToken.isBlank()) {
            this.sessionToken = UUID.randomUUID().toString();
        }
    }

    public TableSession() {}

    public TableSession(Mesa mesa, Usuario assignedWaiter, TableSessionStatus status) {
        this.mesa = mesa;
        this.assignedWaiter = assignedWaiter;
        this.status = status != null ? status : TableSessionStatus.WAITING_WAITER;
        this.openedAt = LocalDateTime.now();
        this.sessionToken = UUID.randomUUID().toString();
        if (assignedWaiter != null) {
            this.claimedAt = this.openedAt;
        }
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Mesa getMesa() { return mesa; }
    public void setMesa(Mesa mesa) { this.mesa = mesa; }

    public Usuario getAssignedWaiter() { return assignedWaiter; }
    public void setAssignedWaiter(Usuario assignedWaiter) { this.assignedWaiter = assignedWaiter; }

    @JsonIgnore
    public Reservation getReservation() { return reservation; }
    public void setReservation(Reservation reservation) { this.reservation = reservation; }

    public TableSessionStatus getStatus() { return status; }
    public void setStatus(TableSessionStatus status) { this.status = status; }

    public LocalDateTime getOpenedAt() { return openedAt; }
    public void setOpenedAt(LocalDateTime openedAt) { this.openedAt = openedAt; }

    public LocalDateTime getClaimedAt() { return claimedAt; }
    public void setClaimedAt(LocalDateTime claimedAt) { this.claimedAt = claimedAt; }

    public LocalDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }

    public String getSessionToken() { return sessionToken; }
    public void setSessionToken(String sessionToken) { this.sessionToken = sessionToken; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
