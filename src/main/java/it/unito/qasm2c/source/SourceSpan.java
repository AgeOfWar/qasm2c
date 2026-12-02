package it.unito.qasm2c.source;

import java.util.Objects;

public record SourceSpan(String source, int line, int column, int offset, int length) {
    public static final String DEFAULT_SOURCE = "<input>";

    public SourceSpan {
        Objects.requireNonNull(source, "source must not be null");
        if (source.isBlank()) {
            throw new IllegalArgumentException("source must not be blank");
        }
        if (line < 1) {
            throw new IllegalArgumentException("line must be >= 1, got " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be >= 1, got " + column);
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be >= 0, got " + offset);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got " + length);
        }
    }

    public SourceSpan(int line, int column, int offset, int length) {
        this(DEFAULT_SOURCE, line, column, offset, length);
    }

    public int endOffset() {
        return offset + length;
    }

    public SourceSpan merge(SourceSpan end) {
        Objects.requireNonNull(end, "end must not be null");
        if (!this.source.equals(end.source)) {
            throw new IllegalArgumentException("cannot merge spans from different sources: " + this.source + " vs " + end.source);
        }
        if (end.offset < this.offset) {
            throw new IllegalArgumentException("end offset must be >= start offset, got " + end.offset + " < " + this.offset);
        }
        return new SourceSpan(source, line, column, offset, end.endOffset() - this.offset);
    }
}
