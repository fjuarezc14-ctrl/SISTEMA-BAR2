package com.percy.cursos.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Contador atómico de correlativos fiscales por serie (B001, F001, T001).
 * Garantiza numeración única y estrictamente creciente bajo cobros concurrentes en Multicaja.
 */
@Entity
@Table(name = "receipt_series_counters")
public class ReceiptSeriesCounter {

    @Id
    @Column(name = "serie", length = 4, nullable = false)
    private String serie;

    @Column(name = "last_number", nullable = false)
    private Integer lastNumber = 0;

    @Version
    private Long version;

    public ReceiptSeriesCounter() {}

    public ReceiptSeriesCounter(String serie, Integer lastNumber) {
        this.serie = serie;
        this.lastNumber = lastNumber != null ? lastNumber : 0;
    }

    public String getSerie() { return serie; }
    public void setSerie(String serie) { this.serie = serie; }

    public Integer getLastNumber() { return lastNumber; }
    public void setLastNumber(Integer lastNumber) { this.lastNumber = lastNumber; }

    public Long getVersion() { return version; }
}
