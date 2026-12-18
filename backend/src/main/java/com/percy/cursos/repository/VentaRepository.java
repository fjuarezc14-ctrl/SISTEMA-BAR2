package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Venta;

@Repository
public interface VentaRepository extends JpaRepository<Venta, Integer> {
    @Override
    @EntityGraph(attributePaths = {"detalles", "detalles.producto"})
    List<Venta> findAll();

    @Override
    @EntityGraph(attributePaths = {"detalles", "detalles.producto"})
    Optional<Venta> findById(Integer id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Venta v WHERE v.id = :id")
    Optional<Venta> findByIdForUpdate(@Param("id") Integer id);

    Optional<Venta> findBySerieComprobanteAndNumeroComprobante(String serie, String numero);

    @EntityGraph(attributePaths = {"detalles", "detalles.producto"})
    List<Venta> findByFechaHoraEmisionBetweenOrderByFechaHoraEmisionDesc(LocalDateTime inicio, LocalDateTime fin);

    // Migración Multicaja: ventas anteriores sin turno/caja asignados
    List<Venta> findByTurnoCajaIsNull();

    @Query("SELECT COALESCE(MAX(CAST(v.numeroComprobante AS int)), 0) FROM Venta v WHERE v.serieComprobante = :serie")
    Integer findUltimoCorrelativo(@Param("serie") String serie);
}
