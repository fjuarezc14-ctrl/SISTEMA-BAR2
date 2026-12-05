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
 * Bebida, cóctel o piqueo en venta con control de stock, precio en Soles y umbral de alerta configurable.
 */
@Entity
@Table(name = "productos")
public class Producto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "categoria_id", nullable = false)
    private Categoria categoria;

    @Column(nullable = false, length = 100)
    private String nombre;

    @Column(columnDefinition = "TEXT")
    private String descripcion;

    @Column(name = "imagen_url", length = 255)
    private String imagenUrl;

    @Column(name = "precio_venta", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioVenta;

    @Column(name = "costo_referencial", precision = 10, scale = 2)
    private BigDecimal costoReferencial;

    @Column(name = "stock_actual", nullable = false)
    private Integer stockActual = 0;

    @Column(name = "stock_minimo", nullable = false)
    private Integer stockMinimo = 5; // Umbral de alerta personalizable por el usuario

    @Column(nullable = false)
    private Boolean disponible = true;

    @Column(name = "requires_preparation", nullable = true)
    private Boolean requiresPreparation = true;

    @JsonIgnore
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    public Producto() {}

    public Producto(Categoria categoria, String nombre, BigDecimal precioVenta, BigDecimal costoReferencial, Integer stockActual, Integer stockMinimo) {
        this(categoria, nombre, precioVenta, costoReferencial, stockActual, stockMinimo, true);
    }

    public Producto(Categoria categoria, String nombre, BigDecimal precioVenta, BigDecimal costoReferencial,
            Integer stockActual, Integer stockMinimo, boolean requiresPreparation) {
        this.requiresPreparation = requiresPreparation;
        this.categoria = categoria;
        this.nombre = nombre;
        this.precioVenta = precioVenta;
        this.costoReferencial = costoReferencial;
        this.stockActual = (stockActual != null) ? stockActual : 0;
        this.stockMinimo = (stockMinimo != null) ? stockMinimo : 5;
        this.disponible = true;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Categoria getCategoria() { return categoria; }
    public void setCategoria(Categoria categoria) { this.categoria = categoria; }

    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }

    public String getDescripcion() { return descripcion; }
    public void setDescripcion(String descripcion) { this.descripcion = descripcion; }

    public String getImagenUrl() { return imagenUrl; }
    public void setImagenUrl(String imagenUrl) { this.imagenUrl = imagenUrl; }

    public BigDecimal getPrecioVenta() { return precioVenta; }
    public void setPrecioVenta(BigDecimal precioVenta) { this.precioVenta = precioVenta; }

    public BigDecimal getCostoReferencial() { return costoReferencial; }
    public void setCostoReferencial(BigDecimal costoReferencial) { this.costoReferencial = costoReferencial; }

    public Integer getStockActual() { return stockActual; }
    public void setStockActual(Integer stockActual) { this.stockActual = stockActual; }

    public Integer getStockMinimo() { return stockMinimo; }
    public void setStockMinimo(Integer stockMinimo) { this.stockMinimo = (stockMinimo != null) ? stockMinimo : 5; }

    public boolean getRequiresPreparation() { return !Boolean.FALSE.equals(requiresPreparation); }
    public void setRequiresPreparation(Boolean requiresPreparation) { this.requiresPreparation = requiresPreparation; }

    public Boolean getDisponible() { return disponible; }
    public void setDisponible(Boolean disponible) { this.disponible = disponible; }
}
