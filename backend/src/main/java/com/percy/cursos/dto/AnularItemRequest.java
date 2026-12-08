package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class AnularItemRequest {

    @NotBlank(message = "El motivo de anulación es obligatorio")
    @Size(max = 200, message = "El motivo no puede superar 200 caracteres")
    private String motivo;

    @NotBlank(message = "Se requiere el PIN de Administrador para anular")
    @Pattern(regexp = "^[0-9]{4}$", message = "El PIN debe tener 4 dígitos")
    private String pinAdmin;

    private boolean reponerStockEntregado = false;
    private boolean registrarSalidaAforo = false;

    public AnularItemRequest() {}

    public String getMotivo() { return motivo; }
    public void setMotivo(String motivo) { this.motivo = motivo; }

    public String getPinAdmin() { return pinAdmin; }
    public void setPinAdmin(String pinAdmin) { this.pinAdmin = pinAdmin; }

    public boolean isReponerStockEntregado() { return reponerStockEntregado; }
    public void setReponerStockEntregado(boolean reponerStockEntregado) { this.reponerStockEntregado = reponerStockEntregado; }

    public boolean isRegistrarSalidaAforo() { return registrarSalidaAforo; }
    public void setRegistrarSalidaAforo(boolean registrarSalidaAforo) { this.registrarSalidaAforo = registrarSalidaAforo; }
}
