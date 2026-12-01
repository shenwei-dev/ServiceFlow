package com.serviceflow.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HashEmbeddingProviderTest {

    @Test
    void producesDeterministicNormalizedVectors() {
        HashEmbeddingProvider provider = new HashEmbeddingProvider(128);
        float[] first = provider.embedOne("定影组件 更换 纵向黑带");
        float[] second = provider.embedOne("定影组件 更换 纵向黑带");
        assertThat(first).hasSize(128);
        assertThat(first).containsExactly(second);
        double norm = 0.0;
        for (float value : first) {
            norm += value * value;
        }
        assertThat(Math.sqrt(norm)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
    }

    @Test
    void differentTextProducesDifferentVectorsAndTokens() {
        HashEmbeddingProvider provider = new HashEmbeddingProvider(128);
        assertThat(provider.embedOne("定影组件更换"))
                .isNotEqualTo(provider.embedOne("网络连接失败"));
        assertThat(HashEmbeddingProvider.tokens("定影组件更换"))
                .contains("定影", "影组", "组件", "更换");
        assertThat(provider.embed(List.of("a", "b"))).hasSize(2);
    }
}