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
    private static final QasmTokenKind OPENQASM = new QasmTokenKind.OpenQasm();
    private static final QasmTokenKind INCLUDE = new QasmTokenKind.Include();
    private static final QasmTokenKind DEFCALGRAMMAR = new QasmTokenKind.DefcalGrammar();
    private static final QasmTokenKind DEF = new QasmTokenKind.Def();
    private static final QasmTokenKind CAL = new QasmTokenKind.Cal();
    private static final QasmTokenKind DEFCAL = new QasmTokenKind.Defcal();
    private static final QasmTokenKind GATE = new QasmTokenKind.Gate();
    private static final QasmTokenKind EXTERN = new QasmTokenKind.Extern();
    private static final QasmTokenKind BOX = new QasmTokenKind.Box();
    private static final QasmTokenKind LET = new QasmTokenKind.Let();

    private static final QasmTokenKind BREAK = new QasmTokenKind.Break();
    private static final QasmTokenKind CONTINUE = new QasmTokenKind.Continue();
    private static final QasmTokenKind IF = new QasmTokenKind.If();
    private static final QasmTokenKind ELSE = new QasmTokenKind.Else();
    private static final QasmTokenKind END = new QasmTokenKind.End();
    private static final QasmTokenKind RETURN = new QasmTokenKind.Return();
    private static final QasmTokenKind FOR = new QasmTokenKind.For();
    private static final QasmTokenKind WHILE = new QasmTokenKind.While();
    private static final QasmTokenKind IN = new QasmTokenKind.In();
    private static final QasmTokenKind SWITCH = new QasmTokenKind.Switch();
    private static final QasmTokenKind CASE = new QasmTokenKind.Case();
    private static final QasmTokenKind DEFAULT = new QasmTokenKind.Default();
    private static final QasmTokenKind NOP = new QasmTokenKind.Nop();
    private static final QasmTokenKind PRAGMA = new QasmTokenKind.Pragma();

    private static final QasmTokenKind INPUT = new QasmTokenKind.Input();
    private static final QasmTokenKind OUTPUT = new QasmTokenKind.Output();
    private static final QasmTokenKind CONST = new QasmTokenKind.Const();
    private static final QasmTokenKind READONLY = new QasmTokenKind.Readonly();
    private static final QasmTokenKind MUTABLE = new QasmTokenKind.Mutable();
    private static final QasmTokenKind QUBIT = new QasmTokenKind.Qubit();
    private static final QasmTokenKind BOOL = new QasmTokenKind.Bool();
    private static final QasmTokenKind BIT = new QasmTokenKind.Bit();
    private static final QasmTokenKind INT = new QasmTokenKind.Int();
    private static final QasmTokenKind UINT = new QasmTokenKind.Uint();
    private static final QasmTokenKind FLOAT = new QasmTokenKind.Float();
    private static final QasmTokenKind ANGLE = new QasmTokenKind.Angle();
    private static final QasmTokenKind COMPLEX = new QasmTokenKind.Complex();
    private static final QasmTokenKind ARRAY = new QasmTokenKind.Array();
    private static final QasmTokenKind VOID = new QasmTokenKind.Void();
    private static final QasmTokenKind DURATION = new QasmTokenKind.Duration();
    private static final QasmTokenKind STRETCH = new QasmTokenKind.Stretch();

    private static final QasmTokenKind GPHASE = new QasmTokenKind.Gphase();
    private static final QasmTokenKind INV = new QasmTokenKind.Inv();
    private static final QasmTokenKind POW = new QasmTokenKind.Pow();
    private static final QasmTokenKind CTRL = new QasmTokenKind.Ctrl();
    private static final QasmTokenKind NEGCTRL = new QasmTokenKind.Negctrl();
    private static final QasmTokenKind DIM = new QasmTokenKind.Dim();
    private static final QasmTokenKind DURATIONOF = new QasmTokenKind.DurationOf();
    private static final QasmTokenKind DELAY = new QasmTokenKind.Delay();
    private static final QasmTokenKind RESET = new QasmTokenKind.Reset();
    private static final QasmTokenKind MEASURE = new QasmTokenKind.Measure();
    private static final QasmTokenKind BARRIER = new QasmTokenKind.Barrier();
    private static final QasmTokenKind IMAG = new QasmTokenKind.Imag();

    private static final QasmTokenKind TRUE = new QasmTokenKind.BooleanLiteral(true);
    private static final QasmTokenKind FALSE = new QasmTokenKind.BooleanLiteral(false);

    private static final QasmTokenKind LPAREN = new QasmTokenKind.LParen();
    private static final QasmTokenKind RPAREN = new QasmTokenKind.RParen();
    private static final QasmTokenKind LBRACKET = new QasmTokenKind.LBracket();
    private static final QasmTokenKind RBRACKET = new QasmTokenKind.RBracket();
    private static final QasmTokenKind LBRACE = new QasmTokenKind.LBrace();
    private static final QasmTokenKind RBRACE = new QasmTokenKind.RBrace();
    private static final QasmTokenKind COLON = new QasmTokenKind.Colon();
    private static final QasmTokenKind SEMICOLON = new QasmTokenKind.Semicolon();
    private static final QasmTokenKind DOT = new QasmTokenKind.Dot();
    private static final QasmTokenKind COMMA = new QasmTokenKind.Comma();
    private static final QasmTokenKind AT = new QasmTokenKind.At();

    private static final QasmTokenKind EQUAL = new QasmTokenKind.Equal();
    private static final QasmTokenKind ARROW = new QasmTokenKind.Arrow();
    private static final QasmTokenKind PLUS = new QasmTokenKind.Plus();
    private static final QasmTokenKind PLUS_PLUS = new QasmTokenKind.PlusPlus();
    private static final QasmTokenKind MINUS = new QasmTokenKind.Minus();
    private static final QasmTokenKind STAR = new QasmTokenKind.Star();
    private static final QasmTokenKind STAR_STAR = new QasmTokenKind.StarStar();
    private static final QasmTokenKind SLASH = new QasmTokenKind.Slash();
    private static final QasmTokenKind PERCENT = new QasmTokenKind.Percent();
    private static final QasmTokenKind PIPE = new QasmTokenKind.Pipe();
    private static final QasmTokenKind PIPE_PIPE = new QasmTokenKind.PipePipe();
    private static final QasmTokenKind AMP = new QasmTokenKind.Amp();
    private static final QasmTokenKind AMP_AMP = new QasmTokenKind.AmpAmp();
    private static final QasmTokenKind CARET = new QasmTokenKind.Caret();
    private static final QasmTokenKind TILDE = new QasmTokenKind.Tilde();
    private static final QasmTokenKind BANG = new QasmTokenKind.Bang();

    private static final QasmTokenKind EQUAL_EQUAL = new QasmTokenKind.EqualEqual();
    private static final QasmTokenKind BANG_EQUAL = new QasmTokenKind.BangEqual();
    private static final QasmTokenKind LESS = new QasmTokenKind.Less();
    private static final QasmTokenKind LESS_EQUAL = new QasmTokenKind.LessEqual();
    private static final QasmTokenKind GREATER = new QasmTokenKind.Greater();
    private static final QasmTokenKind GREATER_EQUAL = new QasmTokenKind.GreaterEqual();

    private static final QasmTokenKind SHIFT_LEFT = new QasmTokenKind.ShiftLeft();
    private static final QasmTokenKind SHIFT_RIGHT = new QasmTokenKind.ShiftRight();

    private static final QasmTokenKind PLUS_EQUAL = new QasmTokenKind.PlusEqual();
    private static final QasmTokenKind MINUS_EQUAL = new QasmTokenKind.MinusEqual();
    private static final QasmTokenKind STAR_EQUAL = new QasmTokenKind.StarEqual();
    private static final QasmTokenKind SLASH_EQUAL = new QasmTokenKind.SlashEqual();
    private static final QasmTokenKind PERCENT_EQUAL = new QasmTokenKind.PercentEqual();
    private static final QasmTokenKind AMP_EQUAL = new QasmTokenKind.AmpEqual();
    private static final QasmTokenKind PIPE_EQUAL = new QasmTokenKind.PipeEqual();
    private static final QasmTokenKind CARET_EQUAL = new QasmTokenKind.CaretEqual();
    private static final QasmTokenKind SHIFT_LEFT_EQUAL = new QasmTokenKind.ShiftLeftEqual();
    private static final QasmTokenKind SHIFT_RIGHT_EQUAL = new QasmTokenKind.ShiftRightEqual();
    private static final QasmTokenKind STAR_STAR_EQUAL = new QasmTokenKind.StarStarEqual();

    private static final QasmTokenKind EOF = new QasmTokenKind.Eof();

    private static final Map<String, QasmTokenKind> KEYWORDS = Map.ofEntries(
            Map.entry("OPENQASM", OPENQASM),
            Map.entry("include", INCLUDE),
            Map.entry("defcalgrammar", DEFCALGRAMMAR),
            Map.entry("def", DEF),
            Map.entry("cal", CAL),
            Map.entry("defcal", DEFCAL),
            Map.entry("gate", GATE),
            Map.entry("extern", EXTERN),
            Map.entry("box", BOX),
            Map.entry("let", LET),
            Map.entry("break", BREAK),
            Map.entry("continue", CONTINUE),
            Map.entry("if", IF),
            Map.entry("else", ELSE),
            Map.entry("end", END),
            Map.entry("return", RETURN),
            Map.entry("for", FOR),
            Map.entry("while", WHILE),
            Map.entry("in", IN),
            Map.entry("switch", SWITCH),
            Map.entry("case", CASE),
            Map.entry("default", DEFAULT),
            Map.entry("nop", NOP),
            Map.entry("pragma", PRAGMA),
            Map.entry("input", INPUT),
            Map.entry("output", OUTPUT),
            Map.entry("const", CONST),
            Map.entry("readonly", READONLY),
            Map.entry("mutable", MUTABLE),
            Map.entry("qubit", QUBIT),
            Map.entry("bool", BOOL),
            Map.entry("bit", BIT),
            Map.entry("int", INT),
            Map.entry("uint", UINT),
            Map.entry("float", FLOAT),
            Map.entry("angle", ANGLE),
            Map.entry("complex", COMPLEX),
            Map.entry("array", ARRAY),
            Map.entry("void", VOID),
            Map.entry("duration", DURATION),
            Map.entry("stretch", STRETCH),
            Map.entry("gphase", GPHASE),
            Map.entry("inv", INV),
            Map.entry("pow", POW),
            Map.entry("ctrl", CTRL),
            Map.entry("negctrl", NEGCTRL),
            Map.entry("durationof", DURATIONOF),
            Map.entry("delay", DELAY),
            Map.entry("reset", RESET),
            Map.entry("measure", MEASURE),
            Map.entry("barrier", BARRIER),
            Map.entry("im", IMAG),
            Map.entry("true", TRUE),
            Map.entry("false", FALSE)
    );

    public QasmLexer() {
    }

    public Stream<QasmToken> tokenize(String input) {
        return tokenize(input, SourceSpan.DEFAULT_SOURCE);
    }

    public Stream<QasmToken> tokenize(String input, String source) {
        Objects.requireNonNull(input, "input must not be null");
        Objects.requireNonNull(source, "source must not be null");
        return tokenize(new BufferedReader(new StringReader(input)), source);
    }

    public Stream<QasmToken> tokenize(Reader input) {
        return tokenize(input, SourceSpan.DEFAULT_SOURCE);
    }

    public Stream<QasmToken> tokenize(Reader input, String source) {
        Objects.requireNonNull(input, "input must not be null");
        Objects.requireNonNull(source, "source must not be null");
        return StreamSupport.stream(LexerIterator.init(input, source), false);
    }

    private enum Mode {
        DEFAULT,
        VERSION_IDENTIFIER,
        ARBITRARY_STRING,
        EAT_TO_LINE_END,
        CAL_PRELUDE,
        DEFCAL_PRELUDE,
        CAL_BLOCK
    }

    private static class LexerIterator extends Spliterators.AbstractSpliterator<QasmToken> {
        private final Reader reader;
        private final String source;

        private int[] buffer = new int[8];
        private int bufHead = 0;
        private int bufSize = 0;
        private boolean readerEof = false;

        private Mode mode = Mode.DEFAULT;
        private boolean eof = false;
        private int current = -2;
        private int column = 0;
        private int line = 1;
        private int offset = -1;

        public static LexerIterator init(Reader reader, String source) {
            var iterator = new LexerIterator(reader, source);
            iterator.advance();
            return iterator;
        }

        private LexerIterator(Reader reader, String source) {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL | Spliterator.IMMUTABLE);
            this.reader = reader;
            this.source = source;
        }

        private SourceSpan span(int startLine, int startColumn, int startOffset, int length) {
            return new SourceSpan(source, startLine, startColumn, startOffset, length);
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
                switch (mode) {
                    case VERSION_IDENTIFIER -> {
                        skipWhitespaceAndComments();
                        mode = Mode.DEFAULT;
                        if (isDigit(current)) {
                            return nextVersionSpecifierToken();
                        }
                        return lexNormalToken(true);
                    }
                    case ARBITRARY_STRING -> {
                        skipWhitespaceAndComments();
                        mode = Mode.DEFAULT;
                        if (current == '"' || current == '\'') {
                            return nextArbitraryStringToken();
                        }
                        return lexNormalToken(true);
                    }
                    case EAT_TO_LINE_END -> {
                        skipHorizontalSpaces();
                        mode = Mode.DEFAULT;
                        if (current == -1 || current == '\n' || current == '\r') {
                            continue;
                        }
                        return nextRemainingLineContentToken();
                    }
                    case CAL_PRELUDE -> {
                        skipWhitespaceAndComments();
                        if (current == '{') {
                            mode = Mode.CAL_BLOCK;
                            return nextSingleCharToken(LBRACE, "{");
                        }
                        mode = Mode.DEFAULT;
                        return lexNormalToken(true);
                    }
                    case DEFCAL_PRELUDE -> {
                        skipWhitespaceAndComments();
                        if (current == '{') {
                            mode = Mode.CAL_BLOCK;
                            return nextSingleCharToken(LBRACE, "{");
                        }
                        if (current == ';' || current == -1) {
                            mode = Mode.DEFAULT;
                            return lexNormalToken(true);
                        }
                        return lexNormalToken(false);
                    }
                    case CAL_BLOCK -> {
                        if (current == '}') {
                            mode = Mode.DEFAULT;
                            return nextSingleCharToken(RBRACE, "}");
                        }
                        if (current == -1) {
                            throw new QasmLexerException("Unterminated calibration block", span(line, column, offset, 0));
                        }
                        return nextCalibrationBlockToken();
                    }
                    case DEFAULT -> {
                        skipWhitespaceAndComments();
                        return lexNormalToken(true);
                    }
                }
            }
        }

        private QasmToken lexNormalToken(boolean allowModeTransitions) {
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
                case ':' -> nextSingleCharToken(COLON, ":");
                case '~' -> nextSingleCharToken(TILDE, "~");
                case '+' -> nextPlusToken();
                case '-' -> nextMinusToken();
                case '*' -> nextStarToken();
                case '/' -> nextSlashToken();
                case '%' -> nextEqualSuffixToken(PERCENT, "%", PERCENT_EQUAL, "%=");
                case '|' -> nextPipeToken();
                case '&' -> nextAmpToken();
                case '^' -> nextEqualSuffixToken(CARET, "^", CARET_EQUAL, "^=");
                case '=' -> nextEqualSuffixToken(EQUAL, "=", EQUAL_EQUAL, "==");
                case '!' -> nextEqualSuffixToken(BANG, "!", BANG_EQUAL, "!=");
                case '<' -> nextLessToken();
                case '>' -> nextGreaterToken();
                case '.' -> {
                    if (isDigit(peek(1))) {
                        yield nextNumberToken();
                    }
                    yield nextSingleCharToken(DOT, ".");
                }
                case '#' -> nextDirectiveToken(allowModeTransitions);
                case '@' -> nextAtOrAnnotationToken(allowModeTransitions);
                case '$' -> nextHardwareQubitToken();
                case '"' -> nextBitstringToken();
                default -> {
                    if (isDigit(current)) yield nextNumberToken();
                    if (isIdentifierStart(current)) yield nextIdentifierOrKeywordToken(allowModeTransitions);
                    throw new QasmLexerException("Unexpected character '" + (char) current + "'", span(line, column, offset, 1));
                }
            };
        }

        private void skipHorizontalSpaces() {
            while (current == ' ' || current == '\t') {
                advance();
            }
        }

        private void skipWhitespaceAndComments() {
            while (true) {
                while (current == ' ' || current == '\t' || current == '\n' || current == '\r') {
                    advance();
                }
                if (current == '/' && peek(1) == '/') {
                    advance();
                    advance();
                    while (current != -1 && current != '\n' && current != '\r') {
                        advance();
                    }
                    continue;
                }
                if (current == '/' && peek(1) == '*') {
                    var startLine = line;
                    var startColumn = column;
                    var startOffset = offset;
                    advance();
                    advance();
                    while (!(current == '*' && peek(1) == '/')) {
                        if (current == -1) {
                            throw new QasmLexerException(
                                    "Unterminated block comment",
                                    span(startLine, startColumn, startOffset, offset - startOffset)
                            );
                        }
                        advance();
                    }
                    advance();
                    advance();
                    continue;
                }
                break;
            }
        }

        private QasmToken nextSingleCharToken(QasmTokenKind kind, String lexeme) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            return new QasmToken(kind, lexeme, span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextEqualSuffixToken(
                QasmTokenKind singleKind,
                String singleLexeme,
                QasmTokenKind equalKind,
                String equalLexeme
        ) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '=') {
                advance();
                return new QasmToken(equalKind, equalLexeme, span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(singleKind, singleLexeme, span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextPlusToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '+') {
                advance();
                return new QasmToken(PLUS_PLUS, "++", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(PLUS_EQUAL, "+=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(PLUS, "+", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextMinusToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '>') {
                advance();
                return new QasmToken(ARROW, "->", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(MINUS_EQUAL, "-=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(MINUS, "-", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextStarToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '*') {
                advance();
                if (current == '=') {
                    advance();
                    return new QasmToken(STAR_STAR_EQUAL, "**=", span(startLine, startColumn, startOffset, 3));
                }
                return new QasmToken(STAR_STAR, "**", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(STAR_EQUAL, "*=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(STAR, "*", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextSlashToken() {
            return nextEqualSuffixToken(SLASH, "/", SLASH_EQUAL, "/=");
        }

        private QasmToken nextPipeToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '|') {
                advance();
                return new QasmToken(PIPE_PIPE, "||", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(PIPE_EQUAL, "|=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(PIPE, "|", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextAmpToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '&') {
                advance();
                return new QasmToken(AMP_AMP, "&&", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(AMP_EQUAL, "&=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(AMP, "&", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextLessToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '<') {
                advance();
                if (current == '=') {
                    advance();
                    return new QasmToken(SHIFT_LEFT_EQUAL, "<<=", span(startLine, startColumn, startOffset, 3));
                }
                return new QasmToken(SHIFT_LEFT, "<<", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(LESS_EQUAL, "<=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(LESS, "<", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextGreaterToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (current == '>') {
                advance();
                if (current == '=') {
                    advance();
                    return new QasmToken(SHIFT_RIGHT_EQUAL, ">>=", span(startLine, startColumn, startOffset, 3));
                }
                return new QasmToken(SHIFT_RIGHT, ">>", span(startLine, startColumn, startOffset, 2));
            }
            if (current == '=') {
                advance();
                return new QasmToken(GREATER_EQUAL, ">=", span(startLine, startColumn, startOffset, 2));
            }
            return new QasmToken(GREATER, ">", span(startLine, startColumn, startOffset, 1));
        }

        private QasmToken nextDirectiveToken(boolean allowModeTransitions) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (!isIdentifierStart(current)) {
                throw new QasmLexerException("Unexpected character '#'", span(startLine, startColumn, startOffset, 1));
            }
            var word = readIdentifierText();
            var lexeme = "#" + word;
            var tokenSpan = span(startLine, startColumn, startOffset, lexeme.length());
            return switch (word) {
                case "dim" -> new QasmToken(DIM, lexeme, tokenSpan);
                case "pragma" -> {
                    if (allowModeTransitions) {
                        mode = Mode.EAT_TO_LINE_END;
                    }
                    yield new QasmToken(PRAGMA, lexeme, tokenSpan);
                }
                default -> throw new QasmLexerException("Unexpected directive '" + lexeme + "'", tokenSpan);
            };
        }

        private QasmToken nextAtOrAnnotationToken(boolean allowModeTransitions) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            if (!isIdentifierStart(peek(1))) {
                return nextSingleCharToken(AT, "@");
            }
            advance();
            var name = new StringBuilder();
            name.append(readIdentifierText());
            while (current == '.' && isIdentifierStart(peek(1))) {
                name.append('.');
                advance();
                name.append(readIdentifierText());
            }
            if (allowModeTransitions) {
                mode = Mode.EAT_TO_LINE_END;
            }
            var annotationName = name.toString();
            var lexeme = "@" + annotationName;
            return new QasmToken(
                    new QasmTokenKind.AnnotationKeyword(annotationName),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private QasmToken nextHardwareQubitToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            advance();
            if (!isDigit(current)) {
                throw new QasmLexerException("Expected qubit index after '$'", span(startLine, startColumn, startOffset, 1));
            }
            var sb = new StringBuilder("$");
            while (isDigit(current)) {
                sb.append((char) current);
                advance();
            }
            var lexeme = sb.toString();
            return new QasmToken(
                    new QasmTokenKind.HardwareQubit(lexeme),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private QasmToken nextVersionSpecifierToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var sb = new StringBuilder();
            while (isDigit(current)) {
                sb.append((char) current);
                advance();
            }
            if (current == '.' && isDigit(peek(1))) {
                sb.append('.');
                advance();
                while (isDigit(current)) {
                    sb.append((char) current);
                    advance();
                }
            }
            var lexeme = sb.toString();
            return new QasmToken(
                    new QasmTokenKind.VersionSpecifier(lexeme),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private QasmToken nextArbitraryStringToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var quote = current;
            var raw = new StringBuilder();
            var value = new StringBuilder();
            raw.append((char) quote);
            advance();

            while (current != quote) {
                if (current == -1 || current == '\n' || current == '\r') {
                    throw new QasmLexerException("Unterminated string literal", span(startLine, startColumn, startOffset, raw.length()));
                }
                if (current == '\t') {
                    throw new QasmLexerException("Tab character is not allowed in string literal", span(line, column, offset, 1));
                }
                raw.append((char) current);
                value.append((char) current);
                advance();
            }

            raw.append((char) quote);
            advance();
            var lexeme = raw.toString();
            if (value.isEmpty()) {
                throw new QasmLexerException("Empty string literal", span(startLine, startColumn, startOffset, lexeme.length()));
            }
            return new QasmToken(
                    new QasmTokenKind.StringLiteral(value.toString()),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private QasmToken nextRemainingLineContentToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var sb = new StringBuilder();
            while (current != -1 && current != '\n' && current != '\r') {
                sb.append((char) current);
                advance();
            }
            var text = sb.toString();
            return new QasmToken(
                    new QasmTokenKind.RemainingLineContent(text),
                    text,
                    span(startLine, startColumn, startOffset, text.length())
            );
        }

        private QasmToken nextCalibrationBlockToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var sb = new StringBuilder();
            var braceDepth = 0;

            while (true) {
                if (current == -1) {
                    throw new QasmLexerException(
                            "Unterminated calibration block",
                            span(startLine, startColumn, startOffset, sb.length())
                    );
                }
                if (current == '}' && braceDepth == 0) {
                    break;
                }
                if (current == '{') {
                    braceDepth++;
                } else if (current == '}') {
                    braceDepth--;
                }
                sb.append((char) current);
                advance();
            }

            var content = sb.toString();
            return new QasmToken(
                    new QasmTokenKind.CalibrationBlock(content),
                    content,
                    span(startLine, startColumn, startOffset, content.length())
            );
        }

        private QasmToken nextBitstringToken() {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var raw = new StringBuilder("\"");
            var bits = new StringBuilder();
            advance();

            while (current != '"') {
                if (current == -1 || current == '\n' || current == '\r') {
                    throw new QasmLexerException("Unterminated bitstring literal", span(startLine, startColumn, startOffset, raw.length()));
                }
                if (current == '0' || current == '1') {
                    raw.append((char) current);
                    bits.append((char) current);
                    advance();
                } else if (current == '_') {
                    if (bits.isEmpty() || raw.charAt(raw.length() - 1) == '_' || !(peek(1) == '0' || peek(1) == '1')) {
                        throw new QasmLexerException("Invalid underscore in bitstring literal", span(line, column, offset, 1));
                    }
                    raw.append('_');
                    advance();
                } else {
                    throw new QasmLexerException(
                            "Invalid character '" + (char) current + "' in bitstring literal",
                            span(line, column, offset, 1)
                    );
                }
            }

            raw.append('"');
            advance();
            var lexeme = raw.toString();
            if (bits.isEmpty()) {
                throw new QasmLexerException("Empty bitstring literal", span(startLine, startColumn, startOffset, lexeme.length()));
            }
            return new QasmToken(
                    new QasmTokenKind.BitstringLiteral(bits.toString()),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private QasmToken nextIdentifierOrKeywordToken(boolean allowModeTransitions) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var lexeme = readIdentifierText();
            var kind = KEYWORDS.get(lexeme);
            if (kind == null) {
                kind = new QasmTokenKind.Identifier(lexeme);
            } else if (allowModeTransitions) {
                if (kind == OPENQASM) {
                    mode = Mode.VERSION_IDENTIFIER;
                } else if (kind == INCLUDE || kind == DEFCALGRAMMAR) {
                    mode = Mode.ARBITRARY_STRING;
                } else if (kind == PRAGMA) {
                    mode = Mode.EAT_TO_LINE_END;
                } else if (kind == CAL) {
                    mode = Mode.CAL_PRELUDE;
                } else if (kind == DEFCAL) {
                    mode = Mode.DEFCAL_PRELUDE;
                }
            }
            return new QasmToken(kind, lexeme, span(startLine, startColumn, startOffset, lexeme.length()));
        }

        private String readIdentifierText() {
            var sb = new StringBuilder();
            while (isIdentifierPart(current)) {
                sb.append((char) current);
                advance();
            }
            return sb.toString();
        }

        private QasmToken nextNumberToken() {
            if (current == '0') {
                var next = peek(1);
                if (next == 'b' || next == 'B') {
                    return nextRadixIntToken(QasmTokenKind.IntBase.BINARY, "binary");
                }
                if (next == 'o') {
                    return nextRadixIntToken(QasmTokenKind.IntBase.OCTAL, "octal");
                }
                if (next == 'x' || next == 'X') {
                    return nextRadixIntToken(QasmTokenKind.IntBase.HEX, "hexadecimal");
                }
            }

            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var raw = new StringBuilder();
            var normalized = new StringBuilder();
            var isFloat = false;

            if (current == '.') {
                isFloat = true;
                raw.append('.');
                normalized.append('.');
                advance();
                appendDecimalDigits(raw, normalized, startLine, startColumn, startOffset);
            } else {
                appendDecimalDigits(raw, normalized, startLine, startColumn, startOffset);
                if (current == '.') {
                    isFloat = true;
                    raw.append('.');
                    normalized.append('.');
                    advance();
                    if (isDigit(current)) {
                        appendDecimalDigits(raw, normalized, startLine, startColumn, startOffset);
                    }
                }
            }

            if (current == 'e' || current == 'E') {
                isFloat = true;
                raw.append((char) current);
                normalized.append((char) current);
                advance();
                if (current == '+' || current == '-') {
                    raw.append((char) current);
                    normalized.append((char) current);
                    advance();
                }
                if (!isDigit(current)) {
                    throw new QasmLexerException(
                            "Invalid exponent in float literal '" + raw + "'",
                            span(startLine, startColumn, startOffset, raw.length())
                    );
                }
                appendDecimalDigits(raw, normalized, startLine, startColumn, startOffset);
            }

            var numericValue = normalized.toString();
            var suffixToken = tryReadNumericSuffix(raw, numericValue, startLine, startColumn, startOffset);
            if (suffixToken != null) {
                return suffixToken;
            }

            var lexeme = raw.toString();
            var tokenSpan = span(startLine, startColumn, startOffset, lexeme.length());
            if (isFloat) {
                return new QasmToken(new QasmTokenKind.FloatLiteral(numericValue), lexeme, tokenSpan);
            }
            return new QasmToken(
                    new QasmTokenKind.IntLiteral(numericValue, QasmTokenKind.IntBase.DECIMAL),
                    lexeme,
                    tokenSpan
            );
        }

        private QasmToken nextRadixIntToken(QasmTokenKind.IntBase base, String label) {
            var startLine = line;
            var startColumn = column;
            var startOffset = offset;
            var raw = new StringBuilder();
            var digits = new StringBuilder();

            raw.append((char) current);
            advance();
            raw.append((char) current);
            advance();

            while (true) {
                if (isDigitForBase(current, base)) {
                    raw.append((char) current);
                    digits.append((char) current);
                    advance();
                } else if (current == '_') {
                    if (digits.isEmpty() || !isDigitForBase(peek(1), base)) {
                        raw.append('_');
                        throw new QasmLexerException(
                                "Invalid underscore in " + label + " integer literal '" + raw + "'",
                                span(startLine, startColumn, startOffset, raw.length())
                        );
                    }
                    raw.append('_');
                    advance();
                } else {
                    break;
                }
            }

            if (digits.isEmpty()) {
                if (current != -1 && (isDigit(current) || isIdentifierPart(current))) {
                    raw.append((char) current);
                }
                throw new QasmLexerException(
                        "Invalid " + label + " integer literal '" + raw + "'",
                        span(startLine, startColumn, startOffset, raw.length())
                );
            }

            if (isDigit(current) || isIdentifierPart(current)) {
                raw.append((char) current);
                throw new QasmLexerException(
                        "Invalid character in " + label + " integer literal '" + raw + "'",
                        span(startLine, startColumn, startOffset, raw.length())
                );
            }

            var lexeme = raw.toString();
            return new QasmToken(
                    new QasmTokenKind.IntLiteral(digits.toString(), base),
                    lexeme,
                    span(startLine, startColumn, startOffset, lexeme.length())
            );
        }

        private void appendDecimalDigits(
                StringBuilder raw,
                StringBuilder normalized,
                int startLine,
                int startColumn,
                int startOffset
        ) {
            while (true) {
                if (isDigit(current)) {
                    raw.append((char) current);
                    normalized.append((char) current);
                    advance();
                } else if (current == '_') {
                    if (!isDigit(peek(1))) {
                        raw.append('_');
                        throw new QasmLexerException(
                                "Invalid underscore in numeric literal '" + raw + "'",
                                span(startLine, startColumn, startOffset, raw.length())
                        );
                    }
                    raw.append('_');
                    advance();
                } else {
                    break;
                }
            }
        }

        private QasmToken tryReadNumericSuffix(
                StringBuilder raw,
                String numericValue,
                int startLine,
                int startColumn,
                int startOffset
        ) {
            var spaceCount = 0;
            while (peek(spaceCount) == ' ' || peek(spaceCount) == '\t') {
                spaceCount++;
            }

            if (matchesSuffix(spaceCount, "im")) {
                consumeTo(raw, spaceCount + 2);
                var lexeme = raw.toString();
                return new QasmToken(
                        new QasmTokenKind.ImaginaryLiteral(numericValue),
                        lexeme,
                        span(startLine, startColumn, startOffset, lexeme.length())
                );
            }

            var timeUnit = matchTimeUnit(spaceCount);
            if (timeUnit != null) {
                var unitLength = timeUnit == QasmTokenKind.TimeUnit.S ? 1 : 2;
                consumeTo(raw, spaceCount + unitLength);
                var lexeme = raw.toString();
                return new QasmToken(
                        new QasmTokenKind.TimingLiteral(numericValue, timeUnit),
                        lexeme,
                        span(startLine, startColumn, startOffset, lexeme.length())
                );
            }

            return null;
        }

        private QasmTokenKind.TimeUnit matchTimeUnit(int offsetAhead) {
            if (matchesSuffix(offsetAhead, "dt")) return QasmTokenKind.TimeUnit.DT;
            if (matchesSuffix(offsetAhead, "ns")) return QasmTokenKind.TimeUnit.NS;
            if (matchesSuffix(offsetAhead, "us")) return QasmTokenKind.TimeUnit.US;
            if (matchesSuffix(offsetAhead, "\u00B5s")) return QasmTokenKind.TimeUnit.US;
            if (matchesSuffix(offsetAhead, "ms")) return QasmTokenKind.TimeUnit.MS;
            if (matchesSuffix(offsetAhead, "s")) return QasmTokenKind.TimeUnit.S;
            return null;
        }

        private boolean matchesSuffix(int offsetAhead, String suffix) {
            for (var i = 0; i < suffix.length(); i++) {
                if (peek(offsetAhead + i) != suffix.charAt(i)) {
                    return false;
                }
            }
            return !isIdentifierPart(peek(offsetAhead + suffix.length()));
        }

        private void consumeTo(StringBuilder raw, int count) {
            for (var i = 0; i < count; i++) {
                raw.append((char) current);
                advance();
            }
        }

        private int peek(int ahead) {
            if (ahead < 0) throw new IllegalArgumentException("ahead must be >= 0");
            if (ahead == 0) return current;
            while (bufSize < ahead) {
                if (readerEof) return -1;
                var next = Readers.read(reader);
                if (next == -1) {
                    readerEof = true;
                    return -1;
                }
                ensureBufferCapacity(bufSize + 1);
                buffer[(bufHead + bufSize) % buffer.length] = next;
                bufSize++;
            }
            return buffer[(bufHead + ahead - 1) % buffer.length];
        }

        private void ensureBufferCapacity(int required) {
            if (required <= buffer.length) return;
            var grown = new int[buffer.length * 2];
            for (var i = 0; i < bufSize; i++) {
                grown[i] = buffer[(bufHead + i) % buffer.length];
            }
            buffer = grown;
            bufHead = 0;
        }

        private static boolean isIdentifierStart(int ch) {
            if (ch == '_' || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                return true;
            }
            if (ch < 128) return false;
            return switch (Character.getType(ch)) {
                case Character.UPPERCASE_LETTER,
                     Character.LOWERCASE_LETTER,
                     Character.TITLECASE_LETTER,
                     Character.MODIFIER_LETTER,
                     Character.OTHER_LETTER,
                     Character.LETTER_NUMBER -> true;
                default -> false;
            };
        }

        private static boolean isIdentifierPart(int ch) {
            return isIdentifierStart(ch) || isDigit(ch);
        }

        private static boolean isDigit(int ch) {
            return ch >= '0' && ch <= '9';
        }

        private static boolean isDigitForBase(int ch, QasmTokenKind.IntBase base) {
            return switch (base) {
                case BINARY -> ch == '0' || ch == '1';
                case OCTAL -> ch >= '0' && ch <= '7';
                case DECIMAL -> ch >= '0' && ch <= '9';
                case HEX -> (ch >= '0' && ch <= '9')
                        || (ch >= 'a' && ch <= 'f')
                        || (ch >= 'A' && ch <= 'F');
            };
        }

        public QasmToken nextEofToken() {
            return new QasmToken(EOF, "", span(line, column, offset, 0));
        }

        private void advance() {
            if (current == -1) return;

            var previous = current;
            if (bufSize > 0) {
                current = buffer[bufHead];
                bufHead = (bufHead + 1) % buffer.length;
                bufSize--;
            } else if (readerEof) {
                current = -1;
            } else {
                current = Readers.read(reader);
                if (current == -1) {
                    readerEof = true;
                }
            }
            offset++;

            if ((previous == '\r' && current != '\n') || previous == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
    }
}
