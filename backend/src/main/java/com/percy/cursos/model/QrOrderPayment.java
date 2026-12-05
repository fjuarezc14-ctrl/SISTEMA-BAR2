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
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Registro de pago asociado a una orden QR (digital con captura, efectivo o mixto).
 * Garantiza trazabilidad antifraude por código de operación y liquidación en caja.
 */
@Entity
@Table(name = "qr_order_payments")
public class QrOrderPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(optional = false)
    @JoinColumn(name = "pedido_id", nullable = false, unique = true)
    private Pedido pedido;

    @ManyToOne(optional = false)
    @JoinColumn(name = "table_session_id", nullable = false)
    private TableSession tableSession;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_mode", nullable = false, length = 15)
    private QrPaymentMode paymentMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "digital_channel", length = 15)
    private DigitalPaymentChannel digitalChannel;

    @Column(name = "digital_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal digitalAmount = BigDecimal.ZERO;

    @Column(name = "cash_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal cashAmount = BigDecimal.ZERO;

    @Column(name = "cash_received", precision = 10, scale = 2)
    private BigDecimal cashReceived;

    @Column(name = "payer_name", length = 100)
    private String payerName;

    @Column(name = "operation_code", length = 60)
    private String operationCode;

    @Column(name = "receipt_image_path", length = 255)
    private String receiptImagePath;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private QrPaymentStatus status;

    @ManyToOne
    @JoinColumn(name = "collected_by_id")
    private Usuario collectedBy;

    @Column(name = "collected_at")
    private LocalDateTime collectedAt;

    @ManyToOne
    @JoinColumn(name = "verified_by_id")
    private Usuario verifiedBy;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @ManyToOne
    @JoinColumn(name = "settled_by_id")
    private Usuario settledBy;

    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @ManyToOne
    @JoinColumn(name = "settled_turno_caja_id")
    private TurnoCaja settledTurnoCaja;

    @ManyToOne
    @JoinColumn(name = "waiter_shift_id")
    private WaiterShift waiterShift;

    @ManyToOne
    @JoinColumn(name = "handover_id")
    private WaiterHandover handover;

    public void setHandover(WaiterHandover handover) { this.handover = handover; }

    public WaiterShift getWaiterShift() { return waiterShift; }
    public void setWaiterShift(WaiterShift waiterShift) { this.waiterShift = waiterShift; }

    @Column(name = "rejection_reason", length = 200)
    private String rejectionReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
        if (this.digitalAmount == null) {
            this.digitalAmount = BigDecimal.ZERO;
        }
        if (this.cashAmount == null) {
            this.cashAmount = BigDecimal.ZERO;
        }
    }

    public QrOrderPayment() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Pedido getPedido() { return pedido; }
    public void setPedido(Pedido pedido) { this.pedido = pedido; }

    public TableSession getTableSession() { return tableSession; }
    public void setTableSession(TableSession tableSession) { this.tableSession = tableSession; }

    public QrPaymentMode getPaymentMode() { return paymentMode; }
    public void setPaymentMode(QrPaymentMode paymentMode) { this.paymentMode = paymentMode; }

    public DigitalPaymentChannel getDigitalChannel() { return digitalChannel; }
    public void setDigitalChannel(DigitalPaymentChannel digitalChannel) { this.digitalChannel = digitalChannel; }

    public BigDecimal getDigitalAmount() { return digitalAmount; }
    public void setDigitalAmount(BigDecimal digitalAmount) { this.digitalAmount = digitalAmount; }

    public BigDecimal getCashAmount() { return cashAmount; }
    public void setCashAmount(BigDecimal cashAmount) { this.cashAmount = cashAmount; }

    public BigDecimal getCashReceived() { return cashReceived; }
    public void setCashReceived(BigDecimal cashReceived) { this.cashReceived = cashReceived; }

    public String getPayerName() { return payerName; }
    public void setPayerName(String payerName) { this.payerName = payerName; }

    public String getOperationCode() { return operationCode; }
    public void setOperationCode(String operationCode) { this.operationCode = operationCode; }

    public String getReceiptImagePath() { return receiptImagePath; }
    public void setReceiptImagePath(String receiptImagePath) { this.receiptImagePath = receiptImagePath; }

    public QrPaymentStatus getStatus() { return status; }
    public void setStatus(QrPaymentStatus status) { this.status = status; }

    public Usuario getCollectedBy() { return collectedBy; }
    public void setCollectedBy(Usuario collectedBy) { this.collectedBy = collectedBy; }

    public LocalDateTime getCollectedAt() { return collectedAt; }
    public void setCollectedAt(LocalDateTime collectedAt) { this.collectedAt = collectedAt; }

    public Usuario getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(Usuario verifiedBy) { this.verifiedBy = verifiedBy; }

    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(LocalDateTime verifiedAt) { this.verifiedAt = verifiedAt; }

    public Usuario getSettledBy() { return settledBy; }
    public void setSettledBy(Usuario settledBy) { this.settledBy = settledBy; }

    public LocalDateTime getSettledAt() { return settledAt; }
    public void setSettledAt(LocalDateTime settledAt) { this.settledAt = settledAt; }

    public TurnoCaja getSettledTurnoCaja() { return settledTurnoCaja; }
    public void setSettledTurnoCaja(TurnoCaja settledTurnoCaja) { this.settledTurnoCaja = settledTurnoCaja; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
