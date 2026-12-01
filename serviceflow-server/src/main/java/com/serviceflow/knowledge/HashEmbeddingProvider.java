package com.serviceflow.knowledge;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;





public class HashEmbeddingProvider implements EmbeddingProvider {

    private final int dimension;

    public HashEmbeddingProvider(int dimension) {
        if (dimension < 64 || dimension > 4096) {
            throw new IllegalArgumentException("embedding-dimension 必须在 64..4096");
        }
        this.dimension = dimension;
    }

    @Override
    public String name() {
        return "hash-ngram-v1-" + dimension;
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> result = new ArrayList<>(texts.size());
        for (String text : texts) {
            result.add(embedText(text));
        }
        return result;
    }

    private float[] embedText(String text) {
        float[] vector = new float[dimension];
        for (String token : tokens(text)) {
            int hash = token.hashCode();
            int index = Math.floorMod(hash, dimension);
            vector[index] += (hash & 0x80000000) == 0 ? 1.0f : -1.0f;
        }
        double norm = 0.0;
        for (float value : vector) {
            norm += value * value;
        }
        if (norm == 0.0) {
            return vector;
        }
        float scale = (float) (1.0 / Math.sqrt(norm));
        for (int i = 0; i < vector.length; i++) {
            vector[i] *= scale;
        }
        return vector;
    }

    static List<String> tokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        StringBuilder latin = new StringBuilder();
        List<Integer> han = new ArrayList<>();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int width = Character.charCount(cp);
            if (isHan(cp)) {
                flushLatin(tokens, latin);
                han.add(cp);
            } else if (Character.isLetterOrDigit(cp)) {
                flushHan(tokens, han);
                latin.appendCodePoint(cp);
            } else {
                flushLatin(tokens, latin);
                flushHan(tokens, han);
            }
            i += width;
        }
        flushLatin(tokens, latin);
        flushHan(tokens, han);
        return tokens;
    }

    private static void flushLatin(List<String> tokens, StringBuilder latin) {
        if (latin.length() > 0) {
            tokens.add(latin.toString());
            latin.setLength(0);
        }
    }

    private static void flushHan(List<String> tokens, List<Integer> han) {
        if (han.isEmpty()) {
            return;
        }
        for (Integer cp : han) {
            tokens.add(new String(Character.toChars(cp)));
        }
        for (int i = 0; i + 1 < han.size(); i++) {
            tokens.add(new String(Character.toChars(han.get(i)))
                    + new String(Character.toChars(han.get(i + 1))));
        }
        han.clear();
    }

    private static boolean isHan(int cp) {
        return Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN;
    }
}