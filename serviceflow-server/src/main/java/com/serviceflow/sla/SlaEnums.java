package com.serviceflow.sla;


public final class SlaEnums {

    private SlaEnums() {
    }

    public enum SlaStatus { ON_TIME, MET, BREACHED, PAUSED, RESOLVED }

    public enum PauseType { PARTS, CUSTOMER, OTHER }

    public enum SlaEventType {
        START, RESPONSE, RESOLUTION, PAUSE, RESUME,
        RESPONSE_TIMEOUT, RESOLUTION_TIMEOUT, WARNING, ESCALATION
    }
}
