package com.serviceflow.quote;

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
public class QuoteController {

    private final QuoteService quoteService;

    public QuoteController(QuoteService quoteService) {
        this.quoteService = quoteService;
    }

    @PostMapping("/work-orders/{id}/quotes")
    @PreAuthorize("hasAuthority('work-order:repair')")
    public QuoteDtos.QuoteResponse create(@PathVariable Long id,
                                          @Valid @RequestBody QuoteDtos.QuoteRequest request) {
        return quoteService.create(id, request);
    }

    @GetMapping("/work-orders/{id}/quotes")
    @PreAuthorize("hasAuthority('work-order:read')")
    public List<QuoteDtos.QuoteResponse> list(@PathVariable Long id) {
        return quoteService.list(id);
    }

    @GetMapping("/quotes/{id}")
    @PreAuthorize("hasAuthority('work-order:read')")
    public QuoteDtos.QuoteResponse get(@PathVariable Long id) {
        return quoteService.get(id);
    }

    @PostMapping("/quotes/{id}/submit")
    @PreAuthorize("hasAuthority('quote:submit')")
    public QuoteDtos.QuoteResponse submit(@PathVariable Long id) {
        return quoteService.submit(id);
    }
}