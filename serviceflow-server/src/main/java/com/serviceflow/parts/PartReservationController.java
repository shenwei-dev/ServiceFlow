package com.serviceflow.parts;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class PartReservationController {

    private final PartReservationService reservationService;

    public PartReservationController(PartReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping("/work-orders/{id}/part-reservations")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public PartDtos.ReservationResponse reserve(@PathVariable Long id,
                                                @Valid @RequestBody PartDtos.ReserveRequest request) {
        return reservationService.create(id, request);
    }

    @GetMapping("/work-orders/{id}/part-reservations")
    @PreAuthorize("hasAuthority('work-order:read')")
    public List<PartDtos.ReservationResponse> reservations(@PathVariable Long id) {
        return reservationService.list(id);
    }

    @GetMapping("/work-orders/{id}/inventory-movements")
    @PreAuthorize("hasAuthority('work-order:read')")
    public List<PartDtos.MovementResponse> movements(@PathVariable Long id) {
        return reservationService.movements(id);
    }

    @PostMapping("/part-reservations/{id}/consume")
    @PreAuthorize("hasAuthority('spare-part:write')")
    public PartDtos.ReservationResponse consume(@PathVariable Long id,
                                                @RequestBody(required = false) PartDtos.ActionRequest request) {
        return reservationService.consume(id, request == null ? null : request.reason());
    }

    @PostMapping("/part-reservations/{id}/release")
    @PreAuthorize("hasAuthority('spare-part:write')")
    public PartDtos.ReservationResponse release(@PathVariable Long id,
                                                @RequestBody(required = false) PartDtos.ActionRequest request) {
        return reservationService.release(id, request == null ? null : request.reason());
    }

    @PostMapping("/part-reservations/{id}/return")
    @PreAuthorize("hasAuthority('spare-part:write')")
    public PartDtos.ReservationResponse returnPart(@PathVariable Long id,
                                                   @RequestBody(required = false) PartDtos.ActionRequest request) {
        return reservationService.returnPart(id, request == null ? null : request.reason());
    }
}