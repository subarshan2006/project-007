package com.tutorflow.academic.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.SessionUpdateEntry;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionUpdateEntryRepository extends JpaRepository<SessionUpdateEntry, UUID> {
    List<SessionUpdateEntry> findByTenantIdAndSessionUpdateIdOrderByCreatedAtAsc(
            UUID tenantId,
            UUID sessionUpdateId
    );

    List<SessionUpdateEntry> findByTenantIdAndSessionUpdateIdInOrderByCreatedAtAsc(
            UUID tenantId,
            Collection<UUID> sessionUpdateIds
    );

    List<SessionUpdateEntry> findTop50ByTenantIdAndStudentIdOrderByCreatedAtDesc(
            UUID tenantId,
            UUID studentId
    );
}
