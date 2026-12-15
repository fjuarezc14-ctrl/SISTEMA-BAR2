package com.percy.cursos.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReservationDateBlock;

@Repository
public interface ReservationDateBlockRepository extends JpaRepository<ReservationDateBlock, Integer> {

    List<ReservationDateBlock> findByBlockDateAndActiveTrue(LocalDate blockDate);

    List<ReservationDateBlock> findByActiveTrueOrderByBlockDateAsc();

    boolean existsByZoneId(Integer zoneId);

    boolean existsByBlockDateAndZoneIsNullAndActiveTrue(LocalDate blockDate);

    boolean existsByBlockDateAndZoneIdAndActiveTrue(LocalDate blockDate, Integer zoneId);
}
