package com.percy.cursos.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Registro persistente de auditoría para overrides administrativos en el módulo Puerta.
 */
@Entity
@Table(name = "door_audit_events")
public class DoorAuditEvent {

    public enum Type {
        DOOR_OVERRIDE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Type eventType;

    @ManyToOne(optional = false)
    @JoinColumn(name = "operator_id", nullable = false)
    private Usuario operator;

    @Column(nullable = false, length = 40)
    private String action;

    private Integer reservationId;

    @Column(nullable = false, length = 160)
    private String reason;

    private LocalDate serviceDate;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    protected DoorAuditEvent() {}

    public DoorAuditEvent(Type eventType, Usuario operator, String action,
            Integer reservationId, String reason, LocalDate serviceDate) {
        this.eventType = eventType;
        this.operator = operator;
        this.action = action;
        this.reservationId = reservationId;
        this.reason = reason;
        this.serviceDate = serviceDate;
        this.createdAt = LocalDateTime.now();
    }

    public Integer getId() {
        return id;
    }

    public Type getEventType() {
        return eventType;
    }

    public Usuario getOperator() {
        return operator;
    }

    public String getAction() {
        return action;
    }

    public Integer getReservationId() {
        return reservationId;
    }

    public String getReason() {
        return reason;
    }

    public LocalDate getServiceDate() {
        return serviceDate;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
