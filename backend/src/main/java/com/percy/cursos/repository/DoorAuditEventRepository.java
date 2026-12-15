package com.percy.cursos.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.DoorAuditEvent;

@Repository
public interface DoorAuditEventRepository extends JpaRepository<DoorAuditEvent, Integer> {
    List<DoorAuditEvent> findTop100ByOrderByCreatedAtDesc();
}
