package com.serviceflow.dispatch;


public final class DispatchEnums {

    private DispatchEnums() {
    }

    public enum DispatchMode { AUTO, MANUAL }

    public enum AssignmentStatus { ASSIGNED, ACCEPTED, REJECTED, REASSIGNED, CANCELLED }
}
