package com.serviceflow.workorder;


public enum WorkOrderStatus {
    PENDING_TRIAGE,
    PENDING_ASSIGNMENT,
    ASSIGNED,
    ACCEPTED,
    DIAGNOSING,
    PENDING_PARTS,
    PENDING_QUOTE_APPROVAL,
    REPAIRING,
    PENDING_ACCEPTANCE,
    COMPLETED,
    CLOSED,
    CANCELLED
}
