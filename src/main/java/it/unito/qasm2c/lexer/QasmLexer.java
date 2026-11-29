package it.unito.qasm2c.lexer;

import it.unito.qasm2c.source.SourceSpan;

import java.io.BufferedReader;
import java.io.Reader;
import java.io.StringReader;
import java.util.Map;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

public class QasmLexer {
    private static final QasmTokenKind SEMICOLON = new QasmTokenKind.Semicolon();
    private static final QasmTokenKind COMMA = new QasmTokenKind.Comma();
    private static final QasmTokenKind LPAREN = new QasmTokenKind.LParen();
    private static final QasmTokenKind RPAREN = new QasmTokenKind.RParen();
    private static final QasmTokenKind LBRACKET = new QasmTokenKind.LBracket();
    private static final QasmTokenKind RBRACKET = new QasmTokenKind.RBracket();
    private static final QasmTokenKind LBRACE = new QasmTokenKind.LBrace();
    private static final QasmTokenKind RBRACE = new QasmTokenKind.RBrace();
    private static final QasmTokenKind ARROW = new QasmTokenKind.Arrow();
    private static final QasmTokenKind EQUAL_EQUAL = new QasmTokenKind.EqualEqual();
    private static final QasmTokenKind PLUS = new QasmTokenKind.Plus();
    private static final QasmTokenKind MINUS = new QasmTokenKind.Minus();
    private static final QasmTokenKind STAR = new QasmTokenKind.Star();
    private static final QasmTokenKind SLASH = new QasmTokenKind.Slash();
    private static final QasmTokenKind CARET = new QasmTokenKind.Caret();
    private static final QasmTokenKind EOF = new QasmTokenKind.Eof();

    private static final Map<String, QasmTokenKind> KEYWORDS = Map.of(
            "OPENQASM", new QasmTokenKind.OpenQasm(),
            "include", new QasmTokenKind.Include(),
            "qreg", new QasmTokenKind.Qreg(),
            "creg", new QasmTokenKind.Creg(),
            "gate", new QasmTokenKind.Gate(),
            "opaque", new QasmTokenKind.Opaque(),
            "measure", new QasmTokenKind.Measure(),
            "reset", new QasmTokenKind.Reset(),
            "barrier", new QasmTokenKind.Barrier(),
            "if", new QasmTokenKind.If()
    );

    public QasmLexer() {
    }

    public Stream<QasmToken> tokenize(String input) {
        Objects.requireNonNull(input, "input must not be null");
        return tokenize(new BufferedReader(new StringReader(input)));
    }

    public Stream<QasmToken> tokenize(Reader input) {
        Objects.requireNonNull(input, "input must not be null");
        return StreamSupport.stream(LexerIterator.init(input), false);
    }

    private static class LexerIterator extends Spliterators.AbstractSpliterator<QasmToken> {
        private final Reader reader;

        private boolean eof = false;
        private int current = -2;
        private int column = 0;
        private int line = 1;
        private int offset = -1;

        public static LexerIterator init(Reader reader) {
            LexerIterator iterator = new LexerIterator(reader);
            iterator.advance();
            return iterator;
        }

        private LexerIterator(Reader reader) {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL | Spliterator.IMMUTABLE);
            this.reader = reader;
        }

        @Override
        public boolean tryAdvance(Consumer<? super QasmToken> action) {
            if (eof) return false;
            if (current == -2) throw new IllegalStateException("LexerIterator not initialized");

            var token = nextToken();
            action.accept(token);
            if (token.kind() == EOF) eof = true;
            return true;
        }

        public QasmToken nextToken() {
            while (true) {
                skipWhitespace();

                if (current == '/') {
                    var startLine = line;
                    var startColumn = column;
                    var startOffset = offset;
                    advance();
                    if (current == '/') {
                        skipLineComment();
                        continue;
                    }
                    return new QasmToken(SLASH, "/", new SourceSpan(startLine, startColumn, startOffset, 1));
                }

                return switch (current) {
                    case -1 -> nextEofToken();
                    case ';' -> nextSingleCharToken(SEMICOLON, ";");
                    case ',' -> nextSingleCharToken(COMMA, ",");
                    case '(' -> nextSingleCharToken(LPAREN, "(");
                    case ')' -> nextSingleCharToken(RPAREN, ")");
                    case '[' -> nextSingleCharToken(LBRACKET, "[");
                    case ']' -> nextSingleCharToken(RBRACKET, "]");
                    case '{' -> nextSingleCharToken(LBRACE, "{");
                    case '}' -> nextSingleCharToken(RBRACE, "}");
                    case '+' -> nextSingleCharToken(PLUS, "+");
                    case '*' -> nextSingleCharToken(STAR, "*");
                    case '^' -> nextSingleCharToken(CARET, "^");
                    case '-' -> nextMinusOrArrowToken();
                    case '=' -> nextEqualEqualToken();
                    case '"' -> nextStringToken();
                    case '.' -> nextNumberToken();
                    default -> {
                        if (isDigit(current)) yield nextNumberToken();
                        if (isIdentifierStart(current)) yield nextIdentifierOrKeywordToken();
                        throw new QasmLexerException("Unexpected character '" + (char) current + "'", line, column, offset);
                    }
                };
            }
        }

        private void skipWhitespace() {
            while (current == ' ' || current == '\t' || current == '\n' || current == '\r') {
                advance();
            }
        }

        private void skipLineComment() {
            while (current != -1 && current != '\n' && current != '\r') {
                advance();
            }
        }

