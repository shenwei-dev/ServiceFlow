package com.serviceflow.knowledge;

import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgVectorStoreTest {

    @Test
    void unavailablePgVectorIsMappedToServiceUnavailable() {
        KnowledgeProperties properties = new KnowledgeProperties();
        properties.getPgvector().setUrl("jdbc:postgresql://127.0.0.1:1/serviceflow_knowledge");
        properties.getPgvector().setUsername("serviceflow");
        properties.getPgvector().setPassword("unused");
        PgVectorStore store = new PgVectorStore(properties);
        try {
            assertThatThrownBy(() -> store.search(new float[]{1.0f},
                    "hash-ngram-v1-384", null, 1))
                    .isInstanceOf(ServiceFlowException.class)
                    .satisfies(exception -> assertThat(
                            ((ServiceFlowException) exception).errorCode())
                            .isEqualTo(ErrorCode.KNOWLEDGE_UNAVAILABLE));
        } finally {
            store.close();
        }
    }
}