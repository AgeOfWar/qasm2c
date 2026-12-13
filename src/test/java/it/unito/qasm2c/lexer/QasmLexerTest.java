package it.unito.qasm2c.lexer;

import it.unito.qasm2c.lexer.QasmTokenKind.IntBase;
import it.unito.qasm2c.lexer.QasmTokenKind.TimeUnit;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QasmLexerTest {
    private final QasmLexer lexer = new QasmLexer();

    private List<QasmTokenKind> kinds(String source) {
        return lexer.tokenize(source).map(QasmToken::kind).toList();
    }

    @Test
    void emptyWhitespaceAndCommentsProduceOnlyEof() {
        assertEquals(List.of(new QasmToken(new QasmTokenKind.Eof(), "", new SourceSpan(1, 1, 0, 0))), lexer.tokenize("").toList());
        assertEquals(List.of(new QasmTokenKind.Eof()), kinds("   \t\r\n  \n "));
        assertEquals(List.of(new QasmTokenKind.Eof()), kinds("// line comment\n/* block comment */ /**/"));
        assertEquals(List.of(new QasmTokenKind.Eof()), kinds("/* multi\r\n * line\n comment */\n// trailing"));
    }

    @Test
    void allKeywordsAndCaseSensitivity() {
        var source = "OPENQASM 3.0; include \"a\"; defcalgrammar \"g\"; def gate extern box let "
                + "break continue if else end return for while in switch case default nop "
                + "input output const readonly mutable qubit bool bit int uint float angle complex array void duration stretch "
                + "gphase inv pow ctrl negctrl durationof delay reset measure barrier im pragma\n"
                + "cal {} defcal x $0 {} "
                + "openqasm If qreg creg opaque";

        assertEquals(
                List.of(
                        new QasmTokenKind.OpenQasm(),
                        new QasmTokenKind.VersionSpecifier("3.0"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Include(),
                        new QasmTokenKind.StringLiteral("a"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.DefcalGrammar(),
                        new QasmTokenKind.StringLiteral("g"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Def(),
                        new QasmTokenKind.Gate(),
                        new QasmTokenKind.Extern(),
                        new QasmTokenKind.Box(),
                        new QasmTokenKind.Let(),
                        new QasmTokenKind.Break(),
                        new QasmTokenKind.Continue(),
                        new QasmTokenKind.If(),
                        new QasmTokenKind.Else(),
                        new QasmTokenKind.End(),
                        new QasmTokenKind.Return(),
                        new QasmTokenKind.For(),
                        new QasmTokenKind.While(),
                        new QasmTokenKind.In(),
                        new QasmTokenKind.Switch(),
                        new QasmTokenKind.Case(),
                        new QasmTokenKind.Default(),
                        new QasmTokenKind.Nop(),
                        new QasmTokenKind.Input(),
                        new QasmTokenKind.Output(),
                        new QasmTokenKind.Const(),
                        new QasmTokenKind.Readonly(),
                        new QasmTokenKind.Mutable(),
                        new QasmTokenKind.Qubit(),
                        new QasmTokenKind.Bool(),
                        new QasmTokenKind.Bit(),
                        new QasmTokenKind.Int(),
                        new QasmTokenKind.Uint(),
                        new QasmTokenKind.Float(),
                        new QasmTokenKind.Angle(),
                        new QasmTokenKind.Complex(),
                        new QasmTokenKind.Array(),
                        new QasmTokenKind.Void(),
                        new QasmTokenKind.Duration(),
                        new QasmTokenKind.Stretch(),
                        new QasmTokenKind.Gphase(),
                        new QasmTokenKind.Inv(),
                        new QasmTokenKind.Pow(),
                        new QasmTokenKind.Ctrl(),
                        new QasmTokenKind.Negctrl(),
                        new QasmTokenKind.DurationOf(),
                        new QasmTokenKind.Delay(),
                        new QasmTokenKind.Reset(),
                        new QasmTokenKind.Measure(),
                        new QasmTokenKind.Barrier(),
                        new QasmTokenKind.Imag(),
                        new QasmTokenKind.Pragma(),
                        new QasmTokenKind.Cal(),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Defcal(),
                        new QasmTokenKind.Identifier("x"),
                        new QasmTokenKind.HardwareQubit("$0"),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Identifier("openqasm"),
                        new QasmTokenKind.Identifier("If"),
                        new QasmTokenKind.Identifier("qreg"),
                        new QasmTokenKind.Identifier("creg"),
                        new QasmTokenKind.Identifier("opaque"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void identifiersIncludingUnderscoreAndUnicode() {
        var source = "U CX pi sin _tmp _q0 MyGate_2 π θ λ φ γ";
        assertEquals(
                List.of(
                        new QasmTokenKind.Identifier("U"),
                        new QasmTokenKind.Identifier("CX"),
                        new QasmTokenKind.Identifier("pi"),
                        new QasmTokenKind.Identifier("sin"),
                        new QasmTokenKind.Identifier("_tmp"),
                        new QasmTokenKind.Identifier("_q0"),
                        new QasmTokenKind.Identifier("MyGate_2"),
                        new QasmTokenKind.Identifier("π"),
                        new QasmTokenKind.Identifier("θ"),
                        new QasmTokenKind.Identifier("λ"),
                        new QasmTokenKind.Identifier("φ"),
                        new QasmTokenKind.Identifier("γ"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void delimitersAndAllOperatorsWithMaximalMunch() {
        var source = "( ) [ ] { } : ; . , @ "
                + "= -> + ++ - * ** / % | || & && ^ ~ ! "
                + "== != < <= > >= << >> "
                + "+= -= *= /= %= &= |= ^= <<= >>= **=";

        assertEquals(
                List.of(
                        new QasmTokenKind.LParen(),
                        new QasmTokenKind.RParen(),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Colon(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Dot(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.At(),
                        new QasmTokenKind.Equal(),
                        new QasmTokenKind.Arrow(),
                        new QasmTokenKind.Plus(),
                        new QasmTokenKind.PlusPlus(),
                        new QasmTokenKind.Minus(),
                        new QasmTokenKind.Star(),
                        new QasmTokenKind.StarStar(),
                        new QasmTokenKind.Slash(),
                        new QasmTokenKind.Percent(),
                        new QasmTokenKind.Pipe(),
                        new QasmTokenKind.PipePipe(),
                        new QasmTokenKind.Amp(),
                        new QasmTokenKind.AmpAmp(),
                        new QasmTokenKind.Caret(),
                        new QasmTokenKind.Tilde(),
                        new QasmTokenKind.Bang(),
                        new QasmTokenKind.EqualEqual(),
                        new QasmTokenKind.BangEqual(),
                        new QasmTokenKind.Less(),
                        new QasmTokenKind.LessEqual(),
                        new QasmTokenKind.Greater(),
                        new QasmTokenKind.GreaterEqual(),
                        new QasmTokenKind.ShiftLeft(),
                        new QasmTokenKind.ShiftRight(),
                        new QasmTokenKind.PlusEqual(),
                        new QasmTokenKind.MinusEqual(),
                        new QasmTokenKind.StarEqual(),
                        new QasmTokenKind.SlashEqual(),
                        new QasmTokenKind.PercentEqual(),
                        new QasmTokenKind.AmpEqual(),
                        new QasmTokenKind.PipeEqual(),
                        new QasmTokenKind.CaretEqual(),
                        new QasmTokenKind.ShiftLeftEqual(),
                        new QasmTokenKind.ShiftRightEqual(),
                        new QasmTokenKind.StarStarEqual(),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void integerFloatImaginaryAndTimingLiterals() {
        var source = "0 007 1_000_000 0b10_1 0B01 0o7_5 0x1a_F 0XDEAD_BEEF "
                + "2.0 .5 1. 1_2.3_4e-2 1.e-3 "
                + "3im 2.5 im 3 imag 3\nim "
                + "10dt 10 ns 2.5us 5µs 1ms 4s 10 switch 10 s1 10\nns";

        assertEquals(
                List.of(
                        new QasmTokenKind.IntLiteral("0", IntBase.DECIMAL),
                        new QasmTokenKind.IntLiteral("007", IntBase.DECIMAL),
                        new QasmTokenKind.IntLiteral("1000000", IntBase.DECIMAL),
                        new QasmTokenKind.IntLiteral("101", IntBase.BINARY),
                        new QasmTokenKind.IntLiteral("01", IntBase.BINARY),
                        new QasmTokenKind.IntLiteral("75", IntBase.OCTAL),
                        new QasmTokenKind.IntLiteral("1aF", IntBase.HEX),
                        new QasmTokenKind.IntLiteral("DEADBEEF", IntBase.HEX),
                        new QasmTokenKind.FloatLiteral("2.0"),
                        new QasmTokenKind.FloatLiteral(".5"),
                        new QasmTokenKind.FloatLiteral("1."),
                        new QasmTokenKind.FloatLiteral("12.34e-2"),
                        new QasmTokenKind.FloatLiteral("1.e-3"),
                        new QasmTokenKind.ImaginaryLiteral("3"),
                        new QasmTokenKind.ImaginaryLiteral("2.5"),
                        new QasmTokenKind.IntLiteral("3", IntBase.DECIMAL),
                        new QasmTokenKind.Identifier("imag"),
                        new QasmTokenKind.IntLiteral("3", IntBase.DECIMAL),
                        new QasmTokenKind.Imag(),
                        new QasmTokenKind.TimingLiteral("10", TimeUnit.DT),
                        new QasmTokenKind.TimingLiteral("10", TimeUnit.NS),
                        new QasmTokenKind.TimingLiteral("2.5", TimeUnit.US),
                        new QasmTokenKind.TimingLiteral("5", TimeUnit.US),
                        new QasmTokenKind.TimingLiteral("1", TimeUnit.MS),
                        new QasmTokenKind.TimingLiteral("4", TimeUnit.S),
                        new QasmTokenKind.IntLiteral("10", IntBase.DECIMAL),
                        new QasmTokenKind.Switch(),
                        new QasmTokenKind.IntLiteral("10", IntBase.DECIMAL),
                        new QasmTokenKind.Identifier("s1"),
                        new QasmTokenKind.IntLiteral("10", IntBase.DECIMAL),
                        new QasmTokenKind.Identifier("ns"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void booleanBitstringAndHardwareQubitLiterals() {
        var source = "true false \"0\" \"1010\" \"01_10\" $0 $42";
        assertEquals(
                List.of(
                        new QasmTokenKind.BooleanLiteral(true),
                        new QasmTokenKind.BooleanLiteral(false),
                        new QasmTokenKind.BitstringLiteral("0"),
                        new QasmTokenKind.BitstringLiteral("1010"),
                        new QasmTokenKind.BitstringLiteral("0110"),
                        new QasmTokenKind.HardwareQubit("$0"),
                        new QasmTokenKind.HardwareQubit("$42"),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void specialModesVersionIncludePragmaAnnotationsAndCalibrationBlocks() {
        var source = """
                OPENQASM 3;
                OPENQASM ;
                include 'custom\\dir/lib.inc';
                defcalgrammar "openpulse";
                #pragma target backend --opt
                pragma hint 123
                @qos.keep
                @circuit.schedule asap
                array[int[32], #dim=2] arr;
                cal {
                    if (true) { play(ch, wf); }
                }
                defcal x $0 { play(drive, p); }
                qubit q;
                """;

        assertEquals(
                List.of(
                        new QasmTokenKind.OpenQasm(),
                        new QasmTokenKind.VersionSpecifier("3"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.OpenQasm(),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Include(),
                        new QasmTokenKind.StringLiteral("custom\\dir/lib.inc"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.DefcalGrammar(),
                        new QasmTokenKind.StringLiteral("openpulse"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Pragma(),
                        new QasmTokenKind.RemainingLineContent("target backend --opt"),
                        new QasmTokenKind.Pragma(),
                        new QasmTokenKind.RemainingLineContent("hint 123"),
                        new QasmTokenKind.AnnotationKeyword("qos.keep"),
                        new QasmTokenKind.AnnotationKeyword("circuit.schedule"),
                        new QasmTokenKind.RemainingLineContent("asap"),
                        new QasmTokenKind.Array(),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.Int(),
                        new QasmTokenKind.LBracket(),
                        new QasmTokenKind.IntLiteral("32", IntBase.DECIMAL),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Comma(),
                        new QasmTokenKind.Dim(),
                        new QasmTokenKind.Equal(),
                        new QasmTokenKind.IntLiteral("2", IntBase.DECIMAL),
                        new QasmTokenKind.RBracket(),
                        new QasmTokenKind.Identifier("arr"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Cal(),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.CalibrationBlock("\n    if (true) { play(ch, wf); }\n"),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Defcal(),
                        new QasmTokenKind.Identifier("x"),
                        new QasmTokenKind.HardwareQubit("$0"),
                        new QasmTokenKind.LBrace(),
                        new QasmTokenKind.CalibrationBlock(" play(drive, p); "),
                        new QasmTokenKind.RBrace(),
                        new QasmTokenKind.Qubit(),
                        new QasmTokenKind.Identifier("q"),
                        new QasmTokenKind.Semicolon(),
                        new QasmTokenKind.Eof()
                ),
                kinds(source)
        );
    }

    @Test
    void bundledStdgatesResourceTokenizesCleanly() throws IOException {
        try (var stream = QasmLexer.class.getResourceAsStream("/stdlib/stdgates.inc")) {
            assertNotNull(stream);
            var stdgatesSource = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            var tokenKinds = kinds(stdgatesSource);

            assertTrue(tokenKinds.contains(new QasmTokenKind.Gate()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Gphase()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Ctrl()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Pow()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Inv()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.At()));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Identifier("λ")));
            assertTrue(tokenKinds.contains(new QasmTokenKind.Identifier("π")));
            assertEquals(new QasmTokenKind.Eof(), tokenKinds.getLast());
        }
    }

    @Test
    void spansAndLexemesAcrossMultilineInput() {
        var source = "OPENQASM 3.0;\r\n"
                + "/* block\n"
                + "   comment */ @tag arg\n"
                + "  delay[10 us] $0;";

        var tokens = lexer.tokenize(source).toList();
        assertEquals(
                List.of(
                        new QasmToken(new QasmTokenKind.OpenQasm(), "OPENQASM", new SourceSpan(1, 1, 0, 8)),
                        new QasmToken(new QasmTokenKind.VersionSpecifier("3.0"), "3.0", new SourceSpan(1, 10, 9, 3)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(1, 13, 12, 1)),
                        new QasmToken(new QasmTokenKind.AnnotationKeyword("tag"), "@tag", new SourceSpan(3, 15, 38, 4)),
                        new QasmToken(new QasmTokenKind.RemainingLineContent("arg"), "arg", new SourceSpan(3, 20, 43, 3)),
                        new QasmToken(new QasmTokenKind.Delay(), "delay", new SourceSpan(4, 3, 49, 5)),
                        new QasmToken(new QasmTokenKind.LBracket(), "[", new SourceSpan(4, 8, 54, 1)),
                        new QasmToken(new QasmTokenKind.TimingLiteral("10", TimeUnit.US), "10 us", new SourceSpan(4, 9, 55, 5)),
                        new QasmToken(new QasmTokenKind.RBracket(), "]", new SourceSpan(4, 14, 60, 1)),
                        new QasmToken(new QasmTokenKind.HardwareQubit("$0"), "$0", new SourceSpan(4, 16, 62, 2)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(4, 18, 64, 1)),
                        new QasmToken(new QasmTokenKind.Eof(), "", new SourceSpan(4, 19, 65, 0))
                ),
                tokens
        );
        for (var token : tokens) {
            assertEquals(token.lexeme(), source.substring(token.span().offset(), token.span().endOffset()));
        }
    }

    @Test
    void bufferedReaderParityAndLazyStreaming() {
        var source = "OPENQASM 3.0;\n?";
        var prefix = lexer.tokenize(new BufferedReader(new StringReader(source)))
                .limit(3)
                .toList();
        assertEquals(
                List.of(
                        new QasmToken(new QasmTokenKind.OpenQasm(), "OPENQASM", new SourceSpan(1, 1, 0, 8)),
                        new QasmToken(new QasmTokenKind.VersionSpecifier("3.0"), "3.0", new SourceSpan(1, 10, 9, 3)),
                        new QasmToken(new QasmTokenKind.Semicolon(), ";", new SourceSpan(1, 13, 12, 1))
                ),
                prefix
        );

        var valid = "OPENQASM 3.0;\nqubit[1] q;\n";
        assertEquals(
                lexer.tokenize(valid).toList(),
                lexer.tokenize(new BufferedReader(new StringReader(valid))).toList()
        );
    }

    @Test
    void errorsReportAccurateSpan() {
        var unexpected = assertThrows(
                QasmLexerException.class,
                () -> lexer.tokenize("OPENQASM 3.0;\r\n  ?").toList()
        );
        assertEquals(new SourceSpan(2, 3, 17, 1), unexpected.getSpan());
        assertEquals(2, unexpected.getLine());
        assertEquals(3, unexpected.getColumn());

        for (var badChar : List.of("?", "`", "'a'")) {
            var ex = assertThrows(QasmLexerException.class, () -> lexer.tokenize(badChar).toList());
            assertEquals(new SourceSpan(1, 1, 0, 1), ex.getSpan());
        }

        var badDirective = assertThrows(QasmLexerException.class, () -> lexer.tokenize("#bad").toList());
        assertEquals(new SourceSpan(1, 1, 0, 4), badDirective.getSpan());

        var emptyHardwareQubit = assertThrows(QasmLexerException.class, () -> lexer.tokenize("$ ").toList());
        assertEquals(new SourceSpan(1, 1, 0, 1), emptyHardwareQubit.getSpan());

        for (var badRadix : List.of("0b", "0b2", "0b102", "0o8", "0xG", "0x1_")) {
            var ex = assertThrows(QasmLexerException.class, () -> lexer.tokenize(badRadix).toList());
            assertEquals(new SourceSpan(1, 1, 0, badRadix.length()), ex.getSpan());
        }

        for (var badUnderscore : List.of("1_", "1__0", "1_a")) {
            assertThrows(QasmLexerException.class, () -> lexer.tokenize(badUnderscore).toList());
        }

        for (var badFloat : List.of("1e", "1e+", "1.2E-")) {
            var ex = assertThrows(
                    QasmLexerException.class,
                    () -> lexer.tokenize("x " + badFloat).toList()
            );
            assertEquals(new SourceSpan(1, 3, 2, badFloat.length()), ex.getSpan());
        }

        assertEquals(new SourceSpan(1, 1, 0, 2), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"\"").toList()).getSpan());
        assertEquals(new SourceSpan(1, 2, 1, 1), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"abc\"").toList()).getSpan());
        assertEquals(new SourceSpan(1, 4, 3, 1), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"01_\"").toList()).getSpan());
        assertEquals(new SourceSpan(1, 3, 2, 1), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"0__1\"").toList()).getSpan());
        assertEquals(new SourceSpan(1, 1, 0, 3), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"01").toList()).getSpan());
        assertEquals(new SourceSpan(1, 1, 0, 3), assertThrows(QasmLexerException.class, () -> lexer.tokenize("\"01\n\"").toList()).getSpan());

        assertEquals(new SourceSpan(1, 9, 8, 2), assertThrows(QasmLexerException.class, () -> lexer.tokenize("include \"\"").toList()).getSpan());
        assertEquals(new SourceSpan(1, 9, 8, 4), assertThrows(QasmLexerException.class, () -> lexer.tokenize("include \"abc").toList()).getSpan());
        assertEquals(new SourceSpan(1, 9, 8, 4), assertThrows(QasmLexerException.class, () -> lexer.tokenize("include \"abc\n\"").toList()).getSpan());

        assertEquals(new SourceSpan(1, 1, 0, 6), assertThrows(QasmLexerException.class, () -> lexer.tokenize("/* abc").toList()).getSpan());
        assertEquals(new SourceSpan(1, 1, 0, 3), assertThrows(QasmLexerException.class, () -> lexer.tokenize("/*/").toList()).getSpan());

        assertEquals(new SourceSpan(1, 6, 5, 8), assertThrows(QasmLexerException.class, () -> lexer.tokenize("cal { play();").toList()).getSpan());
    }

    @Test
    void tokenizePreservesCustomSourceName() {
        var source = "OPENQASM 3.0;\n?";
        var fromString = lexer.tokenize("OPENQASM 3.0;", "bell.qasm").toList();
        var fromReader = lexer.tokenize(new StringReader("OPENQASM 3.0;"), "bell.qasm").toList();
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
    void nullInputsAndReaderIoFailure() {
        assertThrows(NullPointerException.class, () -> lexer.tokenize((String) null));
        assertThrows(NullPointerException.class, () -> lexer.tokenize((BufferedReader) null));

        var failingReader = new BufferedReader(new Reader() {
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
