package com.percy.cursos.model;

import java.time.LocalDateTime;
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
 * Auditoría forense de inicios de sesión en TAITA DISCO.
 */
@Entity
@Table(name = "historial_accesos")
public class HistorialAcceso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(name = "fecha_hora", nullable = false)
    private LocalDateTime fechaHora;

    @Column(name = "metodo_ingreso", nullable = false, length = 20)
    private String metodoIngreso;

    @Column(nullable = false)
    private Boolean exitoso;

    @Column(name = "ip_terminal", length = 45)
    private String ipTerminal;

    @PrePersist
    public void prePersist() {
        if (this.fechaHora == null) {
            this.fechaHora = LocalDateTime.now();
        }
    }

    public HistorialAcceso() {}

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }

    public LocalDateTime getFechaHora() { return fechaHora; }
    public void setFechaHora(LocalDateTime fechaHora) { this.fechaHora = fechaHora; }

    public String getMetodoIngreso() { return metodoIngreso; }
    public void setMetodoIngreso(String metodoIngreso) { this.metodoIngreso = metodoIngreso; }

    public Boolean getExitoso() { return exitoso; }
    public void setExitoso(Boolean exitoso) { this.exitoso = exitoso; }

    public String getIpTerminal() { return ipTerminal; }
    public void setIpTerminal(String ipTerminal) { this.ipTerminal = ipTerminal; }
}
