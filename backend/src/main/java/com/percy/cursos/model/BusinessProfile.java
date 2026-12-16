package com.percy.cursos.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Datos comerciales del establecimiento usados en tickets, boletas y facturas (registro singleton id=1).
 */
@Entity
@Table(name = "business_profile")
public class BusinessProfile {

    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "business_name", nullable = false, length = 120)
    private String businessName = "TAITA DISCO";

    @Column(name = "ruc", nullable = false, length = 20)
    private String ruc = "20608912345";

    @Column(name = "address", nullable = false, length = 200)
    private String address = "Av. Principal 456 - Lima";

    @Column(name = "phone", length = 30)
    private String phone = "";

    @Column(name = "receipt_footer", nullable = false, length = 200)
    private String receiptFooter = "¡Gracias por tu visita a TAITA DISCO!";

    @Column(name = "waiter_personal_shift_enabled", nullable = false, columnDefinition = "boolean default false")
    private Boolean waiterPersonalShiftEnabled = false;

    @Column(name = "kitchen_enabled", nullable = false, columnDefinition = "boolean default false")
    private Boolean kitchenEnabled = false;

    public BusinessProfile() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getBusinessName() { return businessName; }
    public void setBusinessName(String businessName) { this.businessName = businessName; }

    public String getRuc() { return ruc; }
    public void setRuc(String ruc) { this.ruc = ruc; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getReceiptFooter() { return receiptFooter; }
    public void setReceiptFooter(String receiptFooter) { this.receiptFooter = receiptFooter; }

    public Boolean getWaiterPersonalShiftEnabled() { return Boolean.TRUE.equals(waiterPersonalShiftEnabled); }
    public void setWaiterPersonalShiftEnabled(Boolean waiterPersonalShiftEnabled) {
        this.waiterPersonalShiftEnabled = Boolean.TRUE.equals(waiterPersonalShiftEnabled);
    }

    public Boolean getKitchenEnabled() { return Boolean.TRUE.equals(kitchenEnabled); }
    public void setKitchenEnabled(Boolean kitchenEnabled) {
        this.kitchenEnabled = Boolean.TRUE.equals(kitchenEnabled);
    }
}
