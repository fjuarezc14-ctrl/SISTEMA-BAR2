package com.percy.cursos.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class MesaDTO {

    private Integer id;

    @NotBlank(message = "El identificador de mesa es obligatorio (ej. Mesa 1, Barril 2)")
    private String numeroMesa;

    @NotNull(message = "La capacidad es obligatoria")
    @Min(value = 1, message = "La capacidad mínima es de 1 persona")
    private Integer capacidad;

    @Min(value = 1, message = "El aforo máximo debe ser al menos 1")
    private Integer capacidadMaxima;

    private String zoneName;

    private Boolean reservable = Boolean.TRUE;

    private String estado = "LIBRE";

    public MesaDTO() {}

    public MesaDTO(String numeroMesa, Integer capacidad) {
        this.numeroMesa = numeroMesa;
        this.capacidad = capacidad;
        this.capacidadMaxima = capacidad;
        this.estado = "LIBRE";
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getNumeroMesa() { return numeroMesa; }
    public void setNumeroMesa(String numeroMesa) { this.numeroMesa = numeroMesa; }

    public Integer getCapacidad() { return capacidad; }
    public void setCapacidad(Integer capacidad) { this.capacidad = capacidad; }

    public Integer getCapacidadMaxima() { return capacidadMaxima; }
    public void setCapacidadMaxima(Integer capacidadMaxima) { this.capacidadMaxima = capacidadMaxima; }

    public String getZoneName() { return zoneName; }
    public void setZoneName(String zoneName) { this.zoneName = zoneName; }

    public Boolean getReservable() { return reservable; }
    public void setReservable(Boolean reservable) { this.reservable = reservable; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }
}
