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

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findLockedByPaymentReference(String paymentReference);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findLockedByQrToken(String qrToken);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r WHERE (r.status = 'PENDING_PAYMENT' AND r.paymentExpiresAt <= :now) "
            + "OR (r.status = 'CONFIRMED' AND r.reservationDateTime <= :now) ORDER BY r.id")
    List<Reservation> findExpirable(@Param("now") LocalDateTime now);

    @Query("SELECT r FROM Reservation r WHERE (r.status = 'PENDING_PAYMENT' AND r.receiptUploadedAt IS NOT NULL)"
            + " OR r.paymentStatus = 'REFUND_PENDING' ORDER BY r.receiptUploadedAt")
    List<Reservation> findAwaitingReview();

    @Modifying
    @Query("UPDATE Reservation r SET r.receiptPath = null WHERE r.receiptUploadedAt <= :before AND r.receiptPath IS NOT NULL")
    void forgetOldReceipts(@Param("before") LocalDateTime before);

    @Modifying
    @Query("UPDATE Reservation r SET r.status = r.status WHERE r.id = :id")
    void lockForCheckIn(@Param("id") Integer id);

    List<Reservation> findByStatusInOrderByReservationDateTimeAsc(List<ReservationStatus> statuses);

    List<Reservation> findAllByOrderByReservationDateTimeAsc();

    // Reservas activas que ocupan una mesa (como mesa principal o dentro de assignedTables) en [from, to]
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN r.assignedTables t "
            + "WHERE (r.mesa.id = :mesaId OR t.id = :mesaId) "
            + "AND r.status IN ('PENDING_PAYMENT', 'CONFIRMED', 'PARTIAL_CHECKIN', 'COMPLETED_CHECKIN') "
            + "AND r.reservationDateTime >= :from AND r.reservationDateTime <= :to")
    List<Reservation> findOverlappingForTable(
            @Param("mesaId") Integer mesaId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    // Reservas activas en una ventana horaria para calcular mesas disponibles
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN FETCH r.assignedTables "
            + "WHERE (r.mesa IS NOT NULL OR SIZE(r.assignedTables) > 0) "
            + "AND r.status IN ('PENDING_PAYMENT', 'CONFIRMED', 'PARTIAL_CHECKIN', 'COMPLETED_CHECKIN') "
            + "AND r.reservationDateTime >= :from AND r.reservationDateTime <= :to")
    List<Reservation> findActiveTableReservationsBetween(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    // Búsqueda rápida en puerta por código, nombre de contacto, teléfono, invitado o DNI
    @Query("SELECT DISTINCT r FROM Reservation r LEFT JOIN r.guests g "
            + "WHERE LOWER(r.reservationCode) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' "
            + "OR LOWER(r.contactName) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' "
            + "OR LOWER(r.contactPhone) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' "
            + "OR LOWER(g.guestName) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' "
            + "OR LOWER(g.documentNumber) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' "
            + "ORDER BY r.reservationDateTime ASC")
    List<Reservation> searchDoorReservations(@Param("q") String query);

    @Modifying
    @Query("UPDATE Reservation r SET r.zonePreference = :newName WHERE LOWER(r.zonePreference) = LOWER(:oldName)")
    int renameZonePreference(@Param("oldName") String oldName, @Param("newName") String newName);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE LOWER(r.zonePreference) = LOWER(:zoneName) "
            + "AND r.status IN ('PENDING_PAYMENT', 'PENDING_APPROVAL', 'CONFIRMED', 'PARTIAL_CHECKIN')")
    long countActiveByZoneName(@Param("zoneName") String zoneName);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.reservationDateTime >= :from AND r.reservationDateTime <= :to "
            + "AND r.status IN ('PENDING_PAYMENT', 'PENDING_APPROVAL', 'CONFIRMED', 'PARTIAL_CHECKIN')")
    long countActiveForDate(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    @Query("SELECT COUNT(r) FROM Reservation r WHERE r.reservationDateTime >= :from AND r.reservationDateTime <= :to "
            + "AND r.status IN ('PENDING_PAYMENT', 'PENDING_APPROVAL', 'CONFIRMED', 'PARTIAL_CHECKIN') "
            + "AND LOWER(r.zonePreference) = LOWER(:zoneName)")
    long countActiveForDateAndZone(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("zoneName") String zoneName);
}
