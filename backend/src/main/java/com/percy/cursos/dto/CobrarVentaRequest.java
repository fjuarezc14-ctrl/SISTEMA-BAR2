package com.percy.cursos.dto;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public class CobrarVentaRequest {

    private Integer pedidoId; // Null si es cobro directo de venta rápida

    private String tipoComprobante = "BOLETA"; // BOLETA, FACTURA, TICKET_VENTA

    // Datos del cliente: DNI en boleta (obligatorio desde S/ 700), RUC y razón social en factura
    @Size(max = 11, message = "El documento del cliente no puede superar 11 dígitos")
    private String documentoCliente;

    @Size(max = 120, message = "El nombre o razón social no puede superar 120 caracteres")
    private String nombreCliente;

    @Size(max = 150, message = "La dirección no puede superar 150 caracteres")
    private String direccionCliente;

    // Referencia del cliente para pedidos sin mesa (se muestra en el KDS y en Caja)
    @Size(max = 80, message = "La referencia del cliente no puede superar 80 caracteres")
    private String referenciaCliente;

    @NotEmpty(message = "Debe registrar al menos un método de pago")
    @Valid
    private List<@jakarta.validation.constraints.NotNull ItemPagoRequest> pagos;

    // Solo si es Venta Rapida en Barra directa
    @Valid
    private List<@jakarta.validation.constraints.NotNull ItemPedidoRequest> itemsDirectos;

    public CobrarVentaRequest() {}

    public Integer getPedidoId() { return pedidoId; }
    public void setPedidoId(Integer pedidoId) { this.pedidoId = pedidoId; }

    public String getTipoComprobante() { return tipoComprobante; }
    public void setTipoComprobante(String tipoComprobante) { this.tipoComprobante = tipoComprobante; }

    public List<ItemPagoRequest> getPagos() { return pagos; }
    public void setPagos(List<ItemPagoRequest> pagos) { this.pagos = pagos; }

    public List<ItemPedidoRequest> getItemsDirectos() { return itemsDirectos; }
    public void setItemsDirectos(List<ItemPedidoRequest> itemsDirectos) { this.itemsDirectos = itemsDirectos; }
    public String getReferenciaCliente() { return referenciaCliente; }
    public void setReferenciaCliente(String referenciaCliente) { this.referenciaCliente = referenciaCliente; }

    public String getDocumentoCliente() { return documentoCliente; }
    public void setDocumentoCliente(String documentoCliente) { this.documentoCliente = documentoCliente; }

    public String getNombreCliente() { return nombreCliente; }
    public void setNombreCliente(String nombreCliente) { this.nombreCliente = nombreCliente; }

    public String getDireccionCliente() { return direccionCliente; }
    public void setDireccionCliente(String direccionCliente) { this.direccionCliente = direccionCliente; }
}
