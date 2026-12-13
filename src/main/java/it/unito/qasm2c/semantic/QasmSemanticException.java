package it.unito.qasm2c.semantic;

import it.unito.qasm2c.source.SourceSpan;

import java.util.Objects;

public class QasmSemanticException extends RuntimeException {
    private final SourceSpan span;

    public QasmSemanticException(String message, SourceSpan span) {
        super(formatMessage(message, span));
        this.span = span;
    }

    public QasmSemanticException(String message, SourceSpan span, Throwable cause) {
        super(formatMessage(message, span), cause);
        this.span = span;
    }

    private static String formatMessage(String message, SourceSpan span) {
        Objects.requireNonNull(span, "span must not be null");
        return message + " in " + span.source() + " at line " + span.line() + ", column " + span.column();
    }

    public SourceSpan getSpan() {
        return span;
    }

    public String getSource() {
        return span.source();
    }

    public int getLine() {
        return span.line();
    }

    public int getColumn() {
        return span.column();
    }
}
