package com.percy.cursos.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.ReceiptSeriesCounter;

@Repository
public interface ReceiptSeriesCounterRepository extends JpaRepository<ReceiptSeriesCounter, String> {
}
