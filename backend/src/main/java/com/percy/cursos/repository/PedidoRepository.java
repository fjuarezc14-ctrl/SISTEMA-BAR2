package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Pedido;

@Repository
public interface PedidoRepository extends JpaRepository<Pedido, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pedido p WHERE p.id = :id")
    Optional<Pedido> findForCheckout(@Param("id") Integer id);

    List<Pedido> findByEstado(String estado);
    List<Pedido> findByTipoPedido(String tipoPedido);
    boolean existsByMesaId(Integer mesaId);

    // Comanda tradicional activa de una mesa (excluye órdenes QR_TABLE que tienen su propio ciclo)
    @Query("SELECT p FROM Pedido p WHERE p.mesa.id = :mesaId AND p.estado NOT IN ('PAGADO', 'ANULADO') AND (p.orderSource IS NULL OR p.orderSource <> 'QR_TABLE')")
    Optional<Pedido> findActivoPorMesa(@Param("mesaId") Integer mesaId);

    // Comandas tradicionales activas de todas las mesas (panel de salón y selector de cobro POS)
    @Query("SELECT p FROM Pedido p WHERE p.mesa IS NOT NULL AND p.estado NOT IN ('PAGADO', 'ANULADO') AND (p.orderSource IS NULL OR p.orderSource <> 'QR_TABLE')")
    List<Pedido> findActivosEnMesas();

    // Las cuentas abiertas son compartidas entre cajas hasta que se registra el cobro.
    @Query("""
            SELECT COUNT(p) > 0 FROM Pedido p
            WHERE p.fechaHoraApertura <= :closedAt AND p.estado NOT IN ('PAGADO', 'ANULADO')
              AND (p.tipoPedido = 'VENTA_RAPIDA' OR
                   (p.mesa IS NOT NULL AND (p.orderSource IS NULL OR p.orderSource <> 'QR_TABLE')))
            """)
    boolean hasUnpaidAccountsAt(@Param("closedAt") LocalDateTime closedAt);

    List<Pedido> findByFechaHoraAperturaBetween(LocalDateTime inicio, LocalDateTime fin);

    // Ventas rápidas (sin mesa) aún no cobradas ni anuladas
    @Query("SELECT p FROM Pedido p WHERE p.tipoPedido = 'VENTA_RAPIDA' AND p.estado NOT IN ('PAGADO', 'ANULADO') ORDER BY p.fechaHoraApertura DESC")
    List<Pedido> findVentasRapidasPendientes();
}
