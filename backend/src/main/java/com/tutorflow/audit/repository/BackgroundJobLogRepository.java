package com.tutorflow.audit.repository;

import java.util.UUID;

import com.tutorflow.audit.domain.BackgroundJobLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BackgroundJobLogRepository extends JpaRepository<BackgroundJobLog, UUID> {
}
