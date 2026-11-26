package it.unito.qasm2c.lexer;

import it.unito.qasm2c.source.SourceSpan;

import java.util.Objects;

public record QasmToken(QasmTokenKind kind, String lexeme, SourceSpan span) {
    public QasmToken {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(lexeme, "lexeme must not be null");
        Objects.requireNonNull(span, "span must not be null");
    }
}
