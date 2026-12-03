package com.percy.cursos.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Invitado nominal de una reserva para control de ingreso individual en puerta.
 */
@Entity
@Table(name = "reservation_guests")
public class ReservationGuest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    @Column(name = "guest_name", nullable = false, length = 100)
    private String guestName;

    @Column(name = "document_number", length = 15)
    private String documentNumber;

    @Column(name = "is_host", nullable = false)
    private boolean isHost = false;

    @Column(name = "checked_in", nullable = false)
    private boolean checkedIn = false;

    @Column(name = "checked_in_at")
    private LocalDateTime checkedInAt;

    @ManyToOne
    @JoinColumn(name = "checked_in_by_id")
    private Usuario checkedInBy;

    public ReservationGuest() {}

    public ReservationGuest(String guestName, String documentNumber, boolean isHost) {
        this.guestName = guestName;
        this.documentNumber = documentNumber;
        this.isHost = isHost;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Reservation getReservation() { return reservation; }
    public void setReservation(Reservation reservation) { this.reservation = reservation; }

    public String getGuestName() { return guestName; }
    public void setGuestName(String guestName) { this.guestName = guestName; }

    public String getDocumentNumber() { return documentNumber; }
    public void setDocumentNumber(String documentNumber) { this.documentNumber = documentNumber; }

    public boolean isHost() { return isHost; }
    public void setHost(boolean isHost) { this.isHost = isHost; }

    public boolean isCheckedIn() { return checkedIn; }
    public void setCheckedIn(boolean checkedIn) { this.checkedIn = checkedIn; }

    public LocalDateTime getCheckedInAt() { return checkedInAt; }
    public void setCheckedInAt(LocalDateTime checkedInAt) { this.checkedInAt = checkedInAt; }

    public Usuario getCheckedInBy() { return checkedInBy; }
    public void setCheckedInBy(Usuario checkedInBy) { this.checkedInBy = checkedInBy; }
}
