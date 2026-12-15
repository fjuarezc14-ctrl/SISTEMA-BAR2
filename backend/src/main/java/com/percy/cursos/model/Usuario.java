package com.percy.cursos.model;

import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Empleado del bar con doble autenticación: username/password y PIN táctil rápido de 4 dígitos.
 */
@Entity
@Table(name = "usuarios")
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "nombre_completo", nullable = false, length = 120)
    private String nombreCompleto;

    @Column(unique = true, nullable = false, length = 50)
    private String username;

    @JsonIgnore
    @Column(nullable = false)
    private String password;

    @JsonIgnore
    @Column(name = "pin", unique = true, length = 4, insertable = false, updatable = false)
    private String legacyPin;

    @JsonIgnore
    @Column(name = "pin_digest", unique = true, length = 64)
    private String pinDigest;

    @Column(nullable = false, length = 30)
    private String rol;

    @Column(nullable = false)
    private Boolean activo = true;

    @Column(name = "fecha_creacion", nullable = false)
    private LocalDateTime fechaCreacion;

    @JsonIgnore
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @Column(name = "modulos_permitidos", length = 255)
    private String modulosPermitidos;

    @PrePersist
    public void prePersist() {
        if (this.fechaCreacion == null) {
            this.fechaCreacion = LocalDateTime.now();
        }
        if (this.activo == null) {
            this.activo = true;
        }
    }

    public Usuario() {}

    public Usuario(String nombreCompleto, String username, String password, String pinDigest, String rol) {
        this.nombreCompleto = nombreCompleto;
        this.username = username;
        this.password = password;
        this.pinDigest = pinDigest;
        this.rol = rol;
        this.activo = true;
        this.fechaCreacion = LocalDateTime.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getNombreCompleto() { return nombreCompleto; }
    public void setNombreCompleto(String nombreCompleto) { this.nombreCompleto = nombreCompleto; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getPinDigest() { return pinDigest; }
    public void setPinDigest(String pinDigest) { this.pinDigest = pinDigest; }

    public boolean isTienePin() { return pinDigest != null; }

    public String getRol() { return rol; }
    public void setRol(String rol) { this.rol = rol; }

    public Boolean getActivo() { return activo; }
    public void setActivo(Boolean activo) { this.activo = activo; }

    public java.util.List<String> getModulosPermitidos() {
        if (modulosPermitidos == null || modulosPermitidos.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(modulosPermitidos.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public void setModulosPermitidosList(java.util.List<String> modulos) {
        if (modulos == null || modulos.isEmpty()) {
            this.modulosPermitidos = null;
        } else {
            this.modulosPermitidos = modulos.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase())
                    .distinct()
                    .collect(java.util.stream.Collectors.joining(","));
        }
    }

    public LocalDateTime getFechaCreacion() { return fechaCreacion; }
    public void setFechaCreacion(LocalDateTime fechaCreacion) { this.fechaCreacion = fechaCreacion; }

    public Long getVersion() { return version; }
}
