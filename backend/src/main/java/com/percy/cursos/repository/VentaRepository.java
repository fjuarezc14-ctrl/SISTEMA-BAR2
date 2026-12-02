package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Venta;

@Repository
public interface VentaRepository extends JpaRepository<Venta, Integer> {
    Optional<Venta> findBySerieComprobanteAndNumeroComprobante(String serie, String numero);
    List<Venta> findByFechaHoraEmisionBetweenOrderByFechaHoraEmisionDesc(LocalDateTime inicio, LocalDateTime fin);

    // Migración Multicaja: ventas anteriores sin turno/caja asignados
    List<Venta> findByTurnoCajaIsNull();

    @Query("SELECT COALESCE(MAX(CAST(v.numeroComprobante AS int)), 0) FROM Venta v WHERE v.serieComprobante = :serie")
    Integer findUltimoCorrelativo(@Param("serie") String serie);
}
