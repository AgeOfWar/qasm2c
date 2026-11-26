package it.unito.qasm2c.lexer;

public sealed interface QasmTokenKind {
    record OpenQasm() implements QasmTokenKind {}
    record Include() implements QasmTokenKind {}
    record Qreg() implements QasmTokenKind {}
    record Creg() implements QasmTokenKind {}
    record Gate() implements QasmTokenKind {}
    record Opaque() implements QasmTokenKind {}
    record Measure() implements QasmTokenKind {}
    record Reset() implements QasmTokenKind {}
    record Barrier() implements QasmTokenKind {}
    record If() implements QasmTokenKind {}

    record Semicolon() implements QasmTokenKind {}
    record Comma() implements QasmTokenKind {}
    record LParen() implements QasmTokenKind {}
    record RParen() implements QasmTokenKind {}
    record LBracket() implements QasmTokenKind {}
    record RBracket() implements QasmTokenKind {}
    record LBrace() implements QasmTokenKind {}
    record RBrace() implements QasmTokenKind {}

    record Arrow() implements QasmTokenKind {}
    record EqualEqual() implements QasmTokenKind {}
    record Plus() implements QasmTokenKind {}
    record Minus() implements QasmTokenKind {}
    record Star() implements QasmTokenKind {}
    record Slash() implements QasmTokenKind {}
    record Caret() implements QasmTokenKind {}

    record Identifier(String name) implements QasmTokenKind {}
    record IntLiteral(String value) implements QasmTokenKind {}
    record RealLiteral(String value) implements QasmTokenKind {}
    record StringLiteral(String value) implements QasmTokenKind {}

    record Eof() implements QasmTokenKind {}
}
