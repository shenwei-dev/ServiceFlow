package com.serviceflow.knowledge;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;





@Component
public class TextChunker {

    private static final Pattern BLANK_LINE = Pattern.compile("\\n\\s*\\n");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[。！？!?；;])");
    private static final int HARD_MIN = 80;

    private final int chunkSize;
    private final int overlap;

    public TextChunker(KnowledgeProperties properties) {
        if (properties.getChunkSize() < 100) {
            throw new IllegalArgumentException("serviceflow.knowledge.chunk-size 不能小于 100");
        }
        if (properties.getChunkOverlap() < 0 || properties.getChunkOverlap() >= properties.getChunkSize()) {
            throw new IllegalArgumentException("chunk-overlap 必须大于等于 0 且小于 chunk-size");
        }
        this.chunkSize = properties.getChunkSize();
        this.overlap = properties.getChunkOverlap();
    }

    public List<Chunk> chunk(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            return List.of();
        }
        String text = rawContent.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<Segment> segments = segment(text);
        List<Chunk> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String currentHeading = null;
        int currentStart = -1;
        int currentEnd = -1;
        String lastChunkText = null;

        for (Segment segment : segments) {
            boolean headingChanged = segment.heading() != null
                    && !segment.heading().equals(currentHeading);
            if (headingChanged && current.length() > 0) {
                flush(chunks, current, currentHeading, currentStart, currentEnd);
                lastChunkText = chunks.isEmpty() ? null
                        : chunks.get(chunks.size() - 1).text();
                current.setLength(0);
                currentStart = -1;
                currentEnd = -1;
                lastChunkText = null;
            }
            if (segment.heading() != null) {
                currentHeading = segment.heading();
            }
            String unit = segment.text().trim();
            if (unit.isEmpty()) {
                continue;
            }
            if (unit.length() > chunkSize) {
                if (current.length() > 0) {
                    flush(chunks, current, currentHeading, currentStart, currentEnd);
                    current.setLength(0);
                    currentStart = -1;
                    currentEnd = -1;
                }
                appendHardSplit(chunks, unit, currentHeading, segment.start());
                lastChunkText = chunks.isEmpty() ? null : chunks.get(chunks.size() - 1).text();
                continue;
            }
            if (current.length() > 0 && current.length() + 1 + unit.length() > chunkSize) {
                flush(chunks, current, currentHeading, currentStart, currentEnd);
                lastChunkText = chunks.isEmpty() ? null : chunks.get(chunks.size() - 1).text();
                int keep = overlap > 0
                        ? Math.min(overlap, Math.max(0, chunkSize - unit.length() - 1))
                        : 0;
                String tail = lastChunkText == null ? "" : tail(lastChunkText, keep);
                current.setLength(0);
                if (!tail.isBlank()) {
                    current.append(tail);
                    currentStart = Math.max(0, currentEnd - tail.length());
                } else {
                    currentStart = segment.start();
                }
                currentEnd = segment.end();
            }
            if (current.length() == 0) {
                currentStart = segment.start();
            } else {
                current.append('\n');
            }
            current.append(unit);
            currentEnd = segment.end();
        }
        if (current.length() > 0) {
            flush(chunks, current, currentHeading, currentStart, currentEnd);
        }
        return chunks;
    }

    private List<Segment> segment(String text) {
        List<Segment> segments = new ArrayList<>();
        Matcher matcher = BLANK_LINE.matcher(text);
        int last = 0;
        while (matcher.find()) {
            addBlock(segments, text, last, matcher.start());
            last = matcher.end();
        }
        addBlock(segments, text, last, text.length());
        return segments;
    }

    private void addBlock(List<Segment> segments, String text, int blockStart, int blockEnd) {
        int start = blockStart;
        while (start < blockEnd && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        int end = blockEnd;
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        if (start >= end) {
            return;
        }
        String block = text.substring(start, end);
        String heading = headingOf(block);
        if (block.length() <= chunkSize) {
            segments.add(new Segment(block, heading, start, end));
            return;
        }
        Matcher sentence = SENTENCE.matcher(block);
        int sentenceStart = 0;
        while (sentence.find()) {
            int sentenceEnd = sentence.end();
            addSentence(segments, block, sentenceStart, sentenceEnd, start, heading);
            sentenceStart = sentenceEnd;
        }
        if (sentenceStart < block.length()) {
            addSentence(segments, block, sentenceStart, block.length(), start, heading);
        }
    }

    private void addSentence(List<Segment> segments, String block, int from, int to,
                             int blockStart, String heading) {
        int start = from;
        while (start < to && Character.isWhitespace(block.charAt(start))) {
            start++;
        }
        int end = to;
        while (end > start && Character.isWhitespace(block.charAt(end - 1))) {
            end--;
        }
        if (start >= end) {
            return;
        }
        String sentence = block.substring(start, end);
        if (sentence.length() <= chunkSize) {
            segments.add(new Segment(sentence, heading, blockStart + start, blockStart + end));
            return;
        }
        for (int offset = 0; offset < sentence.length(); offset += chunkSize) {
            int pieceEnd = Math.min(sentence.length(), offset + chunkSize);
            segments.add(new Segment(sentence.substring(offset, pieceEnd), heading,
                    blockStart + start + offset, blockStart + start + pieceEnd));
        }
    }

    private void appendHardSplit(List<Chunk> chunks, String unit, String heading, int start) {
        for (int offset = 0; offset < unit.length(); offset += chunkSize) {
            int end = Math.min(unit.length(), offset + chunkSize);
            String piece = unit.substring(offset, end).trim();
            if (!piece.isEmpty()) {
                chunks.add(new Chunk(piece, heading, start + offset, start + end));
            }
        }
    }

    private void flush(List<Chunk> chunks, StringBuilder current, String heading,
                       int start, int end) {
        String text = current.toString().trim();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > chunkSize) {
            text = text.substring(0, chunkSize);
        }
        chunks.add(new Chunk(text, heading, Math.max(0, start), Math.max(start, end)));
    }

    private static String headingOf(String block) {
        int lineEnd = block.indexOf('\n');
        String firstLine = lineEnd < 0 ? block : block.substring(0, lineEnd);
        String trimmed = firstLine.trim();
        if (!trimmed.startsWith("#")) {
            return null;
        }
        int i = 0;
        while (i < trimmed.length() && trimmed.charAt(i) == '#') {
            i++;
        }
        String heading = trimmed.substring(i).trim();
        return heading.isEmpty() ? null : heading;
    }

    private static String tail(String text, int keep) {
        if (keep <= 0 || text.isEmpty()) {
            return "";
        }
        String tail = text.substring(Math.max(0, text.length() - keep));
        int firstNonSpace = 0;
        while (firstNonSpace < tail.length() && Character.isWhitespace(tail.charAt(firstNonSpace))) {
            firstNonSpace++;
        }
        return tail.substring(firstNonSpace);
    }

    public record Chunk(String text, String heading, int startOffset, int endOffset) {
    }

    private record Segment(String text, String heading, int start, int end) {
    }
}