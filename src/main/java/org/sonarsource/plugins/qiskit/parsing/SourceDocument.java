package org.sonarsource.plugins.qiskit.parsing;

import java.util.Objects;

/** Immutable input. Offsets in spans count Unicode code points, end exclusive. */
public final class SourceDocument {
    public final String id;
    public final String text;

    public SourceDocument(String id, String text) {
        this.id = Objects.requireNonNull(id);
        this.text = Objects.requireNonNull(text);
    }

    public static final class Span {
        public final String sourceId;
        public final int start, end, line, column;

        Span(String id, int start, int end, int line, int column) {
            this.sourceId = id;
            this.start = start;
            this.end = end;
            this.line = line;
            this.column = column;
        }
    }

    public Span origin() { return new Span(id, 0, 0, 1, 0); }

    public String slice(Span span) {
        if (!id.equals(span.sourceId)) throw new IllegalArgumentException("Unrelated source");
        return text.substring(text.offsetByCodePoints(0, span.start), text.offsetByCodePoints(0, span.end));
    }
}
