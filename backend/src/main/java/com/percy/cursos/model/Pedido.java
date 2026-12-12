package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Comanda viva en mesa o venta rápida en barra.
 * Si mesa == null, es Venta Rápida Directa en Barra.
 */
@Entity
@Table(name = "pedidos")
public class Pedido {

    @jakarta.persistence.Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @Column(name = "reserved_credit", precision = 10, scale = 2)
    private BigDecimal reservedCredit;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "mesa_id", nullable = true)
    private Mesa mesa;

    @ManyToOne
    @JoinColumn(name = "usuario_id", nullable = true)
    private Usuario usuario;

    // Sesión de mesa asociada (permite agrupar múltiples órdenes QR bajo un mismo mozo)
    @ManyToOne
    @JoinColumn(name = "table_session_id", nullable = true)
    private TableSession tableSession;

    // Origen del pedido: STAFF (mesero/cajero), QR_TABLE (autopedido), QUICK_SALE
    @Column(name = "order_source", length = 20)
    private String orderSource = "STAFF";

    @Column(name = "fecha_hora_apertura", nullable = false)
    private LocalDateTime fechaHoraApertura;

    @Column(name = "tipo_pedido", nullable = false, length = 20)
    private String tipoPedido = "MESA"; // MESA, VENTA_RAPIDA

    @Column(name = "numero_comensales", nullable = false)
    private Integer numeroComensales = 1;

    @Column(nullable = false, length = 25)
    private String estado = "PENDIENTE"; // PENDIENTE, EN_PREPARACION, LISTO, ENTREGADO, PAGADO, ANULADO

    // Nombre o referencia del cliente en pedidos sin mesa (ej. "Mostrador - Luis"). Admite nulos
    @Column(name = "referencia_cliente", length = 80)
    private String referenciaCliente;

    @Column(name = "total_acumulado", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAcumulado = BigDecimal.ZERO;

    @OneToMany(mappedBy = "pedido", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonManagedReference
    private List<DetallePedido> detalles = new ArrayList<>();

    @PrePersist
    public void prePersist() {
        if (this.fechaHoraApertura == null) {
            this.fechaHoraApertura = LocalDateTime.now();
        }
        if (this.totalAcumulado == null) {
            this.totalAcumulado = BigDecimal.ZERO;
        }
    }

    public Pedido() {}

    public void addDetalle(DetallePedido detalle) {
        detalles.add(detalle);
        detalle.setPedido(this);
        recalcularTotal();
    }

    public void removeDetalle(DetallePedido detalle) {
        detalles.remove(detalle);
        detalle.setPedido(null);
        recalcularTotal();
    }

    public void recalcularTotal() {
        this.totalAcumulado = detalles.stream()
            .map(d -> {
                if (d.getSubtotal() != null) return d.getSubtotal();
                if (d.getPrecioUnitario() != null && d.getCantidad() != null) {
                    return d.getPrecioUnitario().multiply(BigDecimal.valueOf(d.getCantidad()));
                }
                return BigDecimal.ZERO;
            })
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Mesa getMesa() { return mesa; }
    public void setMesa(Mesa mesa) { this.mesa = mesa; }

    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }

    public LocalDateTime getFechaHoraApertura() { return fechaHoraApertura; }
    public void setFechaHoraApertura(LocalDateTime fechaHoraApertura) { this.fechaHoraApertura = fechaHoraApertura; }

    public Integer getNumeroComensales() { return numeroComensales; }
    public void setNumeroComensales(Integer numeroComensales) { this.numeroComensales = (numeroComensales != null) ? numeroComensales : 1; }

    public String getTipoPedido() { return tipoPedido; }
    public void setTipoPedido(String tipoPedido) { this.tipoPedido = tipoPedido; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }

    public String getReferenciaCliente() { return referenciaCliente; }
    public void setReferenciaCliente(String referenciaCliente) { this.referenciaCliente = referenciaCliente; }

    public BigDecimal getTotalAcumulado() { return totalAcumulado; }
    public void setTotalAcumulado(BigDecimal totalAcumulado) { this.totalAcumulado = totalAcumulado; }

    public List<DetallePedido> getDetalles() { return detalles; }
    public void setDetalles(List<DetallePedido> detalles) { this.detalles = detalles; }

    /** Para QR se aparta al enviar el pedido. En POS se aplica al cobrar, bajo la versión de la reserva. */
    public BigDecimal getReservationCredit() {
        if (reservedCredit != null) return reservedCredit;
        Reservation r = tableSession == null ? null : tableSession.getReservation();
        if (r == null || r.getPaymentKind() != PaymentKind.CONSUMABLE
                || r.getPaymentStatus() != ReservationPaymentStatus.PAID || totalAcumulado == null) {
            return BigDecimal.ZERO;
        }
        return r.getAmountPaid().subtract(r.getCreditUsed()).max(BigDecimal.ZERO).min(totalAcumulado);
    }

    public BigDecimal applyReservationCredit() {
        if (reservedCredit == null) {
            reservedCredit = getReservationCredit();
            if (reservedCredit.signum() > 0) {
                Reservation r = tableSession.getReservation();
                r.setCreditUsed(r.getCreditUsed().add(reservedCredit));
            }
        }
        return reservedCredit;
    }

    public void releaseReservationCredit() {
        if (reservedCredit != null && reservedCredit.signum() > 0) {
            Reservation r = tableSession.getReservation();
            r.setCreditUsed(r.getCreditUsed().subtract(reservedCredit));
            reservedCredit = BigDecimal.ZERO;
        }
    }

    public BigDecimal amountToCollect() {
        return totalAcumulado.subtract(getReservationCredit());
    }

    public TableSession getTableSession() { return tableSession; }
    public void setTableSession(TableSession tableSession) { this.tableSession = tableSession; }

    public String getOrderSource() { return orderSource != null ? orderSource : "STAFF"; }
    public void setOrderSource(String orderSource) { this.orderSource = orderSource; }
}