package it.unito.qasm2c.source;

/**
 * 1-based source location and character length of a token or AST node.
 */
public record SourceSpan(int line, int column, int length) {
    public SourceSpan {
        if (line < 1) {
            throw new IllegalArgumentException("line must be >= 1, got " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be >= 1, got " + column);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0, got " + length);
        }
    }
}