        private QasmToken nextSingleCharToken(QasmTokenKind kind, String lexeme) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            return new QasmToken(kind, lexeme, new SourceSpan(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextMinusOrArrowToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            expect('-');
            advance();
            if (current == '>') {
                advance();
                return new QasmToken(ARROW, "->", new SourceSpan(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(MINUS, "-", new SourceSpan(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextEqualEqualToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            expect('=');
            advance();
            if (current != '=') {
                throw new QasmLexerException("Unexpected character '='", new SourceSpan(startLine, startColumn, startOffset, 1));
            }
            advance();
            return new QasmToken(EQUAL_EQUAL, "==", new SourceSpan(startLine, startColumn, startOffset, 2));
        }

        private QasmToken nextIdentifierOrKeywordToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var sb = new StringBuilder();
            while (isIdentifierPart(current)) {
                sb.append((char) current);
                advance();
            }
            var lexeme = sb.toString();
            var kind = KEYWORDS.get(lexeme);
            if (kind == null) {
                kind = new QasmTokenKind.Identifier(lexeme);
            }
            return new QasmToken(kind, lexeme, new SourceSpan(startLine, startColumn, startOffset, lexeme.length()));
        }

        private QasmToken nextNumberToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var sb = new StringBuilder();
            var isReal = false;

            if (current == '.') {
                sb.append('.');
                advance();
                if (!isDigit(current)) {
                    throw new QasmLexerException("Unexpected character '.'", new SourceSpan(startLine, startColumn, startOffset, 1));
                }
                isReal = true;
                while (isDigit(current)) {
                    sb.append((char) current);
                    advance();
                }
            } else {
                while (isDigit(current)) {
                    sb.append((char) current);
                    advance();
                }
                if (current == '.') {
                    isReal = true;
                    sb.append('.');
                    advance();
                    while (isDigit(current)) {
                        sb.append((char) current);
                        advance();
                    }
                }
            }

            if (current == 'e' || current == 'E') {
                isReal = true;
                sb.append((char) current);
                advance();
                if (current == '+' || current == '-') {
                    sb.append((char) current);
                    advance();
                }
                if (!isDigit(current)) {
                    throw new QasmLexerException("Invalid exponent in real literal '" + sb + "'", new SourceSpan(startLine, startColumn, startOffset, sb.length()));
                }
                while (isDigit(current)) {
                    sb.append((char) current);
                    advance();
                }
            }

            var lexeme = sb.toString();
            var span = new SourceSpan(startLine, startColumn, startOffset, lexeme.length());
            if (isReal) {
                return new QasmToken(new QasmTokenKind.RealLiteral(lexeme), lexeme, span);
            }
            if (lexeme.length() > 1 && lexeme.charAt(0) == '0') {
                throw new QasmLexerException("Leading zeros are not allowed in integer literal '" + lexeme + "'", span);
            }
            return new QasmToken(new QasmTokenKind.IntLiteral(lexeme), lexeme, span);
        }

        private QasmToken nextStringToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            expect('"');
            var raw = new StringBuilder();
            var value = new StringBuilder();
            raw.append('"');
            advance();

            while (current != '"') {
                if (current == -1 || current == '\n' || current == '\r') {
                    throw new QasmLexerException("Unterminated string literal", new SourceSpan(startLine, startColumn, startOffset, raw.length()));
                }
                if (current == '\\') {
                    var escapeLine = line;
                    var escapeColumn = column;
                    var escapeOffset = offset;
                    raw.append('\\');
                    advance();
                    if (current == -1 || current == '\n' || current == '\r') {
                        throw new QasmLexerException("Unterminated string literal", new SourceSpan(startLine, startColumn, startOffset, raw.length()));
                    }
                    raw.append((char) current);
                    switch (current) {
                        case '"' -> value.append('"');
                        case '\\' -> value.append('\\');
                        case 'n' -> value.append('\n');
                        case 't' -> value.append('\t');
                        case 'r' -> value.append('\r');
                        default -> throw new QasmLexerException(
                                "Invalid escape sequence '\\" + (char) current + "'",
                                new SourceSpan(escapeLine, escapeColumn, escapeOffset, 2)
                        );
                    }
                    advance();
                } else {
                    raw.append((char) current);
                    value.append((char) current);
                    advance();
                }
            }

            raw.append('"');
            advance();
            return new QasmToken(
                    new QasmTokenKind.StringLiteral(value.toString()),
                    raw.toString(),
                    new SourceSpan(startLine, startColumn, startOffset, raw.length())
            );
        }

        private static boolean isIdentifierStart(int ch) {
            return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
        }

        private static boolean isIdentifierPart(int ch) {
            return isIdentifierStart(ch) || isDigit(ch) || ch == '_';
        }

        private static boolean isDigit(int ch) {
            return ch >= '0' && ch <= '9';
        }

        public QasmToken nextEofToken() {
            expect(-1);
            return new QasmToken(EOF, "", new SourceSpan(line, column, offset, 0));
        }

        private void advance() {
            if (current == -1) return;

            var previous = current;
            current = Readers.read(reader);
            offset++;

            switch (current) {
                case '\n' -> {
                    if (previous == '\r') return;
                    line++;
                    column = 0;
                }
                case '\r' -> {
                    line++;
                    column = 0;
                }
                default -> column++;
            }
        }

        private void expect(int expected) {
            if (current != expected) {
                var expectedChar = expected == -1 ? "EOF" : "'" + (char) expected + "'";
                var foundChar = current == -1 ? "EOF" : "'" + (char) current + "'";
                throw new QasmLexerException(
                        "Expected " + expectedChar + " but found " + foundChar,
                        new SourceSpan(line, column, offset, current == -1 ? 0 : 1)
                );
            }
        }
    }
}
