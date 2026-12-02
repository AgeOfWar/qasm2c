package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.source.SourceSpan;

import java.util.Objects;

public class QasmParserException extends RuntimeException {
    private final SourceSpan span;

    public QasmParserException(String message, SourceSpan span) {
        super(message + " in " + Objects.requireNonNull(span, "span must not be null").source()
                + " at line " + span.line()
                + ", column " + span.column());
        this.span = span;
    }

    public QasmParserException(String message, QasmToken token) {
        this(message, Objects.requireNonNull(token, "token must not be null").span());
    }

    public QasmParserException(String message, int line, int column, int offset) {
        this(message, new SourceSpan(line, column, offset, 1));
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
