package com.tutorflow.notification.domain;

/**
 * Provider delivery attempt classification determining immediate completion vs retry backoff.
 */
public enum AttemptOutcome {
    QUEUED,
    ACCEPTED,
    TRANSIENT_FAILURE,
    PERMANENT_FAILURE
}
