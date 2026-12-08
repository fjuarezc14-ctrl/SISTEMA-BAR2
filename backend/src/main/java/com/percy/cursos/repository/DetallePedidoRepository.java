package com.percy.cursos.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.DetallePedido;

@Repository
public interface DetallePedidoRepository extends JpaRepository<DetallePedido, Integer> {
    List<DetallePedido> findByPedidoId(Integer pedidoId);

    // Cola FIFO de barra para el KDS (incluye ventas rápidas ya cobradas; ignora solo comandas anuladas)
    @Query("SELECT d FROM DetallePedido d WHERE d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION', 'LISTO') AND d.pedido.estado <> 'ANULADO' ORDER BY d.fechaHoraEnvio ASC")
    List<DetallePedido> findColaBarraFifo();

    @Query("SELECT COUNT(d) > 0 FROM DetallePedido d WHERE d.pedido.mesa.id = :mesaId "
            + "AND d.pedido.estado <> 'ANULADO' "
            + "AND d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION')")
    boolean existsPendingPreparationByMesaId(@Param("mesaId") Integer mesaId);
}
