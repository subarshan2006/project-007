package com.tutorflow.audit.service;

import java.time.Clock;
import java.util.UUID;

import com.tutorflow.audit.domain.BackgroundJobLog;
import com.tutorflow.audit.domain.JobStatus;
import com.tutorflow.audit.repository.BackgroundJobLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records background scheduler executions in {@code background_job_logs} using independent
 * transactions so run history is preserved regardless of downstream business rollbacks.
 */
@Service
public class BackgroundJobService {

    private final BackgroundJobLogRepository repository;
    private final Clock clock;

    public BackgroundJobService(BackgroundJobLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID startJob(UUID tenantId, String jobName) {
        BackgroundJobLog entry = new BackgroundJobLog();
        entry.setTenantId(tenantId);
        entry.setJobName(jobName);
        entry.setStatus(JobStatus.RUNNING);
        return repository.saveAndFlush(entry).getId();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeSuccess(UUID jobId, String summary) {
        repository.findById(jobId).ifPresent(entry -> {
            entry.setStatus(JobStatus.SUCCEEDED);
            entry.setFinishedAt(clock.instant());
            entry.setSummary(summary);
            repository.save(entry);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeFailure(UUID jobId, String errorMessage) {
        repository.findById(jobId).ifPresent(entry -> {
            entry.setStatus(JobStatus.FAILED);
            entry.setFinishedAt(clock.instant());
            entry.setErrorMessage(errorMessage);
            repository.save(entry);
        });
    }
}
