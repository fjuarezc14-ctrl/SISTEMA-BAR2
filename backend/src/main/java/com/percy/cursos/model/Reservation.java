package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Reserva web sin intermediación de WhatsApp, con lista nominal de invitados
 * y pase QR verificable en el control de puerta.
 */
@Entity
@Table(name = "reservations")
public class Reservation {

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "amount_due", precision = 10, scale = 2, nullable = false)
    private BigDecimal amountDue = BigDecimal.ZERO;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "amount_paid", precision = 10, scale = 2, nullable = false)
    private BigDecimal amountPaid = BigDecimal.ZERO;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "checkout_amount", precision = 10, scale = 2, nullable = false)
    private BigDecimal checkoutAmount = BigDecimal.ZERO;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "credit_used", precision = 10, scale = 2, nullable = false)
    private BigDecimal creditUsed = BigDecimal.ZERO;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "payment_kind", length = 24)
    private PaymentKind paymentKind;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @org.hibernate.annotations.ColumnDefault("'NONE'")
    @Column(name = "payment_status", length = 24, nullable = false)
    private ReservationPaymentStatus paymentStatus = ReservationPaymentStatus.NONE;

    @Column(name = "payment_reference", length = 80)
    private String paymentReference;

    @Column(name = "payment_id", length = 100)
    private String paymentId;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "payment_expires_at")
    private LocalDateTime paymentExpiresAt;

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "refund_deadline_hours", nullable = false)
    private Integer refundDeadlineHours = 0;

    @Column(name = "receipt_path", length = 60)
    private String receiptPath;

    @Column(name = "receipt_uploaded_at")
    private LocalDateTime receiptUploadedAt;

    @Column(name = "payment_channel", length = 12)
    private String paymentChannel;

    @Column(name = "payment_rejection", length = 160)
    private String paymentRejection;

    @Column(name = "reviewed_by", length = 100)
    private String reviewedBy;

    @Column(name = "refund_operation", length = 100)
    private String refundOperation;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "reservation_code", unique = true, nullable = false, length = 20)
    private String reservationCode;

    @Column(name = "qr_token", unique = true, nullable = false, length = 64)
    private String qrToken;

    @Column(name = "contact_name", nullable = false, length = 100)
    private String contactName;

    @Column(name = "contact_phone", nullable = false, length = 25)
    private String contactPhone;

    @Column(name = "reservation_date_time", nullable = false)
    private LocalDateTime reservationDateTime;

    @Column(name = "party_size", nullable = false)
    private Integer partySize;

    @ManyToOne
    @JoinColumn(name = "mesa_id")
    private Mesa mesa;

    /** Mesas asignadas a la reserva (permite combinaciones como Mesa 02 + Mesa 04). */
    @ManyToMany
    @JoinTable(
            name = "reservation_tables",
            joinColumns = @JoinColumn(name = "reservation_id"),
            inverseJoinColumns = @JoinColumn(name = "mesa_id"))
    private List<Mesa> assignedTables = new ArrayList<>();

    @Column(name = "zone_preference", length = 50)
    private String zonePreference;

    @Column(length = 50)
    private String occasion;

    @Column(name = "min_consumption", precision = 10, scale = 2)
    private BigDecimal minConsumption;

    @Column(name = "cover_price_per_person", precision = 10, scale = 2)
    private BigDecimal coverPricePerPerson;

    @Column(length = 200)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private ReservationStatus status = ReservationStatus.CONFIRMED;

    @Column(name = "grace_minutes", nullable = false)
    private Integer graceMinutes = 30;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReservationGuest> guests = new ArrayList<>();

    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
        if (this.qrToken == null || this.qrToken.isBlank()) {
            this.qrToken = UUID.randomUUID().toString();
        }
        if (this.reservationCode == null || this.reservationCode.isBlank()) {
            this.reservationCode = "RES-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        }
        if (this.graceMinutes == null) {
            this.graceMinutes = 30;
        }
        if (this.status == null) {
            this.status = ReservationStatus.CONFIRMED;
        }
    }

    public Reservation() {}

    public void addGuest(ReservationGuest guest) {
        guests.add(guest);
        guest.setReservation(this);
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getReservationCode() { return reservationCode; }
    public void setReservationCode(String reservationCode) { this.reservationCode = reservationCode; }

    public String getQrToken() { return qrToken; }
    public void setQrToken(String qrToken) { this.qrToken = qrToken; }

    public String getContactName() { return contactName; }
    public void setContactName(String contactName) { this.contactName = contactName; }

    public String getContactPhone() { return contactPhone; }
    public void setContactPhone(String contactPhone) { this.contactPhone = contactPhone; }

    public LocalDateTime getReservationDateTime() { return reservationDateTime; }
    public void setReservationDateTime(LocalDateTime reservationDateTime) { this.reservationDateTime = reservationDateTime; }

    public Integer getPartySize() { return partySize; }
    public void setPartySize(Integer partySize) { this.partySize = partySize; }

    public Mesa getMesa() { return mesa; }
    public void setMesa(Mesa mesa) { this.mesa = mesa; }

    public List<Mesa> getAssignedTables() { return assignedTables; }
    public void setAssignedTables(List<Mesa> assignedTables) {
        this.assignedTables = assignedTables != null ? new ArrayList<>(assignedTables) : new ArrayList<>();
        this.mesa = this.assignedTables.isEmpty() ? null : this.assignedTables.get(0);
    }

    /** Devuelve todas las mesas asociadas sin duplicados (retrocompatible con reservas de 1 sola mesa). */
    public List<Mesa> getEffectiveTables() {
        if (assignedTables != null && !assignedTables.isEmpty()) {
            return assignedTables;
        }
        return mesa != null ? List.of(mesa) : List.of();
    }

    public String getZonePreference() { return zonePreference; }
    public void setZonePreference(String zonePreference) { this.zonePreference = zonePreference; }

    public String getOccasion() { return occasion; }
    public void setOccasion(String occasion) { this.occasion = occasion; }

    public BigDecimal getMinConsumption() { return minConsumption; }
    public void setMinConsumption(BigDecimal minConsumption) { this.minConsumption = minConsumption; }

    public BigDecimal getCoverPricePerPerson() { return coverPricePerPerson; }
    public void setCoverPricePerPerson(BigDecimal coverPricePerPerson) { this.coverPricePerPerson = coverPricePerPerson; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public ReservationStatus getStatus() { return status; }
    public void setStatus(ReservationStatus status) { this.status = status; }

    public Integer getGraceMinutes() { return graceMinutes; }
    public void setGraceMinutes(Integer graceMinutes) { this.graceMinutes = graceMinutes; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public List<ReservationGuest> getGuests() { return guests; }
    public void setGuests(List<ReservationGuest> guests) { this.guests = guests; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public BigDecimal getAmountDue() { return amountDue; }
    public void setAmountDue(BigDecimal amountDue) { this.amountDue = amountDue; }

    public BigDecimal getAmountPaid() { return amountPaid; }
    public void setAmountPaid(BigDecimal amountPaid) { this.amountPaid = amountPaid; }

    public BigDecimal getCheckoutAmount() { return checkoutAmount; }
    public void setCheckoutAmount(BigDecimal checkoutAmount) { this.checkoutAmount = checkoutAmount; }

    public BigDecimal getCreditUsed() { return creditUsed; }
    public void setCreditUsed(BigDecimal creditUsed) { this.creditUsed = creditUsed; }

    public PaymentKind getPaymentKind() { return paymentKind; }
    public void setPaymentKind(PaymentKind paymentKind) { this.paymentKind = paymentKind; }

    public ReservationPaymentStatus getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(ReservationPaymentStatus paymentStatus) { this.paymentStatus = paymentStatus; }

    public String getPaymentReference() { return paymentReference; }
    public void setPaymentReference(String paymentReference) { this.paymentReference = paymentReference; }

    public String getPaymentId() { return paymentId; }
    public void setPaymentId(String paymentId) { this.paymentId = paymentId; }

    public LocalDateTime getPaidAt() { return paidAt; }
    public void setPaidAt(LocalDateTime paidAt) { this.paidAt = paidAt; }

    public LocalDateTime getPaymentExpiresAt() { return paymentExpiresAt; }
    public void setPaymentExpiresAt(LocalDateTime paymentExpiresAt) { this.paymentExpiresAt = paymentExpiresAt; }

    public Integer getRefundDeadlineHours() { return refundDeadlineHours; }
    public void setRefundDeadlineHours(Integer refundDeadlineHours) { this.refundDeadlineHours = refundDeadlineHours; }

    public String getReceiptPath() { return receiptPath; }
    public void setReceiptPath(String receiptPath) { this.receiptPath = receiptPath; }

    public LocalDateTime getReceiptUploadedAt() { return receiptUploadedAt; }
    public void setReceiptUploadedAt(LocalDateTime receiptUploadedAt) { this.receiptUploadedAt = receiptUploadedAt; }

    public String getPaymentChannel() { return paymentChannel; }
    public void setPaymentChannel(String paymentChannel) { this.paymentChannel = paymentChannel; }

    public String getPaymentRejection() { return paymentRejection; }
    public void setPaymentRejection(String paymentRejection) { this.paymentRejection = paymentRejection; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public String getRefundOperation() { return refundOperation; }
    public void setRefundOperation(String refundOperation) { this.refundOperation = refundOperation; }
}
