package com.tutorflow.student.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.student.domain.StudentGuardian;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StudentGuardianRepository extends JpaRepository<StudentGuardian, UUID> {
    List<StudentGuardian> findByTenantIdAndStudentIdOrderByPrimaryContactDescCreatedAtAsc(UUID tenantId, UUID studentId);

    List<StudentGuardian> findByTenantIdAndGuardianIdOrderByCreatedAtAsc(UUID tenantId, UUID guardianId);

    List<StudentGuardian> findByTenantIdAndStudentIdIn(UUID tenantId, Collection<UUID> studentIds);

    List<StudentGuardian> findByTenantIdAndGuardianIdIn(UUID tenantId, Collection<UUID> guardianIds);

    Optional<StudentGuardian> findByTenantIdAndStudentIdAndGuardianId(UUID tenantId, UUID studentId, UUID guardianId);
}
