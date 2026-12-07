package com.percy.cursos.dto;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public class RegistrarCompraRequest {

    @NotNull(message = "El proveedor es obligatorio")
    private Integer proveedorId;

    private String tipoComprobante = "FACTURA";

    @NotBlank(message = "El número de factura es obligatorio")
    private String numeroFactura;

    @NotEmpty(message = "Debe incluir al menos un producto comprado")
    @Valid
    private List<@jakarta.validation.constraints.NotNull ItemCompraRequest> items;

    public RegistrarCompraRequest() {}

    public Integer getProveedorId() { return proveedorId; }
    public void setProveedorId(Integer proveedorId) { this.proveedorId = proveedorId; }

    public String getTipoComprobante() { return tipoComprobante; }
    public void setTipoComprobante(String tipoComprobante) { this.tipoComprobante = tipoComprobante; }

    public String getNumeroFactura() { return numeroFactura; }
    public void setNumeroFactura(String numeroFactura) { this.numeroFactura = numeroFactura; }

    public List<ItemCompraRequest> getItems() { return items; }
    public void setItems(List<ItemCompraRequest> items) { this.items = items; }
}
