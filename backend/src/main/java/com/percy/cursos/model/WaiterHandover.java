package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "waiter_handovers")
public class WaiterHandover {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne
    @JoinColumn(name = "waiter_shift_id", nullable = false, unique = true)
    private WaiterShift waiterShift;

    @ManyToOne
    @JoinColumn(name = "received_by_id", nullable = false)
    private Usuario receivedBy;

    @ManyToOne
    @JoinColumn(name = "cashier_shift_id", nullable = false)
    private TurnoCaja cashierShift;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal expectedCash;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal countedCash;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal difference;

    @Column(length = 200)
    private String note;

    private LocalDateTime createdAt;

    public Integer getId() { return id; }
    public WaiterShift getWaiterShift() { return waiterShift; }
    public Usuario getReceivedBy() { return receivedBy; }
    public TurnoCaja getCashierShift() { return cashierShift; }
    public BigDecimal getCountedCash() { return countedCash; }
    public BigDecimal getDifference() { return difference; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    protected WaiterHandover() {}

    public WaiterHandover(WaiterShift waiterShift, Usuario receivedBy, TurnoCaja cashierShift, String note) {
        this.waiterShift = waiterShift;
        this.receivedBy = receivedBy;
        this.cashierShift = cashierShift;
        this.expectedCash = waiterShift.availableCash();
        this.countedCash = waiterShift.getCountedCash();
        this.difference = waiterShift.getDifference();
        this.note = note;
        this.createdAt = LocalDateTime.now();
    }
}
