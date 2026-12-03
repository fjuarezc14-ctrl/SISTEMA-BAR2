package com.percy.cursos.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.BarEvent;
import com.percy.cursos.model.BarEventStatus;

@Repository
public interface BarEventRepository extends JpaRepository<BarEvent, Integer> {
    List<BarEvent> findAllByOrderByEventDateDescStartTimeAsc();
    List<BarEvent> findByStatusOrderByEventDateAscStartTimeAsc(BarEventStatus status);
    List<BarEvent> findByEventDateAndStatus(LocalDate eventDate, BarEventStatus status);
}
