package com.percy.cursos.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Anulacion;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.Compra;
import com.percy.cursos.model.IssuedTicket;
import com.percy.cursos.model.Merma;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.TableSession;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Venta;
import jakarta.persistence.EntityManager;

@Repository
public class ReportQueries {
    private final EntityManager entityManager;

    public ReportQueries(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public List<Venta> sales(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(Venta.class, """
                SELECT v FROM Venta v
                LEFT JOIN FETCH v.cashRegister LEFT JOIN FETCH v.usuario LEFT JOIN FETCH v.pedido
                WHERE v.estado = 'EMITIDA' AND v.fechaHoraEmision >= :from AND v.fechaHoraEmision < :to
                """, " AND v.cashRegister.id = :registerId", registerId, from, to);
    }

    /** Proyección ligera de cabeceras de venta para evitar hidratación EAGER de entidades asociadas. */
    public List<Object[]> saleHeaders(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(Object[].class, """
                SELECT v.fechaHoraEmision, v.totalVenta FROM Venta v
                WHERE v.estado = 'EMITIDA' AND v.fechaHoraEmision >= :from AND v.fechaHoraEmision < :to
                """, " AND v.cashRegister.id = :registerId", registerId, from, to);
    }

    /** Proyección ligera de ítems vendidos para reportes sin hidratar entidades ni recetas EAGER. */
    public List<Object[]> saleDetailRows(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(Object[].class, """
                SELECT p.id, p.nombre, c.id, c.nombre, d.cantidad, d.subtotal, d.costoUnitario, p.costoReferencial
                FROM DetalleVenta d
                JOIN d.producto p LEFT JOIN p.categoria c
                JOIN d.venta v
                WHERE v.estado = 'EMITIDA' AND v.fechaHoraEmision >= :from AND v.fechaHoraEmision < :to
                """, " AND v.cashRegister.id = :registerId", registerId, from, to);
    }

    public List<TurnoCaja> shifts(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(TurnoCaja.class, """
                SELECT t FROM TurnoCaja t LEFT JOIN FETCH t.cashRegister JOIN FETCH t.usuario
                WHERE t.fechaApertura < :to AND (t.fechaCierre IS NULL OR t.fechaCierre >= :from)
                """, " AND t.cashRegister.id = :registerId", registerId, from, to);
    }

    public List<TableSession> claimedSessions(LocalDateTime from, LocalDateTime to) {
        return inRange(TableSession.class, """
                SELECT s FROM TableSession s JOIN FETCH s.assignedWaiter JOIN FETCH s.mesa
                WHERE s.claimedAt >= :from AND s.claimedAt < :to
                """, "", null, from, to);
    }

    public List<Pedido> tableOrders(LocalDateTime from, LocalDateTime to) {
        return inRange(Pedido.class, """
                SELECT p FROM Pedido p JOIN FETCH p.usuario JOIN FETCH p.mesa LEFT JOIN FETCH p.tableSession
                WHERE p.fechaHoraApertura >= :from AND p.fechaHoraApertura < :to AND p.estado <> 'ANULADO'
                """, "", null, from, to);
    }

    public List<Reservation> reservations(LocalDateTime from, LocalDateTime to) {
        return inRange(Reservation.class, """
                SELECT r FROM Reservation r WHERE r.reservationDateTime >= :from AND r.reservationDateTime < :to
                """, "", null, from, to);
    }

    public List<IssuedTicket> tickets(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(IssuedTicket.class, """
                SELECT t FROM IssuedTicket t JOIN FETCH t.tier tier JOIN FETCH tier.event LEFT JOIN FETCH t.venta sale
                WHERE t.issuedAt >= :from AND t.issuedAt < :to AND t.status <> 'CANCELLED'
                """, " AND sale.cashRegister.id = :registerId", registerId, from, to);
    }

    public List<BarEvent> events(LocalDate from, LocalDate to) {
        return entityManager.createQuery("""
                SELECT e FROM BarEvent e WHERE e.eventDate >= :from AND e.eventDate <= :to ORDER BY e.eventDate, e.startTime
                """, BarEvent.class).setParameter("from", from).setParameter("to", to).getResultList();
    }

    public List<Compra> purchases(LocalDateTime from, LocalDateTime to) {
        return inRange(Compra.class, """
                SELECT c FROM Compra c JOIN FETCH c.proveedor WHERE c.fechaCompra >= :from AND c.fechaCompra < :to
                """, "", null, from, to);
    }

    public List<Merma> losses(LocalDateTime from, LocalDateTime to) {
        return inRange(Merma.class, """
                SELECT m FROM Merma m JOIN FETCH m.producto WHERE m.fechaHora >= :from AND m.fechaHora < :to
                """, "", null, from, to);
    }

    public List<Anulacion> cancellations(LocalDateTime from, LocalDateTime to, Integer registerId) {
        return inRange(Anulacion.class, """
                SELECT a FROM Anulacion a LEFT JOIN FETCH a.producto WHERE a.fechaHora >= :from AND a.fechaHora < :to
                """, """
                 AND EXISTS (
                   SELECT v.id FROM Venta v LEFT JOIN v.pedido p
                   WHERE v.cashRegister.id = :registerId
                     AND (p.id = a.pedidoId OR CONCAT(CONCAT(v.serieComprobante, '-'), v.numeroComprobante) = a.comprobante)
                 )
                """, registerId, from, to);
    }

    private <T> List<T> inRange(Class<T> type, String query, String registerFilter, Integer registerId,
            LocalDateTime from, LocalDateTime to) {
        var statement = entityManager.createQuery(query + (registerId == null ? "" : registerFilter), type)
                .setParameter("from", from)
                .setParameter("to", to);
        if (registerId != null) statement.setParameter("registerId", registerId);
        return statement.getResultList();
    }
}
