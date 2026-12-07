package com.tutorflow.audit.domain;

public enum OutboxStatus {
    PENDING,
    PROCESSING,
    DISPATCHED,
    FAILED,
    CANCELLED
}
