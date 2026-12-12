package com.percy.cursos.model;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/**
 * Configuración oficial de cobro digital del bar (Yape / Plin): titular, teléfono e imagen del QR.
 * Existe una única fila por canal; el kiosco público solo muestra los canales habilitados.
 */
@Entity
@Table(name = "payment_method_settings")
public class PaymentMethodSetting {

    @org.hibernate.annotations.ColumnDefault("false")
    @Column(name = "reservations_enabled", nullable = false)
    private boolean reservationsEnabled;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, length = 10)
    private DigitalPaymentChannel channel;

    @Column(name = "holder_name", length = 80)
    private String holderName;

    @Column(name = "phone_number", length = 15)
    private String phoneNumber;

    // Nombre del archivo generado por FileStorageService (área PAYMENT_QR); nunca una ruta absoluta
    @Column(name = "qr_image_path", length = 60)
    private String qrImagePath;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    public PaymentMethodSetting() {}

    public PaymentMethodSetting(DigitalPaymentChannel channel) {
        this.channel = channel;
        this.enabled = false;
    }

    /** Un canal solo puede habilitarse si tiene titular, teléfono y QR cargados. */
    public boolean isComplete() {
        return holderName != null && !holderName.isBlank()
                && phoneNumber != null && !phoneNumber.isBlank()
                && qrImagePath != null && !qrImagePath.isBlank();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public DigitalPaymentChannel getChannel() { return channel; }
    public void setChannel(DigitalPaymentChannel channel) { this.channel = channel; }

    public String getHolderName() { return holderName; }
    public void setHolderName(String holderName) { this.holderName = holderName; }

    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }

    public String getQrImagePath() { return qrImagePath; }
    public void setQrImagePath(String qrImagePath) { this.qrImagePath = qrImagePath; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public boolean getReservationsEnabled() { return reservationsEnabled; }
    public void setReservationsEnabled(boolean reservationsEnabled) { this.reservationsEnabled = reservationsEnabled; }
}
