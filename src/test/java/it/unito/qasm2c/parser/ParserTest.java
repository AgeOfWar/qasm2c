package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.lexer.QasmTokenKind.TimeUnit;
import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserTest {
    private static final SourceSpan DUMMY_SPAN = new SourceSpan(1, 1, 0, 0);

    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();

    private Program parseSource(String source) {
        return parser.parse(lexer.tokenize(source));
    }

    private Expression parseExpr(String exprSource) {
        var program = parseSource("OPENQASM 3.0;\n" + exprSource + ";");
        var stmt = assertInstanceOf(ExpressionStatement.class, program.statements().getFirst());
        return stripSpans(stmt.expression());
    }

    @Test
    void parsesAllBinaryAndUnaryOperatorsWithCorrectPrecedenceAndAssociativity() {
        assertEquals(
                new Expression.Binary(
                        BinaryOperation.LOGICAL_OR,
                        new Expression.Identifier("a", DUMMY_SPAN),
                        new Expression.Binary(
                                BinaryOperation.LOGICAL_AND,
                                new Expression.Identifier("b", DUMMY_SPAN),
                                new Expression.Binary(
                                        BinaryOperation.BIT_OR,
                                        new Expression.Identifier("c", DUMMY_SPAN),
                                        new Expression.Binary(
                                                BinaryOperation.BIT_XOR,
                                                new Expression.Identifier("d", DUMMY_SPAN),
                                                new Expression.Binary(
                                                        BinaryOperation.BIT_AND,
                                                        new Expression.Identifier("e", DUMMY_SPAN),
                                                        new Expression.Binary(
                                                                BinaryOperation.EQ,
                                                                new Expression.Identifier("f", DUMMY_SPAN),
                                                                new Expression.Binary(
                                                                        BinaryOperation.LT,
                                                                        new Expression.Identifier("g", DUMMY_SPAN),
                                                                        new Expression.Binary(
                                                                                BinaryOperation.SHL,
                                                                                new Expression.Identifier("h", DUMMY_SPAN),
                                                                                new Expression.Binary(
                                                                                        BinaryOperation.ADD,
                                                                                        new Expression.Identifier("i", DUMMY_SPAN),
                                                                                        new Expression.Binary(
                                                                                                BinaryOperation.MUL,
                                                                                                new Expression.Identifier("j", DUMMY_SPAN),
                                                                                                new Expression.Binary(
                                                                                                        BinaryOperation.POW,
                                                                                                        new Expression.Identifier("k", DUMMY_SPAN),
                                                                                                        new Expression.Identifier("l", DUMMY_SPAN),
                                                                                                        DUMMY_SPAN
                                                                                                ),
                                                                                                DUMMY_SPAN
                                                                                        ),
                                                                                        DUMMY_SPAN
                                                                                ),
                                                                                DUMMY_SPAN
                                                                        ),
                                                                        DUMMY_SPAN
                                                                ),
                                                                DUMMY_SPAN
                                                        ),
                                                        DUMMY_SPAN
                                                ),
                                                DUMMY_SPAN
                                        ),
                                        DUMMY_SPAN
                                ),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseExpr("a || b && c | d ^ e & f == g < h << i + j * k ** l")
        );

        assertEquals(
                new Expression.Binary(
                        BinaryOperation.POW,
                        new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                        new Expression.Binary(
                                BinaryOperation.POW,
                                new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseExpr("2 ** 3 ** 2")
        );

        assertEquals(
                new Expression.Unary(
                        UnaryOperation.NEGATE,
                        new Expression.Binary(
                                BinaryOperation.POW,
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseExpr("-2 ** 3")
        );

        assertEquals(
                new Expression.Binary(
                        BinaryOperation.POW,
                        new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                        new Expression.Unary(
                                UnaryOperation.NEGATE,
                                new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseExpr("2 ** -3")
        );

        assertEquals(
                new Expression.Unary(
                        UnaryOperation.BIT_NOT,
                        new Expression.Unary(
                                UnaryOperation.LOGICAL_NOT,
                                new Expression.Unary(
                                        UnaryOperation.PLUS,
                                        new Expression.Identifier("x", DUMMY_SPAN),
                                        DUMMY_SPAN
                                ),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseExpr("~!+x")
        );

        var mixedBin = parseExpr("1 - 2 + 3 * 4 / 5 % 2 << 1 >> 1 <= 3 > 1 >= 0 != false");
        assertInstanceOf(Expression.Binary.class, mixedBin);
    }

    @Test
    void parsesAllLiteralsCastsDurationOfCallsAndIndexing() {
        assertEquals(new Expression.IntLiteral(BigInteger.valueOf(5), DUMMY_SPAN), parseExpr("0b101"));
        assertEquals(new Expression.IntLiteral(BigInteger.valueOf(61), DUMMY_SPAN), parseExpr("0o75"));
        assertEquals(new Expression.IntLiteral(BigInteger.valueOf(42), DUMMY_SPAN), parseExpr("0x2A"));
        assertEquals(new Expression.FloatLiteral(1.25, DUMMY_SPAN), parseExpr("1.25"));
        assertEquals(new Expression.ImaginaryLiteral(0.5, DUMMY_SPAN), parseExpr("0.5im"));
        assertEquals(new Expression.BooleanLiteral(true, DUMMY_SPAN), parseExpr("true"));
        assertEquals(new Expression.BitstringLiteral("1010", DUMMY_SPAN), parseExpr("\"10_10\""));
        assertEquals(new Expression.TimingLiteral(100.0, TimeUnit.NS, DUMMY_SPAN), parseExpr("100ns"));
        assertEquals(new Expression.HardwareQubit("$3", DUMMY_SPAN), parseExpr("$3"));

        var castExpr = assertInstanceOf(Expression.Cast.class, parseExpr("float[64](x)"));
        assertInstanceOf(ScalarType.Float.class, castExpr.targetType());

        var durationExpr = assertInstanceOf(Expression.DurationOf.class, parseExpr("durationof({ h q[0]; })"));
        assertEquals(1, durationExpr.body().statements().size());

        var indexedCall = assertInstanceOf(Expression.Index.class, parseExpr("fn(a, b,)[0:2:6]"));
        assertInstanceOf(Expression.FunctionCall.class, indexedCall.target());
        var items = assertInstanceOf(IndexOperator.Items.class, indexedCall.index());
        var range = assertInstanceOf(IndexElement.Range.class, items.items().getFirst()).range();
        assertTrue(range.start().isPresent());
        assertTrue(range.step().isPresent());
        assertTrue(range.end().isPresent());
    }

    @Test
    void parsesDeclarationsTypesIoAndAliases() {
        var source = """
                OPENQASM 3.0;
                qubit q0;
                qubit[3] q;
                bit b;
                int[32] i = 1;
                uint[8] u = 0xFF;
                float[64] f = 1.5;
                angle[32] a = pi / 2;
                bool ok = false;
                duration dt = 10ms;
                stretch s;
                complex[float[64]] z = 1.0 + 2.0im;
                complex z_default;
                array[int[32], 2, 3] mat = {{1, 2, 3}, {4, 5, 6},};
                const float[64] C = 2.0;
                input angle[32] inp;
                output bit[2] outp;
                let pair = q[{0, 2}] ++ q[1:];
                """;

        var program = parseSource(source);
        assertEquals(Optional.of("3.0"), program.version());
        assertEquals(17, program.statements().size());

        var q0 = assertInstanceOf(QuantumDeclaration.class, program.statements().get(0));
        assertTrue(q0.type().size().isEmpty());
        var q = assertInstanceOf(QuantumDeclaration.class, program.statements().get(1));
        assertTrue(q.type().size().isPresent());

        var mat = assertInstanceOf(ClassicalDeclaration.class, program.statements().get(12));
        var arrType = assertInstanceOf(ArrayType.class, mat.type());
        assertEquals(2, arrType.dimensions().size());
        var arrLit = assertInstanceOf(Expression.ArrayLiteral.class, mat.initializer().orElseThrow());
        assertEquals(2, arrLit.elements().size());

        var cDecl = assertInstanceOf(ConstDeclaration.class, program.statements().get(13));
        assertEquals("C", cDecl.name());

        var inDecl = assertInstanceOf(IoDeclaration.class, program.statements().get(14));
        assertEquals(IoDirection.INPUT, inDecl.direction());
        var outDecl = assertInstanceOf(IoDeclaration.class, program.statements().get(15));
        assertEquals(IoDirection.OUTPUT, outDecl.direction());

        var letDecl = assertInstanceOf(AliasDeclaration.class, program.statements().get(16));
        assertEquals(2, letDecl.values().size());
    }

    @Test
    void parsesGatesSubroutinesExternCalAndDefcal() {
        var source = """
                pragma target simulator --fast
                @qos.keep
                @schedule.asap immediate
                include "stdgates.inc";
                defcalgrammar "openpulse";
                gate custom(theta, phi,) a, b, {
                    h a;
                    ctrl @ x a, b;
                    gphase(-theta);
                }
                def helper(qubit[2] q, readonly array[int[32], #dim=1] r, mutable array[float[64], 4] m) -> bit {
                    bit x = measure q[0];
                    return measure q[1];
                }
                extern ext_fn(int[32], readonly array[float[64], 2],) -> float[64];
                cal {}
                cal { play(d0, wf); }
                defcal measure $0 -> bit { capture(ch0); }
                defcal reset q0 { reset_pulse(q0); }
                defcal delay(100ns) $0 { wait(100ns); }
                defcal rx(angle[32] theta, pi / 2) $0 { pulse(theta); }
                """;

        var program = parseSource(source);
        assertEquals(Optional.empty(), program.version());
        assertEquals(12, program.statements().size());

        var pragma = assertInstanceOf(Pragma.class, program.statements().get(0));
        assertEquals("target simulator --fast", pragma.content());

        var annotated = assertInstanceOf(AnnotatedStatement.class, program.statements().get(1));
        assertEquals(2, annotated.annotations().size());
        assertEquals(Optional.empty(), annotated.annotations().get(0).content());
        assertEquals(Optional.of("immediate"), annotated.annotations().get(1).content());
        assertInstanceOf(Include.class, annotated.statement());

        assertInstanceOf(DefcalGrammar.class, program.statements().get(2));

        var gate = assertInstanceOf(GateDeclaration.class, program.statements().get(3));
        assertEquals(List.of("theta", "phi"), gate.params());
        assertEquals(List.of("a", "b"), gate.qubits());
        assertEquals(3, gate.body().statements().size());

        var def = assertInstanceOf(DefDeclaration.class, program.statements().get(4));
        assertEquals(3, def.parameters().size());
        var ref1 = assertInstanceOf(ArrayReferenceType.class, def.parameters().get(1).type());
        assertEquals(ArrayMutability.READONLY, ref1.mutability());
        assertInstanceOf(ArrayRefDimensions.Dim.class, ref1.dimensions());
        var ref2 = assertInstanceOf(ArrayReferenceType.class, def.parameters().get(2).type());
        assertEquals(ArrayMutability.MUTABLE, ref2.mutability());
        assertInstanceOf(ArrayRefDimensions.Explicit.class, ref2.dimensions());
        assertTrue(def.returnType().isPresent());

        var ext = assertInstanceOf(ExternDeclaration.class, program.statements().get(5));
        assertEquals(2, ext.parameters().size());

        var calEmpty = assertInstanceOf(CalStatement.class, program.statements().get(6));
        assertEquals(Optional.empty(), calEmpty.body());
        var calNonEmpty = assertInstanceOf(CalStatement.class, program.statements().get(7));
        assertEquals(Optional.of(" play(d0, wf); "), calNonEmpty.body());

        var d1 = assertInstanceOf(DefcalStatement.class, program.statements().get(8));
        assertInstanceOf(DefcalTarget.Measure.class, d1.target());
        assertTrue(d1.returnType().isPresent());
        var d2 = assertInstanceOf(DefcalStatement.class, program.statements().get(9));
        assertInstanceOf(DefcalTarget.Reset.class, d2.target());
        var d3 = assertInstanceOf(DefcalStatement.class, program.statements().get(10));
        assertInstanceOf(DefcalTarget.Delay.class, d3.target());
        var d4 = assertInstanceOf(DefcalStatement.class, program.statements().get(11));
        assertInstanceOf(DefcalTarget.Gate.class, d4.target());
        assertInstanceOf(DefcalArgument.Param.class, d4.arguments().get(0));
        assertInstanceOf(DefcalArgument.Expr.class, d4.arguments().get(1));
    }

    @Test
    void parsesQuantumDirectivesControlFlowAssignmentsAndDisambiguations() {
        var source = """
                OPENQASM 3.0;
                qubit[3] q;
                bit[3] c;
                int[32] n = 0;
                inv @ pow(2) @ ctrl(2) @ negctrl @ x[50ns] q[0], q[1], $2;
                ctrl @ gphase(pi/2)[20ns] q[0];
                gphase(pi);
                reset q[0];
                barrier;
                barrier q[0], $1;
                delay[100ns];
                delay[100ns] q[0];
                nop;
                nop q[1];
                box[200ns] { x q[0]; }
                if (n == 0) x q[0]; else { z q[0]; }
                for int i in {0, 1, 2,} { h q[i]; }
                for int j in [0:2] x q[j];
                for uint k in [0:2:6] { y q[k]; }
                for int v in c { nop; }
                while (n < 1) { n += 1; }
                switch (n) {
                    case 0, 1 { break; }
                    default { continue; }
                }
                measure q[0];
                c = measure q;
                c[0] = h q[0];
                n = 1; n += 1; n -= 1; n *= 1; n /= 1; n %= 2;
                n &= 1; n |= 1; n ^= 1; n <<= 1; n >>= 1; n **= 2;
                float(n) + 1;
                fn(n)[0];
                a[0] q[0];
                fn(n)[10ns] q[0];
                end;
                return helper(q);
                return;
                """;

        var program = parseSource(source);
        assertEquals(43, program.statements().size());

        var modGate = assertInstanceOf(GateCall.class, program.statements().get(3));
        assertEquals(4, modGate.modifiers().size());
        assertTrue(modGate.duration().isPresent());
        assertEquals(3, modGate.operands().size());

        var gpWithOp = assertInstanceOf(GphaseCall.class, program.statements().get(4));
        assertEquals(1, gpWithOp.modifiers().size());
        assertTrue(gpWithOp.duration().isPresent());
        assertEquals(1, gpWithOp.operands().size());

        var gpBare = assertInstanceOf(GphaseCall.class, program.statements().get(5));
        assertTrue(gpBare.operands().isEmpty());

        assertInstanceOf(Barrier.class, program.statements().get(7));
        assertEquals(2, assertInstanceOf(Barrier.class, program.statements().get(8)).operands().size());
        assertTrue(assertInstanceOf(Delay.class, program.statements().get(9)).operands().isEmpty());
        assertEquals(1, assertInstanceOf(Nop.class, program.statements().get(12)).operands().size());
        assertTrue(assertInstanceOf(BoxStatement.class, program.statements().get(13)).duration().isPresent());

        var ifStmt = assertInstanceOf(IfStatement.class, program.statements().get(14));
        assertTrue(ifStmt.elseBranch().isPresent());

        assertInstanceOf(ForIterable.Set.class, assertInstanceOf(ForStatement.class, program.statements().get(15)).iterable());
        assertInstanceOf(ForIterable.Range.class, assertInstanceOf(ForStatement.class, program.statements().get(16)).iterable());
        var threePart = assertInstanceOf(ForIterable.Range.class, assertInstanceOf(ForStatement.class, program.statements().get(17)).iterable()).range();
        assertTrue(threePart.step().isPresent());
        assertInstanceOf(ForIterable.Expr.class, assertInstanceOf(ForStatement.class, program.statements().get(18)).iterable());

        var measureStmt = assertInstanceOf(ExpressionStatement.class, program.statements().get(21));
        assertInstanceOf(Expression.Measure.class, measureStmt.expression());

        var qCallAssign = assertInstanceOf(Assignment.class, program.statements().get(23));
        assertInstanceOf(Expression.QuantumCall.class, qCallAssign.value());

        assertEquals(AssignmentOperator.POW_ASSIGN, assertInstanceOf(Assignment.class, program.statements().get(35)).operator());

        var castStmt = assertInstanceOf(ExpressionStatement.class, program.statements().get(36));
        assertInstanceOf(Expression.Binary.class, castStmt.expression());

        var fnIdxStmt = assertInstanceOf(ExpressionStatement.class, program.statements().get(37));
        assertInstanceOf(Expression.Index.class, fnIdxStmt.expression());

        var callIndexed = assertInstanceOf(GateCall.class, program.statements().get(38));
        assertEquals("a", callIndexed.name());
        assertTrue(callIndexed.duration().isPresent());
    }

    @Test
    void parsesAllRemainingDisambiguationsAndReturns() {
        var program = parseSource("""
                fn(1)[10ns] q[0];
                end;
                return h q[0];
                return;
                """);
        var gateCall = assertInstanceOf(GateCall.class, program.statements().get(0));
        assertEquals("fn", gateCall.name());
        assertEquals(1, gateCall.arguments().size());
        assertTrue(gateCall.duration().isPresent());
        assertInstanceOf(EndStatement.class, program.statements().get(1));
        var retQCall = assertInstanceOf(ReturnStatement.class, program.statements().get(2));
        assertInstanceOf(Expression.QuantumCall.class, retQCall.value().orElseThrow());
        var retEmpty = assertInstanceOf(ReturnStatement.class, program.statements().get(3));
        assertTrue(retEmpty.value().isEmpty());
    }

    @Test
    void bundledStdgatesResourceParsesCleanly() throws IOException {
        try (var stream = QasmParser.class.getResourceAsStream("/stdlib/stdgates.inc")) {
            assertNotNull(stream);
            var stdgatesSource = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            var program = parseSource(stdgatesSource);

            assertEquals(Optional.empty(), program.version());
            assertFalse(program.statements().isEmpty());
            assertTrue(program.statements().stream().allMatch(s -> s instanceof GateDeclaration));

            var gateNames = program.statements().stream()
                    .map(s -> ((GateDeclaration) s).name())
                    .collect(Collectors.toSet());
            var expectedGates = Set.of(
                    "p", "x", "y", "z", "h", "s", "sdg", "t", "tdg", "sx",
                    "rx", "ry", "rz", "cx", "cy", "cz", "cp", "crx", "cry", "crz",
                    "ch", "swap", "ccx", "cswap", "cu", "CX", "phase", "cphase", "id",
                    "u1", "u2", "u3"
            );
            assertTrue(gateNames.containsAll(expectedGates));
        }
    }

    @Test
    void rejectsLegacyOpenQasm2AndInvalidSyntaxWithAccurateSpans() {
        for (var legacy : List.of(
                "OPENQASM 3.0;\nqreg q[1];",
                "OPENQASM 3.0;\ncreg c[1];",
                "OPENQASM 3.0;\nopaque g a;",
                "OPENQASM 3.0;\nmeasure q -> c;"
        )) {
            assertThrows(QasmParserException.class, () -> parseSource(legacy));
        }

        var malformedHeader = assertThrows(QasmParserException.class, () -> parseSource("OPENQASM;"));
        assertEquals(new SourceSpan(1, 9, 8, 1), malformedHeader.getSpan());

        var headerAfterStatement = assertThrows(QasmParserException.class, () -> parseSource("qubit q;\nOPENQASM 3.0;"));
        assertEquals(new SourceSpan(2, 1, 9, 8), headerAfterStatement.getSpan());

        var missingSemi = assertThrows(QasmParserException.class, () -> parseSource("OPENQASM 3.0;\nqubit q\nbit c;"));
        assertEquals(new SourceSpan(3, 1, 22, 3), missingSemi.getSpan());

        for (var unclosed : List.of(
                "gate g a { x a;",
                "def f() { return;",
                "box { x q;",
                "switch (1) { case 0 { x q; }",
                "if (true) { x q;"
        )) {
            assertThrows(QasmParserException.class, () -> parseSource(unclosed));
        }

        var nonFinite = assertThrows(QasmParserException.class, () -> parseSource("float f = 1e999;"));
        assertEquals(new SourceSpan(1, 11, 10, 5), nonFinite.getSpan());

        for (var badAnnotation : List.of("@tag }", "@tag pragma x", "@tag")) {
            assertThrows(QasmParserException.class, () -> parseSource(badAnnotation));
        }

        assertThrows(NullPointerException.class, () -> parser.parse((Stream<QasmToken>) null));
    }

    @Test
    void parsesFromBufferedReaderAndPreservesSourceNames() {
        var source = "OPENQASM 3.0;\nqubit[2] q;\nh q[0];";
        var fromString = parser.parse(lexer.tokenize(source, "bell.qasm"));
        var fromReader = parser.parse(lexer.tokenize(new StringReader(source), "bell.qasm"));

        assertEquals(fromString, fromReader);
        assertEquals("bell.qasm", fromString.span().source());

        var ex = assertThrows(
                QasmParserException.class,
                () -> parser.parse(lexer.tokenize("OPENQASM 3.0;\nqubit q", "bell.qasm"))
        );
        assertEquals("bell.qasm", ex.getSource());
        assertEquals(new SourceSpan("bell.qasm", 2, 8, 21, 0), ex.getSpan());
    }

    private Expression stripSpans(Expression expr) {
        return switch (expr) {
            case Expression.IntLiteral(var value, _) -> new Expression.IntLiteral(value, DUMMY_SPAN);
            case Expression.FloatLiteral(var value, _) -> new Expression.FloatLiteral(value, DUMMY_SPAN);
            case Expression.ImaginaryLiteral(var value, _) -> new Expression.ImaginaryLiteral(value, DUMMY_SPAN);
            case Expression.BooleanLiteral(var value, _) -> new Expression.BooleanLiteral(value, DUMMY_SPAN);
            case Expression.BitstringLiteral(var value, _) -> new Expression.BitstringLiteral(value, DUMMY_SPAN);
            case Expression.TimingLiteral(var value, var unit, _) -> new Expression.TimingLiteral(value, unit, DUMMY_SPAN);
            case Expression.HardwareQubit(var value, _) -> new Expression.HardwareQubit(value, DUMMY_SPAN);
            case Expression.Identifier(var name, _) -> new Expression.Identifier(name, DUMMY_SPAN);
            case Expression.Unary(var op, var operand, _) -> new Expression.Unary(op, stripSpans(operand), DUMMY_SPAN);
            case Expression.Binary(var op, var left, var right, _) ->
                    new Expression.Binary(op, stripSpans(left), stripSpans(right), DUMMY_SPAN);
            case Expression.Index(var target, var idx, _) ->
                    new Expression.Index(stripSpans(target), idx, DUMMY_SPAN);
            case Expression.FunctionCall(var name, var args, _) ->
                    new Expression.FunctionCall(name, args.stream().map(this::stripSpans).toList(), DUMMY_SPAN);
            case Expression.Cast(var type, var operand, _) ->
                    new Expression.Cast(type, stripSpans(operand), DUMMY_SPAN);
            case Expression.DurationOf(var body, _) -> new Expression.DurationOf(body, DUMMY_SPAN);
            case Expression.ArrayLiteral(var elements, _) ->
                    new Expression.ArrayLiteral(elements.stream().map(this::stripSpans).toList(), DUMMY_SPAN);
            case Expression.Measure(var operand, _) -> new Expression.Measure(operand, DUMMY_SPAN);
            case Expression.QuantumCall(var name, var args, var ops, _) ->
                    new Expression.QuantumCall(name, args.stream().map(this::stripSpans).toList(), ops, DUMMY_SPAN);
        };
    }
}
