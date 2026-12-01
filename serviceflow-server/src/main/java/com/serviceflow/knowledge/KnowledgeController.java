package com.serviceflow.knowledge;

import com.serviceflow.shared.api.PageResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    private final KnowledgeService knowledgeService;

    public KnowledgeController(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @PostMapping("/documents")
    @PreAuthorize("hasAuthority('knowledge:write')")
    public KnowledgeDtos.DocumentResponse create(
            @Valid @RequestBody KnowledgeDtos.CreateDocumentRequest request) {
        return knowledgeService.create(request);
    }

    @GetMapping("/documents")
    @PreAuthorize("hasAuthority('knowledge:read')")
    public PageResponse<KnowledgeDtos.DocumentResponse> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String docType,
            @RequestParam(required = false) String keyword) {
        return knowledgeService.list(page, size, status, docType, keyword);
    }

    @GetMapping("/documents/{id}")
    @PreAuthorize("hasAuthority('knowledge:read')")
    public KnowledgeDtos.DocumentResponse get(@PathVariable Long id) {
        return knowledgeService.get(id);
    }

    @GetMapping("/documents/{id}/chunks")
    @PreAuthorize("hasAuthority('knowledge:read')")
    public PageResponse<KnowledgeDtos.ChunkResponse> chunks(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return knowledgeService.chunks(id, page, size);
    }

    @PostMapping("/documents/{id}/reindex")
    @PreAuthorize("hasAuthority('knowledge:write')")
    public KnowledgeDtos.DocumentResponse reindex(@PathVariable Long id) {
        return knowledgeService.reindex(id);
    }

    @DeleteMapping("/documents/{id}")
    @PreAuthorize("hasAuthority('knowledge:write')")
    public KnowledgeDtos.DocumentResponse archive(@PathVariable Long id) {
        return knowledgeService.archive(id);
    }

    @PostMapping("/search")
    @PreAuthorize("hasAuthority('knowledge:search')")
    public KnowledgeDtos.SearchResponse search(
            @Valid @RequestBody KnowledgeDtos.SearchRequest request) {
        return knowledgeService.search(request);
    }

    @PostMapping("/ask")
    @PreAuthorize("hasAuthority('knowledge:search')")
    public KnowledgeDtos.AskResponse ask(
            @Valid @RequestBody KnowledgeDtos.AskRequest request) {
        return knowledgeService.ask(request);
    }

    @GetMapping("/queries")
    @PreAuthorize("hasAuthority('knowledge:write')")
    public PageResponse<KnowledgeDtos.QueryLogResponse> queries(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return knowledgeService.queryLogs(page, size);
    }

    @PostMapping("/reindex-pending")
    @PreAuthorize("hasAuthority('knowledge:write')")
    public ReindexPendingResponse reindexPending() {
        return new ReindexPendingResponse(knowledgeService.reindexPending());
    }

    public record ReindexPendingResponse(int indexed) {
    }
}