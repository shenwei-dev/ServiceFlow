package com.serviceflow.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextChunkerTest {

    @Test
    void chunksRespectSizeAndKeepHeading() {
        KnowledgeProperties properties = new KnowledgeProperties();
        properties.setChunkSize(100);
        properties.setChunkOverlap(10);
        TextChunker chunker = new TextChunker(properties);
        String content = "# 定影组件更换\n"
                + "故障现象：打印出现纵向黑带，底灰明显。\n\n"
                + "原因判断：定影膜磨损或加热辊污染。\n\n"
                + "处理步骤：断电冷却，拆下定影单元，更换定影组件，复原线束并打印测试页。\n\n"
                + "注意事项：禁止带电插拔，废粉清理后密封。\n\n"
                + "补充说明：更换完成后需连续打印三页测试页，确认黑带、底灰与定影牢度均正常，"
                + "再恢复设备外壳并请客户签字验收。";
        List<TextChunker.Chunk> chunks = chunker.chunk(content);
        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.text()).isNotBlank();
            assertThat(chunk.text().length()).isLessThanOrEqualTo(100);
        });
        assertThat(chunks).anySatisfy(chunk -> assertThat(chunk.heading()).isEqualTo("定影组件更换"));
    }

    @Test
    void emptyAndLongContentAreHandled() {
        KnowledgeProperties properties = new KnowledgeProperties();
        properties.setChunkSize(100);
        properties.setChunkOverlap(10);
        TextChunker chunker = new TextChunker(properties);
        assertThat(chunker.chunk("   ")).isEmpty();
        String longText = "A".repeat(450);
        List<TextChunker.Chunk> chunks = chunker.chunk(longText);
        assertThat(chunks).hasSize(5);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.text().length()).isLessThanOrEqualTo(100));
    }
}