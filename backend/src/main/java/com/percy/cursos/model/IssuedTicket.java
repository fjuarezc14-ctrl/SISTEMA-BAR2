package com.percy.cursos.model;

import java.time.LocalDateTime;
import java.util.UUID;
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
 * Entrada individual con QR único y control atómico antifraude al escanear en puerta.
 */
@Entity
@Table(name = "issued_tickets")
public class IssuedTicket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "tier_id", nullable = false)
    private TicketTier tier;

    // Nulo únicamente en cortesías (precio 0) autorizadas por Administración
    @ManyToOne
    @JoinColumn(name = "venta_id")
    private Venta venta;

    @Column(name = "ticket_code", unique = true, nullable = false, length = 24)
    private String ticketCode;

    @Column(name = "qr_token", unique = true, nullable = false, length = 64)
    private String qrToken;

    @Column(name = "attendee_name", length = 100)
    private String attendeeName;

    @Column(name = "attendee_dni", length = 15)
    private String attendeeDni;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IssuedTicketStatus status = IssuedTicketStatus.VALID;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @ManyToOne
    @JoinColumn(name = "scanned_by_id")
    private Usuario scannedBy;

    @Version
    private Long version;

    @PrePersist
    public void prePersist() {
        if (this.issuedAt == null) {
            this.issuedAt = LocalDateTime.now();
        }
        if (this.qrToken == null || this.qrToken.isBlank()) {
            this.qrToken = UUID.randomUUID().toString();
        }
        if (this.ticketCode == null || this.ticketCode.isBlank()) {
            this.ticketCode = "ENT-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        }
        if (this.status == null) {
            this.status = IssuedTicketStatus.VALID;
        }
    }

    public IssuedTicket() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public TicketTier getTier() { return tier; }
    public void setTier(TicketTier tier) { this.tier = tier; }

    public Venta getVenta() { return venta; }
    public void setVenta(Venta venta) { this.venta = venta; }

    public String getTicketCode() { return ticketCode; }
    public void setTicketCode(String ticketCode) { this.ticketCode = ticketCode; }

    public String getQrToken() { return qrToken; }
    public void setQrToken(String qrToken) { this.qrToken = qrToken; }

    public String getAttendeeName() { return attendeeName; }
    public void setAttendeeName(String attendeeName) { this.attendeeName = attendeeName; }

    public String getAttendeeDni() { return attendeeDni; }
    public void setAttendeeDni(String attendeeDni) { this.attendeeDni = attendeeDni; }

    public IssuedTicketStatus getStatus() { return status; }
    public void setStatus(IssuedTicketStatus status) { this.status = status; }

    public LocalDateTime getIssuedAt() { return issuedAt; }
    public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }

    public LocalDateTime getUsedAt() { return usedAt; }
    public void setUsedAt(LocalDateTime usedAt) { this.usedAt = usedAt; }

    public Usuario getScannedBy() { return scannedBy; }
    public void setScannedBy(Usuario scannedBy) { this.scannedBy = scannedBy; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
