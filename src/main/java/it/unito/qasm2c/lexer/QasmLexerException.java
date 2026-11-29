package it.unito.qasm2c.lexer;

import it.unito.qasm2c.source.SourceSpan;

import java.util.Objects;

/**
 * Exception thrown when the lexer encounters invalid input.
 */
public class QasmLexerException extends RuntimeException {
    private final SourceSpan span;

    /**
     * Creates a lexer exception with a source span.
     *
     * @param message description of the lexical error
     * @param span source span where the error occurred
     */
    public QasmLexerException(String message, SourceSpan span) {
        super(message + " at line " + Objects.requireNonNull(span, "span must not be null").line()
                + ", column " + span.column());
        this.span = span;
    }

    public QasmLexerException(String message, int line, int column, int offset) {
        this(message, new SourceSpan(line, column, offset, 1));
    }

    public SourceSpan getSpan() {
        return span;
    }

    public int getLine() {
        return span.line();
    }

    public int getColumn() {
        return span.column();
    }
}
