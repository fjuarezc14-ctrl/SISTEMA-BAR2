package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Ítems ordenados con notas de preparación y estado de despacho en barra.
 */
@Entity
@Table(name = "detalle_pedidos")
public class DetallePedido {

    @jakarta.persistence.Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "pedido_id", nullable = false)
    @JsonBackReference
    private Pedido pedido;

    @ManyToOne
    @JoinColumn(name = "producto_id", nullable = false)
    private Producto producto;

    @Column(name = "requires_preparation")
    private Boolean requiresPreparation;

    @Column(nullable = false)
    private Integer cantidad;

    @Column(name = "precio_unitario", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioUnitario;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "notas_preparacion", length = 150)
    private String notasPreparacion;

    @Column(name = "estado_preparacion", nullable = false, length = 20)
    private String estadoPreparacion = "PENDIENTE"; // HOLD, PENDIENTE, EN_PREPARACION, LISTO, RECOGIDO, ENTREGADO, ANULADO

    @Column(name = "fecha_hora_envio", nullable = false)
    private LocalDateTime fechaHoraEnvio;

    @PrePersist
    public void prePersist() {
        if (this.fechaHoraEnvio == null) {
            this.fechaHoraEnvio = LocalDateTime.now();
        }
        if (this.estadoPreparacion == null) {
            this.estadoPreparacion = "PENDIENTE";
        }
        if (this.subtotal == null && this.precioUnitario != null && this.cantidad != null) {
            this.subtotal = this.precioUnitario.multiply(BigDecimal.valueOf(this.cantidad));
        }
    }

    public DetallePedido() {}

    public DetallePedido(Producto producto, Integer cantidad, BigDecimal precioUnitario, String notasPreparacion) {
        setProducto(producto);
        this.cantidad = cantidad;
        this.precioUnitario = precioUnitario;
        this.subtotal = precioUnitario.multiply(BigDecimal.valueOf(cantidad));
        this.notasPreparacion = notasPreparacion;
        this.estadoPreparacion = "PENDIENTE";
        this.fechaHoraEnvio = LocalDateTime.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Pedido getPedido() { return pedido; }
    public void setPedido(Pedido pedido) { this.pedido = pedido; }

    // Datos de origen expuestos en JSON para el KDS de barra (el Pedido padre se omite por @JsonBackReference)
    public Integer getPedidoId() { return pedido != null ? pedido.getId() : null; }
    public Integer getMesaId() { return pedido != null && pedido.getMesa() != null ? pedido.getMesa().getId() : null; }
    public String getMesaNumero() { return pedido != null && pedido.getMesa() != null ? pedido.getMesa().getNumeroMesa() : null; }
    public Integer getTableSessionId() {
        return pedido != null && pedido.getTableSession() != null ? pedido.getTableSession().getId() : null;
    }
    private Usuario waiter() {
        if (pedido == null) return null;
        TableSession session = pedido.getTableSession();
        return session != null && session.getAssignedWaiter() != null ? session.getAssignedWaiter() : pedido.getUsuario();
    }
    public Integer getWaiterId() { return waiter() == null ? null : waiter().getId(); }
    public String getWaiterName() { return waiter() == null ? null : waiter().getNombreCompleto(); }
    public String getWaiterUsername() { return waiter() == null ? null : waiter().getUsername(); }
    public String getTipoPedido() { return pedido != null ? pedido.getTipoPedido() : null; }

    // Estado de la comanda padre (ej. PAGADO en ventas directas de mostrador) para el badge del KDS
    public String getPedidoEstado() { return pedido != null ? pedido.getEstado() : null; }
    public String getReferenciaCliente() { return pedido != null ? pedido.getReferenciaCliente() : null; }
    // Estación de preparación según la categoría del producto (BARRA | COCINA)
    public String getEstacion() {
        return (producto != null && producto.getCategoria() != null) ? producto.getCategoria().getEstacion() : "BARRA";
    }

    public boolean getRequiresPreparation() {
        return requiresPreparation != null ? requiresPreparation : producto == null || producto.getRequiresPreparation();
    }
    public void setRequiresPreparation(boolean value) { requiresPreparation = value; }

    public Producto getProducto() { return producto; }
    public void setProducto(Producto producto) {
        this.producto = producto;
        this.requiresPreparation = producto == null || producto.getRequiresPreparation();
    }

    public Integer getCantidad() { return cantidad; }
    public void setCantidad(Integer cantidad) { this.cantidad = cantidad; }

    public BigDecimal getPrecioUnitario() { return precioUnitario; }
    public void setPrecioUnitario(BigDecimal precioUnitario) { this.precioUnitario = precioUnitario; }

    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }

    public String getNotasPreparacion() { return notasPreparacion; }
    public void setNotasPreparacion(String notasPreparacion) { this.notasPreparacion = notasPreparacion; }

    public String getEstadoPreparacion() { return estadoPreparacion; }
    public void setEstadoPreparacion(String estadoPreparacion) { this.estadoPreparacion = estadoPreparacion; }

    public LocalDateTime getFechaHoraEnvio() { return fechaHoraEnvio; }
    public void setFechaHoraEnvio(LocalDateTime fechaHoraEnvio) { this.fechaHoraEnvio = fechaHoraEnvio; }
}
