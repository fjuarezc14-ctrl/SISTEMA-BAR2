package com.percy.cursos.dto;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public class CrearPedidoRequest {

    private Integer mesaId; // Null si es Venta Rapida en Barra

    private String tipoPedido = "MESA"; // MESA, VENTA_RAPIDA

    private Integer numeroComensales = 1;

    // Referencia del cliente para pedidos sin mesa (se muestra en el KDS y en Caja)
    @Size(max = 80, message = "La referencia del cliente no puede superar 80 caracteres")
    private String referenciaCliente;

    @NotEmpty(message = "La comanda debe incluir al menos un producto")
    @Valid
    private List<@jakarta.validation.constraints.NotNull ItemPedidoRequest> items;

    public CrearPedidoRequest() {}

    public Integer getMesaId() { return mesaId; }
    public void setMesaId(Integer mesaId) { this.mesaId = mesaId; }

    public String getTipoPedido() { return tipoPedido; }
    public void setTipoPedido(String tipoPedido) { this.tipoPedido = tipoPedido; }

    public Integer getNumeroComensales() { return numeroComensales; }
    public void setNumeroComensales(Integer numeroComensales) { this.numeroComensales = numeroComensales; }

    public List<ItemPedidoRequest> getItems() { return items; }
    public void setItems(List<ItemPedidoRequest> items) { this.items = items; }
    public String getReferenciaCliente() { return referenciaCliente; }
    public void setReferenciaCliente(String referenciaCliente) { this.referenciaCliente = referenciaCliente; }
}
