package com.percy.cursos.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;

@Repository
public interface BarEventRepository extends JpaRepository<BarEvent, Integer> {
    @Modifying
    @Query("UPDATE BarEvent e SET e.currentAttendance = e.currentAttendance "
            + "WHERE e.id = (SELECT t.event.id FROM TicketTier t WHERE t.id = :tierId)")
    void lockForTicketIssue(@Param("tierId") Integer tierId);

    @Modifying
    @Query("UPDATE BarEvent e SET e.currentAttendance = e.currentAttendance WHERE e.id = :id")
    void lockForManagement(@Param("id") Integer id);

    List<BarEvent> findAllByOrderByEventDateDescStartTimeAsc();
    List<BarEvent> findByStatusOrderByEventDateAscStartTimeAsc(BarEventStatus status);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from BarEvent e where e.eventDate = :date and e.status = :status order by e.startTime, e.id")
    List<BarEvent> lockForGuestAdmission(@Param("date") LocalDate date, @Param("status") BarEventStatus status);

    List<BarEvent> findByEventDateAndStatus(LocalDate eventDate, BarEventStatus status);
}
