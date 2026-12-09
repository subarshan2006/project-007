package com.tutorflow.student.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.student.domain.Student;
import com.tutorflow.student.domain.StudentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StudentRepository extends JpaRepository<Student, UUID>, JpaSpecificationExecutor<Student> {
    Optional<Student> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Student> findByTenantIdAndIdIn(UUID tenantId, Collection<UUID> ids);

    List<Student> findByTenantIdOrderByFullNameAsc(UUID tenantId);

    List<Student> findByTenantIdAndStatusAndJoiningDateLessThanEqualOrderByFullNameAsc(
            UUID tenantId,
            StudentStatus status,
            LocalDate periodEnd
    );

    long countByTenantId(UUID tenantId);

    long countByTenantIdAndStatus(UUID tenantId, StudentStatus status);

    boolean existsByTenantIdAndAdmissionNumberIgnoreCase(UUID tenantId, String admissionNumber);

    boolean existsByTenantIdAndAdmissionNumberIgnoreCaseAndIdNot(
            UUID tenantId,
            String admissionNumber,
            UUID excludedId
    );

    @Query(
            value = """
                    SELECT s.id
                    FROM students s
                    WHERE s.tenant_id = :tenantId
                      AND EXISTS (
                          SELECT 1
                          FROM jsonb_array_elements_text(s.subjects) AS subj
                          WHERE LOWER(subj) LIKE :subjectPattern
                      )
                    """,
            nativeQuery = true
    )
    List<UUID> findIdsByTenantIdAndSubjectLike(
            @Param("tenantId") UUID tenantId,
            @Param("subjectPattern") String subjectPattern
    );
}
