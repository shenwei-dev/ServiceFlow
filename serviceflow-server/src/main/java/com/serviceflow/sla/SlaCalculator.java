package com.serviceflow.sla;

import java.time.LocalDateTime;


public final class SlaCalculator {

    private SlaCalculator() {
    }

    public static LocalDateTime responseDue(LocalDateTime submittedAt, long responseMinutes) {
        return submittedAt.plusMinutes(responseMinutes);
    }

    public static LocalDateTime resolutionDue(LocalDateTime submittedAt, long resolutionMinutes) {
        return submittedAt.plusMinutes(resolutionMinutes);
    }

    
    public static LocalDateTime extendResolutionDue(LocalDateTime currentDue, long pausedSeconds) {
        return currentDue.plusSeconds(Math.max(0, pausedSeconds));
    }

    
    public static boolean isBreached(LocalDateTime dueAt, LocalDateTime now) {
        return now.isAfter(dueAt);
    }
}
