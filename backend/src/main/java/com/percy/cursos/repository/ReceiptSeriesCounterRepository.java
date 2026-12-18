package com.percy.cursos.repository;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReceiptSeriesCounter;

@Repository
public interface ReceiptSeriesCounterRepository extends JpaRepository<ReceiptSeriesCounter, String> {

    @Modifying
    @Query(value = "INSERT INTO receipt_series_counters (serie, last_number, version) VALUES (:serie, :baseline, 0) ON CONFLICT (serie) DO NOTHING", nativeQuery = true)
    void ensureSeriesRow(@Param("serie") String serie, @Param("baseline") int baseline);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReceiptSeriesCounter r WHERE r.serie = :serie")
    Optional<ReceiptSeriesCounter> findBySeriesForUpdate(@Param("serie") String serie);
}
