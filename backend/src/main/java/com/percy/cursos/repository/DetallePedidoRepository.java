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
    @Query("SELECT DISTINCT d FROM DetallePedido d "
            + "JOIN FETCH d.pedido p LEFT JOIN FETCH p.mesa LEFT JOIN FETCH p.usuario LEFT JOIN FETCH p.tableSession "
            + "JOIN FETCH d.producto pr LEFT JOIN FETCH pr.categoria LEFT JOIN FETCH pr.receta "
            + "WHERE d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION', 'LISTO') "
            + "AND p.estado <> 'ANULADO' "
            + "ORDER BY d.fechaHoraEnvio ASC")
    List<DetallePedido> findColaBarraFifo();

    // Cola de servicio en vivo para meseros (incluye RECOGIDO hasta que se entrega en mesa)
    @Query("SELECT DISTINCT d FROM DetallePedido d "
            + "JOIN FETCH d.pedido p JOIN FETCH p.mesa LEFT JOIN FETCH p.usuario LEFT JOIN FETCH p.tableSession "
            + "JOIN FETCH d.producto pr LEFT JOIN FETCH pr.categoria LEFT JOIN FETCH pr.receta "
            + "WHERE p.estado <> 'ANULADO' "
            + "AND d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION', 'LISTO', 'RECOGIDO') "
            + "ORDER BY d.fechaHoraEnvio ASC")
    List<DetallePedido> findColaServicioMesas();

    @Query("SELECT d FROM DetallePedido d WHERE d.pedido.mesa.id = :mesaId AND d.estadoPreparacion = :estado")
    List<DetallePedido> findPorMesaYEstado(@Param("mesaId") Integer mesaId, @Param("estado") String estado);

    @Query("SELECT COUNT(d) > 0 FROM DetallePedido d WHERE d.pedido.mesa.id = :mesaId "
            + "AND d.pedido.estado <> 'ANULADO' "
            + "AND d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION')")
    boolean existsPendingPreparationByMesaId(@Param("mesaId") Integer mesaId);

    @Query("SELECT COUNT(d) > 0 FROM DetallePedido d WHERE d.pedido.mesa.id = :mesaId "
            + "AND d.pedido.estado <> 'ANULADO' "
            + "AND d.estadoPreparacion IN ('PENDIENTE', 'EN_PREPARACION', 'LISTO', 'RECOGIDO')")
    boolean existsUndeliveredByMesaId(@Param("mesaId") Integer mesaId);
}
