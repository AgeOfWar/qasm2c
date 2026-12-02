package it.unito.qasm2c.lexer;

import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QasmLexerTest {
    private final QasmLexer lexer = new QasmLexer();

    private List<QasmTokenKind> kinds(String source) {
        return lexer.tokenize(source).map(QasmToken::kind).toList();
    }

    @Test
    void emptyAndWhitespaceOnlyInputsProduceOnlyEof() {
        assertEquals(List.of(new QasmToken(new QasmTokenKind.Eof(), "", new SourceSpan(1, 1, 0, 0))), lexer.tokenize("").toList());
        assertEquals(List.of(new QasmTokenKind.Eof()), kinds("   \t\r\n  \n "));
        assertEquals(List.of(new QasmTokenKind.Eof()), kinds("// only a comment\n  // another comment"));
    }

    @Test
    void keywordsAndCaseSensitivity() {
        String source = "OPENQASM include qreg creg gate opaque measure reset barrier if openqasm If";
        assertEquals(
                List.of(
                        new QasmTokenKind.OpenQasm(),
                        new QasmTokenKind.Include(),
                        new QasmTokenKind.Qreg(),
                        new QasmTokenKind.Creg(),
                        new QasmTokenKind.Gate(),
                        new QasmTokenKind.Opaque(),
                        new QasmTokenKind.Measure(),
                        new QasmTokenKind.Reset(),
                        new QasmTokenKind.Barrier(),
                        new QasmTokenKind.If(),
                        new QasmTokenKind.Identifier("openqasm"),
                        new QasmTokenKind.Identifier("If"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void identifiersIncludingBuiltins() {
        String source = "U CX pi sin cos tan exp ln sqrt q0_1 MyGate_2";
        assertEquals(
                List.of(
                        new QasmTokenKind.Identifier("U"),
                        new QasmTokenKind.Identifier("CX"),
                        new QasmTokenKind.Identifier("pi"),
                        new QasmTokenKind.Identifier("sin"),
                        new QasmTokenKind.Identifier("cos"),
                        new QasmTokenKind.Identifier("tan"),
                        new QasmTokenKind.Identifier("exp"),
                        new QasmTokenKind.Identifier("ln"),
                        new QasmTokenKind.Identifier("sqrt"),
                        new QasmTokenKind.Identifier("q0_1"),
                        new QasmTokenKind.Identifier("MyGate_2"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void delimitersOperatorsAndDisambiguation() {
        String source = "; , ( ) [ ] { } -> == + - * / ^ -a a/b";
        assertEquals(
                List.of(
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Arrow(),
                        new QasmTokenKind.EqualEqual(),
                        new QasmTokenKind.Plus(),
                        new QasmTokenKind.Minus(),
                        new QasmTokenKind.Star(),
                        new QasmTokenKind.Slash(),
                        new QasmTokenKind.Caret(),
                        new QasmTokenKind.Minus(),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Slash(),
                        new QasmTokenKind.Identifier("b"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void commentsWithLfCrlfAndEof() {
        String source = "// first comment\r\n"
                + "qreg q[2]; // inline comment\r\n"
                + "// second comment\n"
                + "// third comment without newline";
        assertEquals(
                List.of(
                        new QasmTokenKind.Qreg(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("2"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void integerLiteralsKeepExactLexeme() {
        String source = "0 1 42 18446744073709551615";
        assertEquals(
                List.of(
                        new QasmTokenKind.IntLiteral("0"),
                        new QasmTokenKind.IntLiteral("1"),
                        new QasmTokenKind.IntLiteral("42"),
                        new QasmTokenKind.IntLiteral("18446744073709551615"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void realLiteralsKeepExactLexeme() {
        String source = "2.0 0.5 .5 1. 1e5 1E-5 3.14e+2 .25E2 0.0 1.e-3";
        assertEquals(
                List.of(
                        new QasmTokenKind.RealLiteral("2.0"),
                        new QasmTokenKind.RealLiteral("0.5"),
                        new QasmTokenKind.RealLiteral(".5"),
                        new QasmTokenKind.RealLiteral("1."),
                        new QasmTokenKind.RealLiteral("1e5"),
                        new QasmTokenKind.RealLiteral("1E-5"),
                        new QasmTokenKind.RealLiteral("3.14e+2"),
                        new QasmTokenKind.RealLiteral(".25E2"),
                        new QasmTokenKind.RealLiteral("0.0"),
                        new QasmTokenKind.RealLiteral("1.e-3"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void stringLiteralsPreserveRawLexemeAndDecodedValue() {
        String source = "\"qelib1.inc\" \"\" \"a\\\"b\\\\c\\nd\\te\\rf\"";
        assertEquals(
                List.of(
                        new QasmToken(
                                new QasmTokenKind.StringLiteral("qelib1.inc"),
                                "\"qelib1.inc\"",
                                new SourceSpan(1, 1, 0, 12)
                        ),
                        new QasmToken(
                                new QasmTokenKind.StringLiteral(""),
                                "\"\"",
                                new SourceSpan(1, 14, 13, 2)
                        ),
                        new QasmToken(
                                new QasmTokenKind.StringLiteral("a\"b\\c\nd\te\rf"),
                                "\"a\\\"b\\\\c\\nd\\te\\rf\"",
                                new SourceSpan(1, 17, 16, 18)
                        ),
                        new QasmToken(new QasmTokenKind.Eof(), "", new SourceSpan(1, 35, 34, 0))
                ),
                lexer.tokenize(source).toList()
        );
    }

    @Test
    void spansAndLexemesAcrossMultilineInput() {
        String source = "OPENQASM 2.0;\r\n"
                + "// comment\n"
                + "  if (c == 1) measure q->c / 2 - 1;";

        var tokens = lexer.tokenize(source).toList();
        assertEquals(
                List.of(
                        new QasmToken(new QasmTokenKind.OpenQasm(), "OPENQASM", new SourceSpan(1, 1, 0, 8)),
                        new QasmToken(new QasmTokenKind.RealLiteral("2.0"), "2.0", new SourceSpan(1, 10, 9, 3)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(1, 13, 12, 1)),
                        new QasmToken(new QasmTokenKind.If(), "if", new SourceSpan(3, 3, 28, 2)),
                        new QasmToken(new QasmTokenKind.LParen(), "(", new SourceSpan(3, 6, 31, 1)),
                        new QasmToken(new QasmTokenKind.Identifier("c"), "c", new SourceSpan(3, 7, 32, 1)),
                        new QasmToken(new QasmTokenKind.EqualEqual(), "==", new SourceSpan(3, 9, 34, 2)),
                        new QasmToken(new QasmTokenKind.IntLiteral("1"), "1", new SourceSpan(3, 12, 37, 1)),
                        new QasmToken(new QasmTokenKind.RParen(), ")", new SourceSpan(3, 13, 38, 1)),
                        new QasmToken(new QasmTokenKind.Measure(), "measure", new SourceSpan(3, 15, 40, 7)),
                        new QasmToken(new QasmTokenKind.Identifier("q"), "q", new SourceSpan(3, 23, 48, 1)),
                        new QasmToken(new QasmTokenKind.Arrow(), "->", new SourceSpan(3, 24, 49, 2)),
                        new QasmToken(new QasmTokenKind.Identifier("c"), "c", new SourceSpan(3, 26, 51, 1)),
                        new QasmToken(new QasmTokenKind.Slash(), "/", new SourceSpan(3, 28, 53, 1)),
                        new QasmToken(new QasmTokenKind.IntLiteral("2"), "2", new SourceSpan(3, 30, 55, 1)),
                        new QasmToken(new QasmTokenKind.Minus(), "-", new SourceSpan(3, 32, 57, 1)),
                        new QasmToken(new QasmTokenKind.IntLiteral("1"), "1", new SourceSpan(3, 34, 59, 1)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(3, 35, 60, 1)),
                        new QasmToken(new QasmTokenKind.Eof(), "", new SourceSpan(3, 36, 61, 0))
                ),
                tokens
        );
        for (var token : tokens) {
            assertEquals(token.lexeme(), source.substring(token.span().offset(), token.span().endOffset()));
        }
    }

    @Test
    void completeOpenQasmCircuit() {
        String circuit = """
                OPENQASM 2.0;
                include "qelib1.inc";
                qreg q[2];
                creg c[2];
                opaque my_opaque(theta) a;
                gate bell a, b {
                    U(pi/2, 0, pi) a;
                    CX a, b;
                }
                bell q[0], q[1];
                barrier q;
                measure q -> c;
                if (c == 1) U(sin(pi/4), cos(0.5), 0) q[0];
                reset q[1];
                """;

        assertEquals(
                List.of(
                        new QasmTokenKind.OpenQasm(),
                        new QasmTokenKind.RealLiteral("2.0"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Include(),
                        new QasmTokenKind.StringLiteral("qelib1.inc"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Qreg(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("2"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Creg(),
                        new QasmTokenKind.Identifier("c"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("2"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Opaque(),
                        new QasmTokenKind.Identifier("my_opaque"),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.Identifier("theta"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Gate(),
                        new QasmTokenKind.Identifier("bell"),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Identifier("b"),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.Identifier("U"),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.Identifier("pi"),
                        new QasmTokenKind.Slash(),
                        new QasmTokenKind.IntLiteral("2"),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.IntLiteral("0"),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Identifier("pi"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Identifier("CX"),
                        new QasmTokenKind.Identifier("a"),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Identifier("b"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Identifier("bell"),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("0"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("1"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Barrier(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Measure(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.Arrow(),
                        new QasmTokenKind.Identifier("c"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.If(),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.Identifier("c"),
                        new QasmTokenKind.EqualEqual(),
                        new QasmTokenKind.IntLiteral("1"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Identifier("U"),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.Identifier("sin"),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.Identifier("pi"),
                        new QasmTokenKind.Slash(),
                        new QasmTokenKind.IntLiteral("4"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Identifier("cos"),
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.RealLiteral("0.5"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.IntLiteral("0"),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("0"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Reset(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("1"),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Eof()
                ),
                kinds(circuit)
        );
    }

    @Test
    void bufferedReaderParityAndLazyStreaming() {
        String source = "OPENQASM 2.0;\n@";
        List<QasmToken> prefix = lexer.tokenize(new BufferedReader(new StringReader(source)))
                .limit(3)
                .toList();
        assertEquals(
                List.of(
                        new QasmToken(new QasmTokenKind.OpenQasm(), "OPENQASM", new SourceSpan(1, 1, 0, 8)),
                        new QasmToken(new QasmTokenKind.RealLiteral("2.0"), "2.0", new SourceSpan(1, 10, 9, 3)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(1, 13, 12, 1))
                ),
                prefix
        );

        String valid = "qreg q[1];";
        assertEquals(
                lexer.tokenize(valid).toList(),
                lexer.tokenize(new BufferedReader(new StringReader(valid))).toList()
        );
    }

    @Test
    void errorsReportAccurateSpan() {
        QasmLexerException unexpected = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("OPENQASM 2.0;\r\n  @").toList()
        );
        assertEquals(new SourceSpan(2, 3, 17, 1), unexpected.getSpan());
        assertEquals(2, unexpected.getLine());
        assertEquals(3, unexpected.getColumn());

        QasmLexerException singleEquals = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("if (c = 1)").toList()
        );
        assertEquals(new SourceSpan(1, 7, 6, 1), singleEquals.getSpan());

        QasmLexerException loneDot = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize(" . ").toList()
        );
        assertEquals(new SourceSpan(1, 2, 1, 1), loneDot.getSpan());

        for (String badReal : List.of("1e", "1e+", "1.2E-")) {
            QasmLexerException ex = assertThrows(
                    QasmLexerException.class,
                    () -> lexer.tokenize("x " + badReal).toList()
            );
            assertEquals(new SourceSpan(1, 3, 2, badReal.length()), ex.getSpan());
        }

        for (String badInt : List.of("01", "00")) {
            QasmLexerException ex = assertThrows(
                    QasmLexerException.class,
                    () -> lexer.tokenize("\n " + badInt).toList()
            );
            assertEquals(new SourceSpan(2, 2, 2, badInt.length()), ex.getSpan());
        }

        QasmLexerException unterminatedEof = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("include \"abc").toList()
        );
        assertEquals(new SourceSpan(1, 9, 8, 4), unterminatedEof.getSpan());

        QasmLexerException unterminatedNewline = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("include \"abc\n\"").toList()
        );
        assertEquals(new SourceSpan(1, 9, 8, 4), unterminatedNewline.getSpan());

        QasmLexerException invalidEscape = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("\"ab\\q\"").toList()
        );
        assertEquals(new SourceSpan(1, 4, 3, 2), invalidEscape.getSpan());
    }

    @Test
    void sourceSpanValidatesBounds() {
        assertThrows(NullPointerException.class, () -> new SourceSpan(null, 1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SourceSpan("   ", 1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SourceSpan(0, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SourceSpan(1, 0, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SourceSpan(1, 1, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SourceSpan(1, 1, 0, -1));

        var start = new SourceSpan("a.qasm", 1, 3, 2, 2);
        var end = new SourceSpan("a.qasm", 2, 5, 10, 3);
        var other = new SourceSpan("b.qasm", 2, 5, 10, 3);
        assertEquals(4, start.endOffset());
        assertEquals(new SourceSpan("a.qasm", 1, 3, 2, 11), start.merge(end));
        assertThrows(IllegalArgumentException.class, () -> end.merge(start));
        assertThrows(IllegalArgumentException.class, () -> start.merge(other));
    }

    @Test
    void tokenizePreservesCustomSourceName() {
        var source = "OPENQASM 2.0;\n@";
        var fromString = lexer.tokenize("OPENQASM 2.0;", "bell.qasm").toList();
        var fromReader = lexer.tokenize(new StringReader("OPENQASM 2.0;"), "bell.qasm").toList();
        assertEquals(fromString, fromReader);
        for (var token : fromString) {
            assertEquals("bell.qasm", token.span().source());
        }

        var ex = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize(source, "bell.qasm").toList()
        );
        assertEquals("bell.qasm", ex.getSource());
        assertEquals("bell.qasm", ex.getSpan().source());
    }

    @Test
    void nullInputsAndReaderIoFailure() {
        assertThrows(NullPointerException.class, () -> lexer.tokenize((String) null));
        assertThrows(NullPointerException.class, () -> lexer.tokenize((BufferedReader) null));

        BufferedReader failingReader = new BufferedReader(new Reader() {
            @Override
            public int read(char[] cbuf, int off, int len) throws IOException {
                throw new IOException("boom");
            }

            @Override
            public void close() {
            }
        });

        assertThrows(
                UncheckedIOException.class,
                () -> lexer.tokenize(failingReader).toList()
        );
    }
}
