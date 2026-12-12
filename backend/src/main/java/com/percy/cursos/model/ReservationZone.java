package com.percy.cursos.model;

import java.math.BigDecimal;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Zona o salón del bar/club disponible para reservas (ej. Salón Principal, Catedral, Terraza, VIP).
 */
@Entity
@Table(name = "reservation_zones")
public class ReservationZone {

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'NONE'")
    @Column(name = "payment_mode", length = 24, nullable = false)
    private PaymentMode paymentMode = PaymentMode.NONE;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'FIXED'")
    @Column(name = "deposit_type", length = 24, nullable = false)
    private DepositType depositType = DepositType.FIXED;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "deposit_value", precision = 10, scale = 2, nullable = false)
    private BigDecimal depositValue = BigDecimal.ZERO;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "table_price", precision = 10, scale = 2, nullable = false)
    private BigDecimal tablePrice = BigDecimal.ZERO;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'CONSUMABLE'")
    @Column(name = "payment_kind", length = 24, nullable = false)
    private PaymentKind paymentKind = PaymentKind.CONSUMABLE;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String name;

    @Column(length = 16)
    private String icon = "🍸";

    @Column(length = 160)
    private String description;

    @Column(name = "min_consumption", nullable = false, precision = 10, scale = 2)
    private BigDecimal minConsumption = BigDecimal.ZERO;

    @Column(name = "requires_approval", nullable = false)
    private boolean requiresApproval = false;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;

    /** Importe por reserva. La política queda congelada al crear la retención. */
    public BigDecimal checkoutAmount() {
        if (paymentMode == PaymentMode.NONE) return BigDecimal.ZERO;
        if (tablePrice.signum() <= 0) {
            throw new com.percy.cursos.exception.BadRequestException("Indica un precio de mesa mayor a cero.");
        }
        if (paymentMode == PaymentMode.FULL) return tablePrice;
        BigDecimal amount = depositType == DepositType.PERCENT
                ? tablePrice.multiply(depositValue).movePointLeft(2).setScale(2, java.math.RoundingMode.HALF_UP)
                : depositValue;
        if (amount.signum() <= 0 || amount.compareTo(tablePrice) > 0
                || (depositType == DepositType.PERCENT && depositValue.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new com.percy.cursos.exception.BadRequestException("El adelanto debe estar entre S/ 0.01 y el precio de mesa.");
        }
        return amount;
    }

    @PrePersist
    public void prePersist() {
        if (this.icon == null || this.icon.isBlank()) {
            this.icon = "🍸";
        }
        if (this.minConsumption == null) {
            this.minConsumption = BigDecimal.ZERO;
        }
        if (this.displayOrder == null) {
            this.displayOrder = 0;
        }
    }

    public ReservationZone() {}

    public ReservationZone(String name, String icon, String description, BigDecimal minConsumption,
            boolean requiresApproval, int displayOrder) {
        this.name = name;
        this.icon = icon;
        this.description = description;
        this.minConsumption = minConsumption != null ? minConsumption : BigDecimal.ZERO;
        this.requiresApproval = requiresApproval;
        this.active = true;
        this.displayOrder = displayOrder;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public BigDecimal getMinConsumption() { return minConsumption; }
    public void setMinConsumption(BigDecimal minConsumption) { this.minConsumption = minConsumption; }

    public boolean isRequiresApproval() { return requiresApproval; }
    public void setRequiresApproval(boolean requiresApproval) { this.requiresApproval = requiresApproval; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Integer getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(Integer displayOrder) { this.displayOrder = displayOrder; }

    public PaymentMode getPaymentMode() { return paymentMode; }
    public void setPaymentMode(PaymentMode paymentMode) { this.paymentMode = paymentMode; }

    public DepositType getDepositType() { return depositType; }
    public void setDepositType(DepositType depositType) { this.depositType = depositType; }

    public BigDecimal getDepositValue() { return depositValue; }
    public void setDepositValue(BigDecimal depositValue) { this.depositValue = depositValue; }

    public BigDecimal getTablePrice() { return tablePrice; }
    public void setTablePrice(BigDecimal tablePrice) { this.tablePrice = tablePrice; }

    public PaymentKind getPaymentKind() { return paymentKind; }
    public void setPaymentKind(PaymentKind paymentKind) { this.paymentKind = paymentKind; }
}
