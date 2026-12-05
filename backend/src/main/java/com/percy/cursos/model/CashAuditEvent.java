package com.percy.cursos.model;

import java.math.BigDecimal;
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

@Entity
@Table(name = "cash_audit_events")
public class CashAuditEvent {
    public enum Type { SHIFT_OPENED, OPENING_DIFFERENCE, OPENING_OVERRIDE, WAITER_SHIFT_OPENED, FLOAT_GIVEN, WAITER_SHIFT_CLOSED, WAITER_HANDOVER, FORCE_CLOSE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private Type eventType;

    @ManyToOne
    @JoinColumn(name = "actor_id")
    private Usuario actor;

    @ManyToOne
    @JoinColumn(name = "target_user_id")
    private Usuario targetUser;

    @ManyToOne
    @JoinColumn(name = "cash_register_id")
    private CashRegister cashRegister;

    private Integer shiftId;

    private Integer waiterShiftId;

    @Column(precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(length = 300)
    private String detail;

    private LocalDateTime createdAt;

    protected CashAuditEvent() {}

    public CashAuditEvent(Type eventType, Usuario actor, Usuario targetUser, TurnoCaja shift,
            BigDecimal amount, String detail) {
        this(eventType, actor, targetUser, amount, detail);
        this.cashRegister = shift.getCashRegister();
        this.shiftId = shift.getId();
    }

    public CashAuditEvent(Type eventType, Usuario actor, WaiterShift shift, BigDecimal amount) {
        this(eventType, actor, shift.getWaiter(), amount, null);
        this.waiterShiftId = shift.getId();
    }

    public static CashAuditEvent waiterMovement(Type type, Usuario actor, WaiterShift waiterShift,
            TurnoCaja cashierShift, BigDecimal amount, String detail) {
        CashAuditEvent event = new CashAuditEvent(type, actor, waiterShift.getWaiter(), amount, detail);
        event.waiterShiftId = waiterShift.getId();
        if (cashierShift != null) {
            event.cashRegister = cashierShift.getCashRegister();
            event.shiftId = cashierShift.getId();
        }
        return event;
    }

    private CashAuditEvent(Type eventType, Usuario actor, Usuario targetUser, BigDecimal amount, String detail) {
        this.eventType = eventType;
        this.actor = actor;
        this.targetUser = targetUser;
        this.amount = amount;
        this.detail = detail;
        this.createdAt = LocalDateTime.now();
    }
}
