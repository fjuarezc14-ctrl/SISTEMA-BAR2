package com.percy.cursos.repository;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Pago;

@Repository
public interface PagoRepository extends JpaRepository<Pago, Integer> {
    List<Pago> findByVentaId(Integer ventaId);
    List<Pago> findByTurnoCajaId(Integer turnoCajaId);

    // Consolidado Multicaja: pagos válidos (de ventas no anuladas) de un conjunto de turnos
    @Query("SELECT p FROM Pago p JOIN FETCH p.venta v WHERE p.turnoCaja.id IN :shiftIds AND v.estado <> 'ANULADA'")
    List<Pago> findValidByShiftIds(@Param("shiftIds") Collection<Integer> shiftIds);
}
