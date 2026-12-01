package com.serviceflow.health;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    private final InfrastructureHealthService infrastructureHealthService;

    public HealthController(InfrastructureHealthService infrastructureHealthService) {
        this.infrastructureHealthService = infrastructureHealthService;
    }

    @GetMapping("/api/v1/health")
    public ResponseEntity<HealthResponse> health() {
        HealthResponse body = infrastructureHealthService.check();
        HttpStatus httpStatus = body.status() == HealthStatus.DOWN
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK;
        return ResponseEntity.status(httpStatus).body(body);
    }
}
