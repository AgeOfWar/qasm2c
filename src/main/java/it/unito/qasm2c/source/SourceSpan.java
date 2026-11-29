package it.unito.qasm2c.source;

import java.util.Objects;

public record SourceSpan(int line, int column, int offset, int length) {
    public SourceSpan {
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

    public int endOffset() {
        return offset + length;
    }

    public SourceSpan merge(SourceSpan end) {
        Objects.requireNonNull(end, "end must not be null");
        if (end.offset < this.offset) {
            throw new IllegalArgumentException("end offset must be >= start offset, got " + end.offset + " < " + this.offset);
        }
        return new SourceSpan(line, column, offset, end.endOffset() - this.offset);
    }
}
