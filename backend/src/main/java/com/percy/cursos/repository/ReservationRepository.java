package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationStatus;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Integer> {

    Optional<Reservation> findByReservationCodeIgnoreCase(String reservationCode);

    Optional<Reservation> findByReservationCodeIgnoreCaseAndContactPhone(String reservationCode, String contactPhone);

    boolean existsByContactPhoneAndReservationDateTimeBetweenAndStatusIn(
            String contactPhone,
            LocalDateTime from,
            LocalDateTime to,
            List<ReservationStatus> statuses);

    Optional<Reservation> findByQrToken(String qrToken);

    @Modifying
    @Query("UPDATE Reservation r SET r.status = r.status WHERE r.id = :id")
    void lockForCheckIn(@Param("id") Integer id);

    List<Reservation> findByStatusInOrderByReservationDateTimeAsc(List<ReservationStatus> statuses);

    List<Reservation> findAllByOrderByReservationDateTimeAsc();

    // Reservas activas que ocupan una mesa (como mesa principal o dentro de assignedTables) en [from, to]
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN r.assignedTables t "
            + "WHERE (r.mesa.id = :mesaId OR t.id = :mesaId) "
            + "AND r.status IN ('CONFIRMED', 'PARTIAL_CHECKIN', 'COMPLETED_CHECKIN') "
            + "AND r.reservationDateTime >= :from AND r.reservationDateTime <= :to")
    List<Reservation> findOverlappingForTable(
            @Param("mesaId") Integer mesaId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    // Reservas activas en una ventana horaria para calcular mesas disponibles
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN FETCH r.assignedTables "
            + "WHERE (r.mesa IS NOT NULL OR SIZE(r.assignedTables) > 0) "
            + "AND r.status IN ('CONFIRMED', 'PARTIAL_CHECKIN', 'COMPLETED_CHECKIN') "
            + "AND r.reservationDateTime >= :from AND r.reservationDateTime <= :to")
    List<Reservation> findActiveTableReservationsBetween(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    // Búsqueda rápida en puerta por código, nombre de contacto, teléfono, invitado o DNI
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN r.guests g "
            + "WHERE LOWER(r.reservationCode) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "OR LOWER(r.contactName) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "OR LOWER(r.contactPhone) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "OR LOWER(g.guestName) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "OR LOWER(g.documentNumber) LIKE LOWER(CONCAT('%', :q, '%')) "
            + "ORDER BY r.reservationDateTime ASC")
    List<Reservation> searchDoorReservations(@Param("q") String query);
}
