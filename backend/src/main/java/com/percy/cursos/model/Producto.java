package com.percy.cursos.model;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.FetchType;
import jakarta.persistence.MapKeyJoinColumn;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import com.percy.cursos.exception.ConflictException;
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

    @Column(name = "solo_insumo", nullable = false, columnDefinition = "boolean default false")
    private boolean soloInsumo;

    // Las recetas apuntan a existencias físicas. No se almacena un segundo stock de porciones.
    @JsonIgnore
    @ElementCollection(fetch = FetchType.EAGER)
    @Fetch(FetchMode.SUBSELECT)
    @CollectionTable(name = "receta_insumos", joinColumns = @JoinColumn(name = "producto_id"))
    @MapKeyJoinColumn(name = "insumo_id")
    @Column(name = "cantidad", nullable = false)
    private Map<Producto, Integer> receta = new LinkedHashMap<>();

    public boolean isPreparadoPorReceta() { return !receta.isEmpty(); }
    public boolean isSoloInsumo() { return soloInsumo; }

    public void moverExistencias(int delta) {
        if (isPreparadoPorReceta()) {
            if (delta < -getStockActual()) throw new ConflictException("Insumos insuficientes para " + nombre);
            receta.forEach((insumo, unidades) -> insumo.moverExistencias(Math.multiplyExact(delta, unidades)));
            return;
        }
        long saldo = (long) stockActual + delta;
        if (saldo < 0 || saldo > Integer.MAX_VALUE) throw new ConflictException("Stock inválido para " + nombre);
        if (saldo == 0 || stockActual == 0) setDisponible(saldo > 0);
        stockActual = (int) saldo;
    }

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

    public Integer getStockActual() {
        if (!isPreparadoPorReceta()) return stockActual;
        return receta.entrySet().stream()
                .mapToInt(e -> e.getKey().getStockActual() / e.getValue()).min().orElse(0);
    }
    public void setStockActual(Integer stockActual) { this.stockActual = stockActual; }

    public Integer getStockMinimo() { return stockMinimo; }
    public void setStockMinimo(Integer stockMinimo) { this.stockMinimo = (stockMinimo != null) ? stockMinimo : 5; }

    public boolean getRequiresPreparation() { return !Boolean.FALSE.equals(requiresPreparation); }
    public void setRequiresPreparation(Boolean requiresPreparation) { this.requiresPreparation = requiresPreparation; }

    public Boolean getDisponible() {
        return !soloInsumo && Boolean.TRUE.equals(disponible) && (!isPreparadoPorReceta() || getStockActual() > 0);
    }
    public void setDisponible(Boolean disponible) { this.disponible = !soloInsumo && Boolean.TRUE.equals(disponible); }
}
