package com.percy.cursos.model;

import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Tarifa o localidad de entrada para un evento (ej. General, VIP, Preventa, Cortesía).
 */
@Entity
@Table(name = "ticket_tiers")
public class TicketTier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private BarEvent event;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Column(name = "total_quota", nullable = false)
    private Integer totalQuota;

    @Column(name = "sold_count", nullable = false)
    private Integer soldCount = 0;

    @Column(nullable = false)
    private boolean active = true;

    @JsonIgnore
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    public TicketTier() {}

    public TicketTier(String name, BigDecimal price, Integer totalQuota) {
        this.name = name;
        this.price = price;
        this.totalQuota = totalQuota;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public BarEvent getEvent() { return event; }
    public void setEvent(BarEvent event) { this.event = event; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }

    public Integer getTotalQuota() { return totalQuota; }
    public void setTotalQuota(Integer totalQuota) { this.totalQuota = totalQuota; }

    public Integer getSoldCount() { return soldCount; }
    public void setSoldCount(Integer soldCount) { this.soldCount = soldCount; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
