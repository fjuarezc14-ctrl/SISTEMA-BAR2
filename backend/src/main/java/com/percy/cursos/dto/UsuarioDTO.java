package com.percy.cursos.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class UsuarioDTO {

    private Integer id;

    @NotBlank(message = "El nombre completo es obligatorio")
    private String nombreCompleto;

    @NotBlank(message = "El nombre de usuario es obligatorio")
    private String username;

    private String password;

    @Pattern(regexp = "^[0-9]{4}$", message = "El PIN debe ser de 4 dígitos")
    private String pin;

    @NotBlank(message = "El rol es obligatorio")
    private String rol;

    private Boolean activo = true;

    private java.util.List<String> modulosPermitidos;

    public UsuarioDTO() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getNombreCompleto() { return nombreCompleto; }
    public void setNombreCompleto(String nombreCompleto) { this.nombreCompleto = nombreCompleto; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getPin() { return pin; }
    public void setPin(String pin) { this.pin = pin; }

    public String getRol() { return rol; }
    public void setRol(String rol) { this.rol = rol; }

    public Boolean getActivo() { return activo; }
    public void setActivo(Boolean activo) { this.activo = activo; }

    public java.util.List<String> getModulosPermitidos() { return modulosPermitidos; }
    public void setModulosPermitidos(java.util.List<String> modulosPermitidos) { this.modulosPermitidos = modulosPermitidos; }
}
