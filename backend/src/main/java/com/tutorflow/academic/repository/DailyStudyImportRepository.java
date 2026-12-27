package com.tutorflow.academic.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.DailyStudyImport;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailyStudyImportRepository extends JpaRepository<DailyStudyImport, UUID> {

    Optional<DailyStudyImport> findFirstByTenantIdAndFileSha256OrderByCreatedAtDesc(UUID tenantId, String fileSha256);
}
