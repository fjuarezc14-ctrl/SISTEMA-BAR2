package com.percy.cursos.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonIgnore;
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
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Comprobante y venta oficial cerrada de mesa o venta rápida directa en barra.
 */
@Entity
@Table(name = "ventas", uniqueConstraints = {
    @UniqueConstraint(name = "uk_ventas_serie_numero", columnNames = { "serie_comprobante", "numero_comprobante" })
})
public class Venta {

    @org.hibernate.annotations.ColumnDefault("0")
    @Column(name = "reservation_credit", precision = 10, scale = 2, nullable = false)
    private BigDecimal reservationCredit = BigDecimal.ZERO;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne
    @JoinColumn(name = "pedido_id", nullable = true)
    private Pedido pedido;

    @ManyToOne
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario; // Cajero que cobra

    // Multicaja: caja y turno donde se registró el cobro (nullable por compatibilidad con ventas antiguas,
    // que DataInitializer migra al turno de sus pagos o a CAJA-01)
    @ManyToOne
    @JoinColumn(name = "cash_register_id", nullable = true)
    private CashRegister cashRegister;

    // Oculto en JSON: el turno abierto lleva los totales del sistema que el cajero no debe ver (arqueo ciego)
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "turno_caja_id", nullable = true)
    private TurnoCaja turnoCaja;

    @Column(name = "serie_comprobante", nullable = false, length = 4)
    private String serieComprobante = "B001";

    @Column(name = "numero_comprobante", nullable = false, length = 8)
    private String numeroComprobante;

    @Column(name = "tipo_comprobante", nullable = false, length = 20)
    private String tipoComprobante = "BOLETA"; // BOLETA, TICKET_VENTA

    @Column(name = "fecha_hora_emision", nullable = false)
    private LocalDateTime fechaHoraEmision;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal igv = BigDecimal.ZERO;

    @Column(name = "total_venta", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalVenta;

    @Column(nullable = false, length = 15)
    private String estado = "EMITIDA"; // EMITIDA, ANULADA

    // Datos del cliente (columnas nulas: las ventas antiguas no los tienen)
    @Column(name = "tipo_documento_cliente", length = 3)
    private String tipoDocumentoCliente; // DNI (boleta) o RUC (factura)

    @Column(name = "numero_documento_cliente", length = 11)
    private String numeroDocumentoCliente;

    @Column(name = "nombre_cliente", length = 120)
    private String nombreCliente; // Nombre completo o razón social

    @Column(name = "direccion_cliente", length = 150)
    private String direccionCliente;

    // Anulación del comprobante (autorizada con PIN de Administrador)
    @Column(name = "motivo_anulacion", length = 200)
    private String motivoAnulacion;

    @Column(name = "fecha_hora_anulacion")
    private LocalDateTime fechaHoraAnulacion;

    @ManyToOne
    @JoinColumn(name = "anulada_por_id")
    private Usuario anuladaPor;

    @OneToMany(mappedBy = "venta", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonManagedReference(value = "venta-detalles")
    private List<DetalleVenta> detalles = new ArrayList<>();

    @OneToMany(mappedBy = "venta", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonManagedReference(value = "venta-pagos")
    private List<Pago> pagos = new ArrayList<>();

    @PrePersist
    public void prePersist() {
        if (this.fechaHoraEmision == null) {
            this.fechaHoraEmision = LocalDateTime.now();
        }
        if (this.serieComprobante == null) {
            this.serieComprobante = "B001";
        }
        if (this.tipoComprobante == null) {
            this.tipoComprobante = "BOLETA";
        }
    }

    public Venta() {}

    public void addDetalle(DetalleVenta d) {
        detalles.add(d);
        d.setVenta(this);
    }

    public void addPago(Pago p) {
        pagos.add(p);
        p.setVenta(this);
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Pedido getPedido() { return pedido; }
    public void setPedido(Pedido pedido) { this.pedido = pedido; }

    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }

    public CashRegister getCashRegister() { return cashRegister; }
    public void setCashRegister(CashRegister cashRegister) { this.cashRegister = cashRegister; }

    public TurnoCaja getTurnoCaja() { return turnoCaja; }
    public void setTurnoCaja(TurnoCaja turnoCaja) { this.turnoCaja = turnoCaja; }

    // Solo el identificador del turno se expone en JSON
    public Integer getCashShiftId() { return turnoCaja != null ? turnoCaja.getId() : null; }

    public String getSerieComprobante() { return serieComprobante; }
    public void setSerieComprobante(String serieComprobante) { this.serieComprobante = serieComprobante; }

    public String getNumeroComprobante() { return numeroComprobante; }
    public void setNumeroComprobante(String numeroComprobante) { this.numeroComprobante = numeroComprobante; }

    public String getTipoComprobante() { return tipoComprobante; }
    public void setTipoComprobante(String tipoComprobante) { this.tipoComprobante = tipoComprobante; }

    public LocalDateTime getFechaHoraEmision() { return fechaHoraEmision; }
    public void setFechaHoraEmision(LocalDateTime fechaHoraEmision) { this.fechaHoraEmision = fechaHoraEmision; }

    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }

    public BigDecimal getIgv() { return igv; }
    public void setIgv(BigDecimal igv) { this.igv = igv; }

    public BigDecimal getTotalVenta() { return totalVenta; }
    public void setTotalVenta(BigDecimal totalVenta) { this.totalVenta = totalVenta; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }

    public List<DetalleVenta> getDetalles() { return detalles; }
    public void setDetalles(List<DetalleVenta> detalles) { this.detalles = detalles; }

    public List<Pago> getPagos() { return pagos; }
    public void setPagos(List<Pago> pagos) { this.pagos = pagos; }

    public String getTipoDocumentoCliente() { return tipoDocumentoCliente; }
    public void setTipoDocumentoCliente(String tipoDocumentoCliente) { this.tipoDocumentoCliente = tipoDocumentoCliente; }

    public String getNumeroDocumentoCliente() { return numeroDocumentoCliente; }
    public void setNumeroDocumentoCliente(String numeroDocumentoCliente) { this.numeroDocumentoCliente = numeroDocumentoCliente; }

    public String getNombreCliente() { return nombreCliente; }
    public void setNombreCliente(String nombreCliente) { this.nombreCliente = nombreCliente; }

    public String getDireccionCliente() { return direccionCliente; }
    public void setDireccionCliente(String direccionCliente) { this.direccionCliente = direccionCliente; }

    public String getMotivoAnulacion() { return motivoAnulacion; }
    public void setMotivoAnulacion(String motivoAnulacion) { this.motivoAnulacion = motivoAnulacion; }

    public LocalDateTime getFechaHoraAnulacion() { return fechaHoraAnulacion; }
    public void setFechaHoraAnulacion(LocalDateTime fechaHoraAnulacion) { this.fechaHoraAnulacion = fechaHoraAnulacion; }

    public Usuario getAnuladaPor() { return anuladaPor; }
    public void setAnuladaPor(Usuario anuladaPor) { this.anuladaPor = anuladaPor; }

    // Número completo del comprobante, p. ej. B001-00000012
    public String getComprobante() { return serieComprobante + "-" + numeroComprobante; }

    public BigDecimal getReservationCredit() { return reservationCredit; }
    public void setReservationCredit(BigDecimal reservationCredit) { this.reservationCredit = reservationCredit; }
}
