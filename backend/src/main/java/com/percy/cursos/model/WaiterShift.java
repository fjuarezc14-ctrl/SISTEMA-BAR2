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
import jakarta.persistence.Version;

@Entity
@Table(name = "waiter_shifts")
public class WaiterShift {
    public enum Status { OPEN, PENDING_HANDOVER, HANDED_OVER, FORCE_CLOSED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "waiter_id")
    private Usuario waiter;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Status status = Status.OPEN;

    private LocalDateTime openedAt = LocalDateTime.now();
    private LocalDateTime closedAt;

    @Column(precision = 10, scale = 2)
    private BigDecimal openingFloat = BigDecimal.ZERO;

    @ManyToOne
    @JoinColumn(name = "float_given_by_id")
    private Usuario floatGivenBy;

    @Column(precision = 12, scale = 2)
    private BigDecimal cashCollectedTotal = BigDecimal.ZERO;

    @Column(precision = 12, scale = 2)
    private BigDecimal changeGivenTotal = BigDecimal.ZERO;

    @Column(precision = 10, scale = 2)
    private BigDecimal countedCash;

    @Column(precision = 12, scale = 2)
    private BigDecimal difference;

    @Column(columnDefinition = "TEXT")
    private String openingDenominations;

    @Column(columnDefinition = "TEXT")
    private String closingDenominations;

    @Version
    private Long version;

    protected WaiterShift() {}

    public WaiterShift(Usuario waiter, String openingDenominations) {
        this.waiter = waiter;
        this.openingDenominations = openingDenominations;
    }

    public void giveFloat(Usuario cashier, BigDecimal amount, String denominations) {
        floatGivenBy = cashier;
        openingFloat = amount;
        openingDenominations = denominations;
    }

    public void recordCollection(BigDecimal received, BigDecimal change) {
        cashCollectedTotal = cashCollectedTotal.add(received);
        changeGivenTotal = changeGivenTotal.add(change);
    }

    public BigDecimal availableCash() {
        return openingFloat.add(cashCollectedTotal).subtract(changeGivenTotal);
    }

    public void close(BigDecimal countedCash, String denominations) {
        this.countedCash = countedCash;
        this.closingDenominations = denominations;
        this.difference = countedCash.subtract(availableCash());
        this.closedAt = LocalDateTime.now();
        this.status = Status.PENDING_HANDOVER;
    }

    public void receive() {
        status = Status.HANDED_OVER;
    }

    public void forceClose() {
        closedAt = LocalDateTime.now();
        status = Status.FORCE_CLOSED;
    }

    public Integer getId() { return id; }
    public Usuario getWaiter() { return waiter; }
    public Status getStatus() { return status; }
    public LocalDateTime getOpenedAt() { return openedAt; }
    public LocalDateTime getClosedAt() { return closedAt; }
    public BigDecimal getOpeningFloat() { return openingFloat; }
    public Usuario getFloatGivenBy() { return floatGivenBy; }
    public BigDecimal getCashCollectedTotal() { return cashCollectedTotal; }
    public BigDecimal getChangeGivenTotal() { return changeGivenTotal; }
    public BigDecimal getCountedCash() { return countedCash; }
    public BigDecimal getDifference() { return difference; }
}
