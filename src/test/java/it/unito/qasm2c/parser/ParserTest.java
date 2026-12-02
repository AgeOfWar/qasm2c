package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.parser.QasmAst.Argument;
import it.unito.qasm2c.parser.QasmAst.Barrier;
import it.unito.qasm2c.parser.QasmAst.BinaryOperation;
import it.unito.qasm2c.parser.QasmAst.CregDeclaration;
import it.unito.qasm2c.parser.QasmAst.CxOperation;
import it.unito.qasm2c.parser.QasmAst.Expression;
import it.unito.qasm2c.parser.QasmAst.GateCall;
import it.unito.qasm2c.parser.QasmAst.GateDeclaration;
import it.unito.qasm2c.parser.QasmAst.GateOperation;
import it.unito.qasm2c.parser.QasmAst.IfStatement;
import it.unito.qasm2c.parser.QasmAst.Include;
import it.unito.qasm2c.parser.QasmAst.MathFunction;
import it.unito.qasm2c.parser.QasmAst.Measure;
import it.unito.qasm2c.parser.QasmAst.OpaqueDeclaration;
import it.unito.qasm2c.parser.QasmAst.Program;
import it.unito.qasm2c.parser.QasmAst.QregDeclaration;
import it.unito.qasm2c.parser.QasmAst.QuantumOperation;
import it.unito.qasm2c.parser.QasmAst.Reset;
import it.unito.qasm2c.parser.QasmAst.Statement;
import it.unito.qasm2c.parser.QasmAst.UOperation;
import it.unito.qasm2c.parser.QasmAst.UnaryOperation;
import it.unito.qasm2c.parser.QasmAst.UnitaryOperation;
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

    private Program parseSourceWithoutSpans(String source) {
        return stripSpans(parseSource(source));
    }

    private Expression parseSingleExprWithoutSpans(String exprSource) {
        var program = parseSourceWithoutSpans("OPENQASM 2.0;\nU(" + exprSource + ", 0, 0) q[0];");
        var u = (UOperation) program.statements().getFirst();
        return u.theta();
    }

    private static Program stripSpans(Program program) {
        return new Program(
                program.version(),
                program.statements().stream().map(ParserTest::stripSpans).toList(),
                DUMMY_SPAN
        );
    }

    private static Statement stripSpans(Statement statement) {
        return switch (statement) {
            case Include i -> new Include(i.path(), DUMMY_SPAN);
            case QregDeclaration q -> new QregDeclaration(q.name(), q.size(), DUMMY_SPAN);
            case CregDeclaration c -> new CregDeclaration(c.name(), c.size(), DUMMY_SPAN);
            case GateDeclaration g -> new GateDeclaration(
                    g.name(),
                    g.params(),
                    g.qubits(),
                    g.body().stream().map(ParserTest::stripSpans).toList(),
                    DUMMY_SPAN
            );
            case OpaqueDeclaration o -> new OpaqueDeclaration(o.name(), o.params(), o.qubits(), DUMMY_SPAN);
            case IfStatement ifs -> new IfStatement(ifs.cregName(), ifs.value(), stripSpans(ifs.operation()), DUMMY_SPAN);
            case GateOperation g -> stripSpans(g);
            case QuantumOperation q -> stripSpans(q);
        };
    }

    private static QuantumOperation stripSpans(QuantumOperation operation) {
        return switch (operation) {
            case Measure m -> new Measure(stripSpans(m.source()), stripSpans(m.target()), DUMMY_SPAN);
            case Reset r -> new Reset(stripSpans(r.target()), DUMMY_SPAN);
            case UnitaryOperation u -> stripSpans(u);
        };
    }

    private static GateOperation stripSpans(GateOperation operation) {
        return switch (operation) {
            case Barrier b -> new Barrier(b.arguments().stream().map(ParserTest::stripSpans).toList(), DUMMY_SPAN);
            case UnitaryOperation u -> stripSpans(u);
        };
    }

    private static UnitaryOperation stripSpans(UnitaryOperation operation) {
        return switch (operation) {
            case UOperation u -> new UOperation(
                    stripSpans(u.theta()),
                    stripSpans(u.phi()),
                    stripSpans(u.lambda()),
                    stripSpans(u.target()),
                    DUMMY_SPAN
            );
            case CxOperation cx -> new CxOperation(stripSpans(cx.control()), stripSpans(cx.target()), DUMMY_SPAN);
            case GateCall call -> new GateCall(
                    call.name(),
                    call.params().stream().map(ParserTest::stripSpans).toList(),
                    call.arguments().stream().map(ParserTest::stripSpans).toList(),
                    DUMMY_SPAN
            );
        };
    }

    private static Argument stripSpans(Argument argument) {
        return switch (argument) {
            case Argument.Register r -> new Argument.Register(r.name(), DUMMY_SPAN);
            case Argument.Indexed i -> new Argument.Indexed(i.name(), i.index(), DUMMY_SPAN);
        };
    }

    private static Expression stripSpans(Expression expression) {
        return switch (expression) {
            case Expression.RealLiteral r -> new Expression.RealLiteral(r.value(), DUMMY_SPAN);
            case Expression.IntLiteral i -> new Expression.IntLiteral(i.value(), DUMMY_SPAN);
            case Expression.Pi _ -> new Expression.Pi(DUMMY_SPAN);
            case Expression.Identifier id -> new Expression.Identifier(id.name(), DUMMY_SPAN);
            case Expression.Unary u -> new Expression.Unary(u.operator(), stripSpans(u.operand()), DUMMY_SPAN);
            case Expression.Binary b -> new Expression.Binary(
                    b.operator(),
                    stripSpans(b.left()),
                    stripSpans(b.right()),
                    DUMMY_SPAN
            );
            case Expression.FunctionCall f -> new Expression.FunctionCall(
                    f.function(),
                    stripSpans(f.argument()),
                    DUMMY_SPAN
            );
        };
    }

    private static void assertSpanText(String source, String expectedText, int expectedLine, int expectedColumn, SourceSpan span) {
        assertEquals(expectedLine, span.line());
        assertEquals(expectedColumn, span.column());
        assertEquals(expectedText.length(), span.length());
        assertEquals(expectedText, source.substring(span.offset(), span.endOffset()));
    }

    @Test
    void minimalHeaderOnlyProgram() {
        var program = parseSource("OPENQASM 2.0;");
        assertEquals(new Program(Optional.of("2.0"), List.of(), new SourceSpan(1, 1, 0, 13)), program);
    }

    @Test
    void headerlessAndEmptyProgramsParseWithoutVersion() {
        var empty = parseSource("");
        assertEquals(new Program(Optional.empty(), List.of(), new SourceSpan(1, 1, 0, 0)), empty);

        var headerless = parseSource("qreg q[1];");
        assertEquals(
                new Program(
                        Optional.empty(),
                        List.of(new QregDeclaration("q", 1, new SourceSpan(1, 1, 0, 10))),
                        new SourceSpan(1, 1, 0, 10)
                ),
                headerless
        );
    }

    @Test
    void declarationsAndStatements() {
        var source = """
                OPENQASM 2.0;
                include "qelib1.inc";
                qreg q[2];
                creg c[2];
                opaque o1 a, b;
                opaque o2() a;
                opaque o3(theta, phi) a, b;
                gate g1 a { }
                gate g2() a, b {
                    U(pi, 0, pi) a;
                    CX a, b;
                    g1 b;
                    barrier a, b;
                }
                gate g3(theta) a {
                    g1() a;
                }
                g2 q[0], q[1];
                g3(0.5) q[0];
                barrier q, q[1];
                measure q -> c;
                measure q[0] -> c[1];
                reset q[1];
                if (c == 18446744073709551615) x q[0];
                if (c == 0) measure q[0] -> c[0];
                if (c == 1) reset q;
                """;

        var program = parseSourceWithoutSpans(source);

        var expectedStatements = List.<Statement>of(
                new Include("qelib1.inc", DUMMY_SPAN),
                new QregDeclaration("q", 2, DUMMY_SPAN),
                new CregDeclaration("c", 2, DUMMY_SPAN),
                new OpaqueDeclaration("o1", List.of(), List.of("a", "b"), DUMMY_SPAN),
                new OpaqueDeclaration("o2", List.of(), List.of("a"), DUMMY_SPAN),
                new OpaqueDeclaration("o3", List.of("theta", "phi"), List.of("a", "b"), DUMMY_SPAN),
                new GateDeclaration("g1", List.of(), List.of("a"), List.of(), DUMMY_SPAN),
                new GateDeclaration(
                        "g2",
                        List.of(),
                        List.of("a", "b"),
                        List.of(
                                new UOperation(
                                        new Expression.Pi(DUMMY_SPAN),
                                        new Expression.IntLiteral(BigInteger.ZERO, DUMMY_SPAN),
                                        new Expression.Pi(DUMMY_SPAN),
                                        new Argument.Register("a", DUMMY_SPAN),
                                        DUMMY_SPAN
                                ),
                                new CxOperation(
                                        new Argument.Register("a", DUMMY_SPAN),
                                        new Argument.Register("b", DUMMY_SPAN),
                                        DUMMY_SPAN
                                ),
                                new GateCall("g1", List.of(), List.of(new Argument.Register("b", DUMMY_SPAN)), DUMMY_SPAN),
                                new Barrier(
                                        List.of(
                                                new Argument.Register("a", DUMMY_SPAN),
                                                new Argument.Register("b", DUMMY_SPAN)
                                        ),
                                        DUMMY_SPAN
                                )
                        ),
                        DUMMY_SPAN
                ),
                new GateDeclaration(
                        "g3",
                        List.of("theta"),
                        List.of("a"),
                        List.of(new GateCall("g1", List.of(), List.of(new Argument.Register("a", DUMMY_SPAN)), DUMMY_SPAN)),
                        DUMMY_SPAN
                ),
                new GateCall(
                        "g2",
                        List.of(),
                        List.of(new Argument.Indexed("q", 0, DUMMY_SPAN), new Argument.Indexed("q", 1, DUMMY_SPAN)),
                        DUMMY_SPAN
                ),
                new GateCall(
                        "g3",
                        List.of(new Expression.RealLiteral(0.5, DUMMY_SPAN)),
                        List.of(new Argument.Indexed("q", 0, DUMMY_SPAN)),
                        DUMMY_SPAN
                ),
                new Barrier(
                        List.of(new Argument.Register("q", DUMMY_SPAN), new Argument.Indexed("q", 1, DUMMY_SPAN)),
                        DUMMY_SPAN
                ),
                new Measure(new Argument.Register("q", DUMMY_SPAN), new Argument.Register("c", DUMMY_SPAN), DUMMY_SPAN),
                new Measure(new Argument.Indexed("q", 0, DUMMY_SPAN), new Argument.Indexed("c", 1, DUMMY_SPAN), DUMMY_SPAN),
                new Reset(new Argument.Indexed("q", 1, DUMMY_SPAN), DUMMY_SPAN),
                new IfStatement(
                        "c",
                        new BigInteger("18446744073709551615"),
                        new GateCall("x", List.of(), List.of(new Argument.Indexed("q", 0, DUMMY_SPAN)), DUMMY_SPAN),
                        DUMMY_SPAN
                ),
                new IfStatement(
                        "c",
                        BigInteger.ZERO,
                        new Measure(
                                new Argument.Indexed("q", 0, DUMMY_SPAN),
                                new Argument.Indexed("c", 0, DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                new IfStatement(
                        "c",
                        BigInteger.ONE,
                        new Reset(new Argument.Register("q", DUMMY_SPAN), DUMMY_SPAN),
                        DUMMY_SPAN
                )
        );

        assertEquals(new Program(Optional.of("2.0"), expectedStatements, DUMMY_SPAN), program);
    }

    @Test
    void expressionPrecedenceAssociativityAndBuiltins() {
        assertEquals(
                new Expression.Binary(
                        BinaryOperation.ADD,
                        new Expression.IntLiteral(BigInteger.ONE, DUMMY_SPAN),
                        new Expression.Binary(
                                BinaryOperation.MUL,
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("1 + 2 * 3")
        );

        assertEquals(
                new Expression.Binary(
                        BinaryOperation.SUB,
                        new Expression.Binary(
                                BinaryOperation.SUB,
                                new Expression.IntLiteral(BigInteger.TEN, DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("10 - 3 - 2")
        );

        assertEquals(
                new Expression.Binary(
                        BinaryOperation.DIV,
                        new Expression.Binary(
                                BinaryOperation.DIV,
                                new Expression.IntLiteral(BigInteger.valueOf(8), DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.valueOf(4), DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("8 / 4 / 2")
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
                parseSingleExprWithoutSpans("2 ^ 3 ^ 2")
        );

        assertEquals(
                new Expression.Unary(
                        UnaryOperation.NEGATE,
                        new Expression.Binary(
                                BinaryOperation.POW,
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("-2 ^ 2")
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
                parseSingleExprWithoutSpans("2 ^ -3")
        );

        assertEquals(
                new Expression.Unary(
                        UnaryOperation.NEGATE,
                        new Expression.Unary(UnaryOperation.NEGATE, new Expression.Identifier("theta", DUMMY_SPAN), DUMMY_SPAN),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("--theta")
        );

        assertEquals(
                new Expression.Binary(
                        BinaryOperation.MUL,
                        new Expression.Binary(
                                BinaryOperation.ADD,
                                new Expression.IntLiteral(BigInteger.ONE, DUMMY_SPAN),
                                new Expression.IntLiteral(BigInteger.TWO, DUMMY_SPAN),
                                DUMMY_SPAN
                        ),
                        new Expression.IntLiteral(BigInteger.valueOf(3), DUMMY_SPAN),
                        DUMMY_SPAN
                ),
                parseSingleExprWithoutSpans("(1 + 2) * 3")
        );

        assertEquals(
                new Expression.FunctionCall(
                        MathFunction.SIN,
                        new Expression.FunctionCall(
                                MathFunction.COS,
                                new Expression.FunctionCall(
                                        MathFunction.TAN,
                                        new Expression.FunctionCall(
                                                MathFunction.EXP,
                                                new Expression.FunctionCall(
                                                        MathFunction.LN,
                                                        new Expression.FunctionCall(
                                                                MathFunction.SQRT,
                                                                new Expression.Pi(DUMMY_SPAN),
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
                parseSingleExprWithoutSpans("sin(cos(tan(exp(ln(sqrt(pi))))))")
        );
    }

    @Test
    void astNodeSpansMatchSourceSubstrings() {
        var source = """
                OPENQASM 2.0;
                include "qelib1.inc";
                opaque op(theta) a;
                gate bell(phi) a, b {
                  U(pi/2, -phi, sin(0.5)) a;
                  CX a, b;
                  barrier a, b;
                }
                qreg q[2];
                creg c[2];
                bell(1) q[0], q[1];
                measure q[0] -> c[0];
                if (c == 1) reset q;
                barrier q;""";

        var program = parseSource(source);
        assertSpanText(source, source, 1, 1, program.span());

        var include = (Include) program.statements().get(0);
        assertSpanText(source, "include \"qelib1.inc\";", 2, 1, include.span());

        var opaque = (OpaqueDeclaration) program.statements().get(1);
        assertSpanText(source, "opaque op(theta) a;", 3, 1, opaque.span());

        var gate = (GateDeclaration) program.statements().get(2);
        assertSpanText(
                source,
                "gate bell(phi) a, b {\n  U(pi/2, -phi, sin(0.5)) a;\n  CX a, b;\n  barrier a, b;\n}",
                4,
                1,
                gate.span()
        );

        var uOp = (UOperation) gate.body().get(0);
        assertSpanText(source, "U(pi/2, -phi, sin(0.5)) a;", 5, 3, uOp.span());
        assertSpanText(source, "pi/2", 5, 5, uOp.theta().span());
        var divExpr = (Expression.Binary) uOp.theta();
        assertSpanText(source, "pi", 5, 5, divExpr.left().span());
        assertSpanText(source, "2", 5, 8, divExpr.right().span());
        assertSpanText(source, "-phi", 5, 11, uOp.phi().span());
        var negExpr = (Expression.Unary) uOp.phi();
        assertSpanText(source, "phi", 5, 12, negExpr.operand().span());
        assertSpanText(source, "sin(0.5)", 5, 17, uOp.lambda().span());
        var sinCall = (Expression.FunctionCall) uOp.lambda();
        assertSpanText(source, "0.5", 5, 21, sinCall.argument().span());
        assertSpanText(source, "a", 5, 27, uOp.target().span());

        var cxOp = (CxOperation) gate.body().get(1);
        assertSpanText(source, "CX a, b;", 6, 3, cxOp.span());

        var gateBarrier = (Barrier) gate.body().get(2);
        assertSpanText(source, "barrier a, b;", 7, 3, gateBarrier.span());

        var qreg = (QregDeclaration) program.statements().get(3);
        assertSpanText(source, "qreg q[2];", 9, 1, qreg.span());

        var creg = (CregDeclaration) program.statements().get(4);
        assertSpanText(source, "creg c[2];", 10, 1, creg.span());

        var call = (GateCall) program.statements().get(5);
        assertSpanText(source, "bell(1) q[0], q[1];", 11, 1, call.span());
        assertSpanText(source, "1", 11, 6, call.params().getFirst().span());
        assertSpanText(source, "q[0]", 11, 9, call.arguments().get(0).span());
        assertSpanText(source, "q[1]", 11, 15, call.arguments().get(1).span());

        var measure = (Measure) program.statements().get(6);
        assertSpanText(source, "measure q[0] -> c[0];", 12, 1, measure.span());

        var ifStmt = (IfStatement) program.statements().get(7);
        assertSpanText(source, "if (c == 1) reset q;", 13, 1, ifStmt.span());
        assertSpanText(source, "reset q;", 13, 13, ifStmt.operation().span());

        var barrier = (Barrier) program.statements().get(8);
        assertSpanText(source, "barrier q;", 14, 1, barrier.span());
    }

    @Test
    void streamingAndListTokenSourcesProduceIdenticalAst() {
        var circuit = """
                OPENQASM 2.0;
                include "qelib1.inc";
                qreg q[2];
                creg c[2];
                gate bell a, b {
                    U(pi/2, 0, pi) a;
                    CX a, b;
                }
                bell q[0], q[1];
                measure q -> c;
                """;

        var fromList = parser.parse(lexer.tokenize(circuit));
        var fromStream = parser.parse(lexer.tokenize(new StringReader(circuit)));
        assertEquals(fromList, fromStream);
    }

    @Test
    void syntaxErrorsReportAccurateSpan() {
        var malformedHeader = assertThrows(QasmParserException.class, () -> parseSource("OPENQASM;"));
        assertEquals(new SourceSpan(1, 9, 8, 1), malformedHeader.getSpan());

        var headerAfterStatement = assertThrows(
                QasmParserException.class,
                () -> parseSource("qreg q[1];\nOPENQASM 2.0;")
        );
        assertEquals(new SourceSpan(2, 1, 11, 8), headerAfterStatement.getSpan());

        var missingSemicolon = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nqreg q[1]\ncreg c[1];")
        );
        assertEquals(new SourceSpan(3, 1, 24, 4), missingSemicolon.getSpan());

        var barrierInIf = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nif (c == 1) barrier q;")
        );
        assertEquals(new SourceSpan(2, 13, 26, 7), barrierInIf.getSpan());

        var qregInIf = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nif (c == 1) qreg q[1];")
        );
        assertEquals(new SourceSpan(2, 13, 26, 4), qregInIf.getSpan());

        var measureInGate = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\ngate g a { measure a -> c; }")
        );
        assertEquals(new SourceSpan(2, 12, 25, 7), measureInGate.getSpan());

        var indexedInGate = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\ngate g a { CX a[0], a; }")
        );
        assertEquals(new SourceSpan(2, 16, 29, 1), indexedInGate.getSpan());

        var wrongUArity = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 7, 20, 1), wrongUArity.getSpan());

        var wrongCxArity = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nCX q[0];")
        );
        assertEquals(new SourceSpan(2, 8, 21, 1), wrongCxArity.getSpan());

        var unclosedGate = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\ngate g a { CX a, a;")
        );
        assertEquals(2, unclosedGate.getLine());
        assertEquals(20, unclosedGate.getColumn());

        var unclosedParen = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU((pi/2, 0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 8, 21, 1), unclosedParen.getSpan());

        var mathWithoutParen = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(sin + 1, 0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 7, 20, 1), mathWithoutParen.getSpan());

        var overflowInt = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nqreg q[99999999999999999999];")
        );
        assertEquals(new SourceSpan(2, 8, 21, 20), overflowInt.getSpan());

        var nonFiniteReal = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(1e999, 0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 3, 16, 5), nonFiniteReal.getSpan());
    }

    @Test
    void nullInputsThrowNullPointerException() {
        assertThrows(NullPointerException.class, () -> parser.parse((Stream<QasmToken>) null));
    }

    @Test
    void bundledQelib1ResourceParsesCleanly() throws IOException {
        try (var stream = QasmParser.class.getResourceAsStream("/stdlib/qelib1.inc")) {
            assertNotNull(stream);
            var qelibSource = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            var program = parseSource(qelibSource);

            assertEquals(Optional.empty(), program.version());
            assertFalse(program.statements().isEmpty());
            assertTrue(program.statements().stream().allMatch(s -> s instanceof GateDeclaration));

            var gateNames = program.statements().stream()
                    .map(s -> ((GateDeclaration) s).name())
                    .collect(Collectors.toSet());
            var expectedGates = Set.of("u3", "u2", "u1", "cx", "h", "x", "y", "z", "rx", "ry", "rz", "ccx");
            assertTrue(gateNames.containsAll(expectedGates));
        }
    }

    @Test
    void parserPreservesCustomSourceNameOnAstAndErrors() {
        var program = parser.parse(lexer.tokenize("OPENQASM 2.0;\nU(pi/2, 0, 0) q[0];", "bell.qasm"));
        assertEquals("bell.qasm", program.span().source());
        var uOp = (UOperation) program.statements().getFirst();
        assertEquals("bell.qasm", uOp.span().source());
        assertEquals("bell.qasm", uOp.theta().span().source());

        var ex = assertThrows(
                QasmParserException.class,
                () -> parser.parse(lexer.tokenize("qreg q[1]", "bell.qasm"))
        );
        assertEquals("bell.qasm", ex.getSource());
        assertEquals("bell.qasm", ex.getSpan().source());
    }
}
