package com.percy.cursos.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Categorías de la carta: Cervezas, Chilcanos & Piscos, Tragos de Autor, Piqueos, etc.
 */
@Entity
@Table(name = "categorias")
public class Categoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(unique = true, nullable = false, length = 60)
    private String nombre;

    @Column(length = 200)
    private String descripcion;

    @Column(nullable = false)
    private Boolean activo = true;

    // Estación de preparación para el KDS: BARRA | COCINA.
    // El campo admite nulos para conservar las categorías registradas previamente;
    // el valor por defecto se resuelve en Java (inicializador + getter defensivo).
    @Column(name = "estacion", length = 20)
    private String estacion = "BARRA";

    public Categoria() {}

    public Categoria(String nombre, String descripcion) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.activo = true;
    }

    public Categoria(String nombre, String descripcion, String estacion) {
        this(nombre, descripcion);
        this.estacion = estacion;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }

    public String getDescripcion() { return descripcion; }
    public void setDescripcion(String descripcion) { this.descripcion = descripcion; }

    public Boolean getActivo() { return activo; }
    public void setActivo(Boolean activo) { this.activo = activo; }

    // Filas antiguas tienen estacion = NULL: se tratan como BARRA
    public String getEstacion() { return (estacion == null || estacion.isBlank()) ? "BARRA" : estacion; }
    public void setEstacion(String estacion) { this.estacion = estacion; }

    // true si la fila ya tiene estación guardada (para no sobrescribir cambios manuales al migrar datos)
    @JsonIgnore
    public boolean isEstacionDefinida() { return estacion != null && !estacion.isBlank(); }
}
