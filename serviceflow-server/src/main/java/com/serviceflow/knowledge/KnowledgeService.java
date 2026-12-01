package com.serviceflow.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.audit.AuditService;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.knowledge.entity.KnowledgeChunkEntity;
import com.serviceflow.knowledge.entity.KnowledgeDocumentEntity;
import com.serviceflow.knowledge.entity.KnowledgeQueryLogEntity;
import com.serviceflow.knowledge.mapper.KnowledgeChunkMapper;
import com.serviceflow.knowledge.mapper.KnowledgeDocumentMapper;
import com.serviceflow.knowledge.mapper.KnowledgeQueryLogMapper;
import com.serviceflow.shared.api.PageResponse;
import com.serviceflow.shared.api.PageSpec;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import com.serviceflow.shared.util.Times;
import com.serviceflow.workorder.BusinessNumberGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);
    private static final String REFUSAL = "知识库中没有足够依据回答该问题。";
    private static final int MAX_TOP_K = 20;

    private final KnowledgeDocumentMapper documentMapper;
    private final KnowledgeChunkMapper chunkMapper;
    private final KnowledgeQueryLogMapper queryLogMapper;
    private final TextChunker chunker;
    private final EmbeddingProvider embeddingProvider;
    private final KnowledgeVectorStore vectorStore;
    private final KnowledgeAnswerGenerator answerGenerator;
    private final KnowledgeProperties properties;
    private final KnowledgeAiProperties aiProperties;
    private final PageSpec pageSpec;
    private final BusinessNumberGenerator numberGenerator;
    private final DataScopeResolver dataScope;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public KnowledgeService(KnowledgeDocumentMapper documentMapper,
                            KnowledgeChunkMapper chunkMapper,
                            KnowledgeQueryLogMapper queryLogMapper,
                            TextChunker chunker,
                            EmbeddingProvider embeddingProvider,
                            KnowledgeVectorStore vectorStore,
                            KnowledgeAnswerGenerator answerGenerator,
                            KnowledgeProperties properties,
                            KnowledgeAiProperties aiProperties,
                            PageSpec pageSpec,
                            BusinessNumberGenerator numberGenerator,
                            DataScopeResolver dataScope,
                            ObjectMapper objectMapper,
                            AuditService auditService,
                            PlatformTransactionManager transactionManager) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.queryLogMapper = queryLogMapper;
        this.chunker = chunker;
        this.embeddingProvider = embeddingProvider;
        this.vectorStore = vectorStore;
        this.answerGenerator = answerGenerator;
        this.properties = properties;
        this.aiProperties = aiProperties;
        this.pageSpec = pageSpec;
        this.numberGenerator = numberGenerator;
        this.dataScope = dataScope;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public KnowledgeDtos.DocumentResponse create(KnowledgeDtos.CreateDocumentRequest request) {
        AuthenticatedUser user = dataScope.current();
        String docType = KnowledgeEnums.canonical(KnowledgeEnums.DocType.class,
                request.docType(), "docType").name();
        String content = normalizeContent(request.content());
        if (content.isEmpty()) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED, "content 不能为空");
        }
        String title = request.title().trim();
        String region = trimToNull(request.regionCode());
        if (region != null && !user.allRegions() && !user.regions().contains(region)) {
            throw new ServiceFlowException(ErrorCode.FORBIDDEN, "不能维护数据范围外区域的知识文档");
        }
        String category = trimToNull(request.category());
        String docNoInput = trimToNull(request.docNo());
        if (docNoInput != null && !docNoInput.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED,
                    "docNo 只允许字母、数字、下划线和短横线，最长 64");
        }
        String sourceType = trimToNull(request.sourceType());
        String normalizedSource = sourceType == null ? "TEXT"
                : sourceType.toUpperCase(Locale.ROOT);
        String contentHash = sha256(content);
        String idempotencyKey = sha256(String.join("|", docType, title, contentHash,
                nullToEmpty(region), nullToEmpty(category),
                request.productModelId() == null ? "" : request.productModelId().toString(),
                nullToEmpty(docNoInput)));

        KnowledgeDocumentEntity existing = documentMapper.selectOne(
                new LambdaQueryWrapper<KnowledgeDocumentEntity>()
                        .eq(KnowledgeDocumentEntity::getIdempotencyKey, idempotencyKey)
                        .last("LIMIT 1"));
        if (existing != null) {
            if (KnowledgeEnums.DocStatus.ARCHIVED.name().equals(existing.getStatus())
                    || KnowledgeEnums.DocStatus.SUPERSEDED.name().equals(existing.getStatus())) {
                throw new ServiceFlowException(ErrorCode.KNOWLEDGE_INVALID_STATE,
                        "相同内容的历史版本已归档/被替代，请使用新的 docNo 或修改内容");
            }
            if (KnowledgeEnums.DocStatus.FAILED.name().equals(existing.getStatus())
                    || KnowledgeEnums.DocStatus.PENDING.name().equals(existing.getStatus())) {
                indexDocument(existing, true);
            }
            return toResponse(requireDocument(existing.getId()), true);
        }

        String docNo = docNoInput == null
                ? numberGenerator.generate("KD", "KNOWLEDGE_DOC") : docNoInput;
        int version = nextVersion(docNo);
        LocalDateTime now = now();
        KnowledgeDocumentEntity document = new KnowledgeDocumentEntity();
        document.setDocNo(docNo);
        document.setVersion(version);
        document.setTitle(title);
        document.setDocType(docType);
        document.setSourceType(normalizedSource);
        document.setContentHash(contentHash);
        document.setIdempotencyKey(idempotencyKey);
        document.setContent(content);
        document.setSummary(trimToNull(request.summary()));
        document.setRegionCode(region);
        document.setCategory(category);
        document.setProductModelId(request.productModelId());
        document.setStatus(KnowledgeEnums.DocStatus.PENDING.name());
        document.setCurrentFlag(false);
        document.setChunkCount(0);
        document.setEmbeddingModel(embeddingProvider.name());
        document.setEmbeddingDimension(embeddingProvider.dimension());
        document.setCreatedBy(user.username());
        document.setCreatedAt(now);
        document.setUpdatedAt(now);
        try {
            documentMapper.insert(document);
        } catch (DuplicateKeyException ex) {
            KnowledgeDocumentEntity duplicate = documentMapper.selectOne(
                    new LambdaQueryWrapper<KnowledgeDocumentEntity>()
                            .eq(KnowledgeDocumentEntity::getIdempotencyKey, idempotencyKey)
                            .last("LIMIT 1"));
            if (duplicate != null) {
                return toResponse(duplicate, true);
            }
            throw ex;
        }
        try {
            indexDocument(document, true);
        } catch (RuntimeException ex) {
            markFailed(document, ex);
            throw ex;
        }
        KnowledgeDocumentEntity saved = requireDocument(document.getId());
        auditService.recordCurrent("KNOWLEDGE_DOCUMENT_CREATE", "KNOWLEDGE_DOCUMENT",
                String.valueOf(saved.getId()), "SUCCESS",
                Map.of("docNo", saved.getDocNo(), "docType", saved.getDocType(),
                        "title", saved.getTitle()));
        return toResponse(saved, false);
    }

    public KnowledgeDtos.DocumentResponse get(Long documentId) {
        return toResponse(requireInScope(documentId), false);
    }

    public PageResponse<KnowledgeDtos.DocumentResponse> list(int page, int size,
                                                             String status, String docType,
                                                             String keyword) {
        pageSpec.validate(page, size);
        AuthenticatedUser user = dataScope.current();
        LambdaQueryWrapper<KnowledgeDocumentEntity> wrapper = new LambdaQueryWrapper<>();
        if (!user.allRegions()) {
            if (user.regions().isEmpty()) {
                return PageResponse.of(List.of(), page, size, 0);
            }
            wrapper.and(w -> w.isNull(KnowledgeDocumentEntity::getRegionCode)
                    .or().in(KnowledgeDocumentEntity::getRegionCode, user.regions()));
        }
        if (hasText(status)) {
            wrapper.eq(KnowledgeDocumentEntity::getStatus,
                    KnowledgeEnums.canonical(KnowledgeEnums.DocStatus.class, status, "status").name());
        }
        if (hasText(docType)) {
            wrapper.eq(KnowledgeDocumentEntity::getDocType,
                    KnowledgeEnums.canonical(KnowledgeEnums.DocType.class, docType, "docType").name());
        }
        if (hasText(keyword)) {
            wrapper.like(KnowledgeDocumentEntity::getTitle, keyword.trim());
        }
        wrapper.orderByDesc(KnowledgeDocumentEntity::getCreatedAt);
        var result = documentMapper.selectPage(new Page<>(page, size), wrapper);
        List<KnowledgeDtos.DocumentResponse> items = result.getRecords().stream()
                .map(document -> toResponse(document, false)).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public PageResponse<KnowledgeDtos.ChunkResponse> chunks(Long documentId, int page, int size) {
        pageSpec.validate(page, size);
        requireInScope(documentId);
        var result = chunkMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KnowledgeChunkEntity>()
                        .eq(KnowledgeChunkEntity::getDocumentId, documentId)
                        .orderByAsc(KnowledgeChunkEntity::getChunkNo));
        List<KnowledgeDtos.ChunkResponse> items = result.getRecords().stream()
                .map(chunk -> new KnowledgeDtos.ChunkResponse(chunk.getId(), chunk.getChunkNo(),
                        chunk.getHeading(), chunk.getContent(), chunk.getCharCount(),
                        chunk.getStartOffset(), chunk.getEndOffset()))
                .toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public KnowledgeDtos.SearchResponse search(KnowledgeDtos.SearchRequest request) {
        int topK = normalizeTopK(request.topK());
        String docType = hasText(request.docType())
                ? KnowledgeEnums.canonical(KnowledgeEnums.DocType.class,
                request.docType(), "docType").name() : null;
        String query = request.query().trim();
        List<KnowledgeDtos.SearchHit> hits = searchInternal(query, topK, docType);
        return new KnowledgeDtos.SearchResponse(query, topK, hits);
    }

    public KnowledgeDtos.AskResponse ask(KnowledgeDtos.AskRequest request) {
        long started = System.nanoTime();
        String question = request.question().trim();
        int topK = normalizeTopK(request.topK());
        String docType = hasText(request.docType())
                ? KnowledgeEnums.canonical(KnowledgeEnums.DocType.class,
                request.docType(), "docType").name() : null;
        List<KnowledgeDtos.SearchHit> hits = searchInternal(question, topK, docType);
        boolean refused = hits.isEmpty()
                || hits.get(0).score().doubleValue() < properties.getMinScore();
        String answer;
        String mode;
        List<KnowledgeDtos.Citation> citations;
        if (refused) {
            answer = REFUSAL;
            mode = KnowledgeEnums.QueryMode.REFUSAL.name();
            citations = List.of();
        } else {
            KnowledgeAnswerGenerator.AnswerResult generated =
                    answerGenerator.generate(question, hits);
            answer = generated.text();
            mode = generated.mode();
            citations = hits.stream().limit(5).map(this::toCitation).toList();
        }
        int latencyMs = (int) Math.min(Integer.MAX_VALUE,
                (System.nanoTime() - started) / 1_000_000L);
        String queryNo = numberGenerator.generate("KQ", "KNOWLEDGE_QUERY");
        logQuery(queryNo, question, mode, answer, citations, hits, refused, latencyMs);
        return new KnowledgeDtos.AskResponse(queryNo, question, answer, mode,
                aiProperties.isEnabled(), refused, citations, latencyMs);
    }

    public KnowledgeDtos.DocumentResponse reindex(Long documentId) {
        KnowledgeDocumentEntity document = requireInScope(documentId);
        if (KnowledgeEnums.DocStatus.ARCHIVED.name().equals(document.getStatus())
                || KnowledgeEnums.DocStatus.SUPERSEDED.name().equals(document.getStatus())) {
            throw new ServiceFlowException(ErrorCode.KNOWLEDGE_INVALID_STATE,
                    "已归档或被替代的文档不能重建索引");
        }
        try {
            indexDocument(document, Boolean.TRUE.equals(document.getCurrentFlag()));
        } catch (RuntimeException ex) {
            markFailed(document, ex);
            throw ex;
        }
        auditService.recordCurrent("KNOWLEDGE_DOCUMENT_REINDEX", "KNOWLEDGE_DOCUMENT",
                String.valueOf(documentId), "SUCCESS", Map.of("docNo", document.getDocNo()));
        return toResponse(requireDocument(documentId), false);
    }

    public KnowledgeDtos.DocumentResponse archive(Long documentId) {
        KnowledgeDocumentEntity document = requireInScope(documentId);
        if (KnowledgeEnums.DocStatus.ARCHIVED.name().equals(document.getStatus())) {
            return toResponse(document, true);
        }
        document.setStatus(KnowledgeEnums.DocStatus.ARCHIVED.name());
        document.setCurrentFlag(false);
        document.setUpdatedAt(now());
        documentMapper.updateById(document);
        try {
            vectorStore.deleteDocument(documentId);
        } catch (RuntimeException ex) {
            log.warn("归档文档时删除向量失败，搜索会按文档状态过滤，documentId={}",
                    documentId, ex);
        }
        auditService.recordCurrent("KNOWLEDGE_DOCUMENT_ARCHIVE", "KNOWLEDGE_DOCUMENT",
                String.valueOf(documentId), "SUCCESS", Map.of("docNo", document.getDocNo()));
        return toResponse(document, false);
    }

    public PageResponse<KnowledgeDtos.QueryLogResponse> queryLogs(int page, int size) {
        pageSpec.validate(page, size);
        var result = queryLogMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<KnowledgeQueryLogEntity>()
                        .orderByDesc(KnowledgeQueryLogEntity::getId));
        List<KnowledgeDtos.QueryLogResponse> items = result.getRecords().stream()
                .map(item -> new KnowledgeDtos.QueryLogResponse(item.getId(), item.getQueryNo(),
                        item.getUsername(), item.getQuestion(), item.getMode(), item.getAnswer(),
                        item.getCitationCount(), item.getTopScore(), item.getRefused(),
                        item.getLatencyMs(), Times.toInstantUtc(item.getCreatedAt())))
                .toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    public int reindexPending() {
        List<KnowledgeDocumentEntity> pending = documentMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDocumentEntity>()
                        .in(KnowledgeDocumentEntity::getStatus,
                                KnowledgeEnums.DocStatus.PENDING.name(),
                                KnowledgeEnums.DocStatus.FAILED.name())
                        .orderByAsc(KnowledgeDocumentEntity::getId)
                        .last("LIMIT 100"));
        int indexed = 0;
        for (KnowledgeDocumentEntity document : pending) {
            try {
                indexDocument(document, Boolean.TRUE.equals(document.getCurrentFlag()));
                indexed++;
            } catch (RuntimeException ex) {
                markFailed(document, ex);
                log.error("知识文档重建索引失败，documentId={}", document.getId(), ex);
            }
        }
        return indexed;
    }

    private void indexDocument(KnowledgeDocumentEntity document, boolean promote) {
        List<TextChunker.Chunk> chunks = chunker.chunk(document.getContent());
        if (chunks.isEmpty()) {
            throw new ServiceFlowException(ErrorCode.KNOWLEDGE_INVALID_STATE,
                    "文档切片结果为空，无法建立索引");
        }
        List<String> texts = chunks.stream().map(TextChunker.Chunk::text).toList();
        List<float[]> embeddings = embeddingProvider.embed(texts);
        if (embeddings.size() != chunks.size()) {
            throw new ServiceFlowException(ErrorCode.AI_UNAVAILABLE,
                    "向量条数与切片数量不一致");
        }
        LocalDateTime now = now();
        List<Long> chunkIds = new ArrayList<>();
        transactionTemplate.executeWithoutResult(status -> {
            chunkMapper.delete(new LambdaQueryWrapper<KnowledgeChunkEntity>()
                    .eq(KnowledgeChunkEntity::getDocumentId, document.getId()));
            for (int i = 0; i < chunks.size(); i++) {
                TextChunker.Chunk chunk = chunks.get(i);
                KnowledgeChunkEntity entity = new KnowledgeChunkEntity();
                entity.setDocumentId(document.getId());
                entity.setChunkNo(i + 1);
                entity.setHeading(chunk.heading());
                entity.setContent(chunk.text());
                entity.setCharCount(chunk.text().length());
                entity.setContentHash(sha256(chunk.text()));
                entity.setStartOffset(chunk.startOffset());
                entity.setEndOffset(chunk.endOffset());
                entity.setCreatedAt(now);
                chunkMapper.insert(entity);
                chunkIds.add(entity.getId());
            }
            document.setStatus(KnowledgeEnums.DocStatus.PENDING.name());
            document.setChunkCount(chunks.size());
            document.setEmbeddingModel(embeddingProvider.name());
            document.setEmbeddingDimension(embeddingProvider.dimension());
            document.setErrorMessage(null);
            document.setUpdatedAt(now);
            documentMapper.updateById(document);
        });

        List<KnowledgeVectorStore.ChunkVector> vectors = new ArrayList<>();
        for (int i = 0; i < chunkIds.size(); i++) {
            vectors.add(new KnowledgeVectorStore.ChunkVector(chunkIds.get(i), embeddings.get(i)));
        }
        try {
            vectorStore.replaceDocument(document.getId(),
                    new KnowledgeVectorStore.VectorMetadata(document.getDocType(),
                            document.getRegionCode(), document.getCategory(),
                            document.getProductModelId(), embeddingProvider.name()),
                    vectors);
        } catch (RuntimeException ex) {
            markFailed(document, ex);
            throw ex;
        }

        transactionTemplate.executeWithoutResult(status -> {
            LocalDateTime indexedAt = now();
            document.setStatus(KnowledgeEnums.DocStatus.INDEXED.name());
            document.setIndexedAt(indexedAt);
            document.setUpdatedAt(indexedAt);
            if (promote) {
                documentMapper.update(null, new LambdaUpdateWrapper<KnowledgeDocumentEntity>()
                        .eq(KnowledgeDocumentEntity::getDocNo, document.getDocNo())
                        .ne(KnowledgeDocumentEntity::getId, document.getId())
                        .eq(KnowledgeDocumentEntity::getCurrentFlag, true)
                        .set(KnowledgeDocumentEntity::getStatus,
                                KnowledgeEnums.DocStatus.SUPERSEDED.name())
                        .set(KnowledgeDocumentEntity::getCurrentFlag, false)
                        .set(KnowledgeDocumentEntity::getUpdatedAt, indexedAt));
                document.setCurrentFlag(true);
            }
            documentMapper.updateById(document);
        });

        if (promote) {
            List<KnowledgeDocumentEntity> superseded = documentMapper.selectList(
                    new LambdaQueryWrapper<KnowledgeDocumentEntity>()
                            .eq(KnowledgeDocumentEntity::getDocNo, document.getDocNo())
                            .ne(KnowledgeDocumentEntity::getId, document.getId())
                            .eq(KnowledgeDocumentEntity::getStatus,
                                    KnowledgeEnums.DocStatus.SUPERSEDED.name()));
            for (KnowledgeDocumentEntity old : superseded) {
                try {
                    vectorStore.deleteDocument(old.getId());
                } catch (RuntimeException ex) {
                    log.warn("删除被替代文档向量失败，documentId={}", old.getId(), ex);
                }
            }
        }
    }

    private List<KnowledgeDtos.SearchHit> searchInternal(String query, int topK, String docType) {
        float[] queryVector = embeddingProvider.embedOne(query);
        
        int candidateLimit = Math.min(500, Math.max(topK * 10, 50));
        List<KnowledgeVectorStore.VectorMatch> matches = vectorStore.search(queryVector,
                embeddingProvider.name(), docType, candidateLimit);
        if (matches.isEmpty()) {
            return List.of();
        }
        Set<Long> chunkIds = new LinkedHashSet<>();
        Set<Long> documentIds = new LinkedHashSet<>();
        for (KnowledgeVectorStore.VectorMatch match : matches) {
            chunkIds.add(match.chunkId());
            documentIds.add(match.documentId());
        }
        Map<Long, KnowledgeChunkEntity> chunkMap = new LinkedHashMap<>();
        for (KnowledgeChunkEntity chunk : chunkMapper.selectBatchIds(chunkIds)) {
            chunkMap.put(chunk.getId(), chunk);
        }
        Map<Long, KnowledgeDocumentEntity> documentMap = new LinkedHashMap<>();
        for (KnowledgeDocumentEntity document : documentMapper.selectBatchIds(documentIds)) {
            documentMap.put(document.getId(), document);
        }
        AuthenticatedUser user = dataScope.current();
        List<KnowledgeDtos.SearchHit> hits = new ArrayList<>();
        int citation = 1;
        for (KnowledgeVectorStore.VectorMatch match : matches) {
            KnowledgeChunkEntity chunk = chunkMap.get(match.chunkId());
            KnowledgeDocumentEntity document = documentMap.get(match.documentId());
            if (chunk == null || document == null) {
                continue;
            }
            if (!KnowledgeEnums.DocStatus.INDEXED.name().equals(document.getStatus())
                    || !Boolean.TRUE.equals(document.getCurrentFlag())) {
                continue;
            }
            if (docType != null && !docType.equals(document.getDocType())) {
                continue;
            }
            if (!canAccessRegion(user, document.getRegionCode())) {
                continue;
            }
            double score = Math.max(0.0, match.score());
            
            if (score < properties.getMinScore()) {
                continue;
            }
            if (!hasLexicalOverlap(query, chunk.getContent())) {
                continue;
            }
            hits.add(new KnowledgeDtos.SearchHit("C" + citation++, chunk.getId(),
                    document.getId(), document.getDocNo(), document.getVersion(),
                    document.getTitle(), document.getDocType(), chunk.getChunkNo(),
                    chunk.getHeading(), chunk.getContent(), score(score)));
            if (hits.size() >= topK) {
                break;
            }
        }
        return hits;
    }

    



    private boolean hasLexicalOverlap(String query, String content) {
        if (!embeddingProvider.name().startsWith("hash-")) {
            return true;
        }
        Set<String> queryTokens = new java.util.HashSet<>(HashEmbeddingProvider.tokens(query));
        if (queryTokens.isEmpty()) {
            return false;
        }
        boolean sharedSingle = false;
        for (String token : HashEmbeddingProvider.tokens(content)) {
            if (!queryTokens.contains(token)) {
                continue;
            }
            if (token.length() >= 2) {
                return true;
            }
            sharedSingle = true;
        }
        return sharedSingle && queryTokens.size() == 1;
    }

    private KnowledgeDtos.Citation toCitation(KnowledgeDtos.SearchHit hit) {
        String snippet = hit.content().replaceAll("\\s+", " ").trim();
        if (snippet.length() > 500) {
            snippet = snippet.substring(0, 500) + "...";
        }
        return new KnowledgeDtos.Citation(hit.citationId(), hit.documentId(), hit.docNo(),
                hit.version(), hit.title(), hit.docType(), hit.chunkNo(), hit.heading(),
                snippet, hit.score());
    }

    private void logQuery(String queryNo, String question, String mode, String answer,
                          List<KnowledgeDtos.Citation> citations,
                          List<KnowledgeDtos.SearchHit> hits, boolean refused, int latencyMs) {
        try {
            KnowledgeQueryLogEntity entity = new KnowledgeQueryLogEntity();
            entity.setQueryNo(queryNo);
            AuthenticatedUser user = dataScope.current();
            entity.setUserId(user.userId());
            entity.setUsername(user.username());
            entity.setQuestion(truncate(question, 2000));
            entity.setMode(mode);
            entity.setAnswer(answer);
            entity.setCitationCount(citations.size());
            entity.setTopScore(hits.isEmpty() ? null : hits.get(0).score());
            entity.setRefused(refused);
            entity.setLatencyMs(latencyMs);
            List<Long> documentIds = new ArrayList<>();
            for (KnowledgeDtos.SearchHit hit : hits.stream().limit(5).toList()) {
                if (!documentIds.contains(hit.documentId())) {
                    documentIds.add(hit.documentId());
                }
            }
            entity.setDocumentIdsJson(objectMapper.writeValueAsString(documentIds));
            entity.setCreatedAt(now());
            queryLogMapper.insert(entity);
        } catch (JsonProcessingException ex) {
            log.warn("知识问答日志序列化失败，queryNo={}", queryNo, ex);
        } catch (RuntimeException ex) {
            log.warn("知识问答日志写入失败，queryNo={}", queryNo, ex);
        }
    }

    private KnowledgeDocumentEntity requireInScope(Long documentId) {
        KnowledgeDocumentEntity document = requireDocument(documentId);
        if (!canAccessRegion(dataScope.current(), document.getRegionCode())) {
            throw new ServiceFlowException(ErrorCode.NOT_FOUND, "知识文档不存在");
        }
        return document;
    }

    private KnowledgeDocumentEntity requireDocument(Long documentId) {
        KnowledgeDocumentEntity document = documentMapper.selectById(documentId);
        if (document == null) {
            throw new ServiceFlowException(ErrorCode.KNOWLEDGE_NOT_FOUND, "知识文档不存在");
        }
        return document;
    }

    private int nextVersion(String docNo) {
        KnowledgeDocumentEntity latest = documentMapper.selectOne(
                new LambdaQueryWrapper<KnowledgeDocumentEntity>()
                        .eq(KnowledgeDocumentEntity::getDocNo, docNo)
                        .orderByDesc(KnowledgeDocumentEntity::getVersion)
                        .last("LIMIT 1"));
        return latest == null ? 1 : latest.getVersion() + 1;
    }

    private int normalizeTopK(Integer topK) {
        int value = topK == null ? properties.getDefaultTopK() : topK;
        return Math.max(1, Math.min(MAX_TOP_K, value));
    }

    private void markFailed(KnowledgeDocumentEntity document, RuntimeException ex) {
        document.setStatus(KnowledgeEnums.DocStatus.FAILED.name());
        document.setErrorMessage(truncate(ex.getMessage(), 1000));
        document.setUpdatedAt(now());
        try {
            documentMapper.updateById(document);
        } catch (RuntimeException dbEx) {
            log.error("更新知识文档失败状态失败，documentId={}", document.getId(), dbEx);
        }
    }

    private KnowledgeDtos.DocumentResponse toResponse(KnowledgeDocumentEntity document,
                                                      boolean idempotent) {
        return new KnowledgeDtos.DocumentResponse(document.getId(), document.getDocNo(),
                document.getVersion(), document.getTitle(), document.getDocType(),
                document.getSourceType(), document.getStatus(),
                Boolean.TRUE.equals(document.getCurrentFlag()), document.getChunkCount(),
                document.getEmbeddingModel(), document.getEmbeddingDimension(),
                document.getRegionCode(), document.getCategory(), document.getProductModelId(),
                document.getSummary(), document.getContentHash(), document.getCreatedBy(),
                Times.toInstantUtc(document.getCreatedAt()),
                Times.toInstantUtc(document.getIndexedAt()), document.getErrorMessage(),
                idempotent);
    }

    private static boolean canAccessRegion(AuthenticatedUser user, String regionCode) {
        return user.allRegions() || regionCode == null || user.regions().contains(regionCode);
    }

    private static String normalizeContent(String content) {
        if (content == null) {
            return "";
        }
        return content.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static BigDecimal score(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                builder.append(String.format("%02x", item));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}