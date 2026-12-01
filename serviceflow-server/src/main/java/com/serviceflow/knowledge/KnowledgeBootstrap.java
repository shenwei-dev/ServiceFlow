package com.serviceflow.knowledge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;


@Component
@ConditionalOnProperty(prefix = "serviceflow.knowledge", name = "bootstrap-enabled",
        havingValue = "true", matchIfMissing = true)
public class KnowledgeBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBootstrap.class);

    private final KnowledgeService knowledgeService;

    public KnowledgeBootstrap(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @Override
    public void run(ApplicationArguments args) {
        int indexed = knowledgeService.reindexPending();
        log.info("知识库启动索引完成，indexed={}", indexed);
    }
}