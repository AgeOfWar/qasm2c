package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.parser.QasmAst.Barrier;
import it.unito.qasm2c.parser.QasmAst.BinaryOperation;
import it.unito.qasm2c.parser.QasmAst.CregDeclaration;
import it.unito.qasm2c.parser.QasmAst.CxOperation;
import it.unito.qasm2c.parser.QasmAst.GateCall;
import it.unito.qasm2c.parser.QasmAst.GateDeclaration;
import it.unito.qasm2c.parser.QasmAst.IfStatement;
import it.unito.qasm2c.parser.QasmAst.Include;
import it.unito.qasm2c.parser.QasmAst.MathFunction;
import it.unito.qasm2c.parser.QasmAst.Measure;
import it.unito.qasm2c.parser.QasmAst.OpaqueDeclaration;
import it.unito.qasm2c.parser.QasmAst.QasmArgument;
import it.unito.qasm2c.parser.QasmAst.QasmExpression;
import it.unito.qasm2c.parser.QasmAst.QasmProgram;
import it.unito.qasm2c.parser.QasmAst.QasmStatement;
import it.unito.qasm2c.parser.QasmAst.QregDeclaration;
import it.unito.qasm2c.parser.QasmAst.Reset;
import it.unito.qasm2c.parser.QasmAst.UOperation;
import it.unito.qasm2c.parser.QasmAst.UnaryOperation;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.math.BigInteger;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParserTest {
    private final QasmLexer lexer = new QasmLexer();
    private final Parser parser = new Parser();

    private QasmProgram parseSource(String source) {
        return parser.parse(lexer.tokenize(source));
    }

    private QasmExpression parseSingleExpr(String exprSource) {
        var program = parseSource("OPENQASM 2.0;\nU(" + exprSource + ", 0, 0) q[0];");
        var u = (UOperation) program.statements().getFirst();
        return u.theta();
    }

    @Test
    void minimalHeaderOnlyProgram() {
        var program = parseSource("OPENQASM 2.0;");
        assertEquals(new QasmProgram("2.0", List.of()), program);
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

        var program = parseSource(source);

        var expectedStatements = List.<QasmStatement>of(
                new Include("qelib1.inc"),
                new QregDeclaration("q", 2),
                new CregDeclaration("c", 2),
                new OpaqueDeclaration("o1", List.of(), List.of("a", "b")),
                new OpaqueDeclaration("o2", List.of(), List.of("a")),
                new OpaqueDeclaration("o3", List.of("theta", "phi"), List.of("a", "b")),
                new GateDeclaration("g1", List.of(), List.of("a"), List.of()),
                new GateDeclaration(
                        "g2",
                        List.of(),
                        List.of("a", "b"),
                        List.of(
                                new UOperation(
                                        new QasmExpression.Pi(),
                                        new QasmExpression.IntLiteral(BigInteger.ZERO),
                                        new QasmExpression.Pi(),
                                        new QasmArgument.Register("a")
                                ),
                                new CxOperation(new QasmArgument.Register("a"), new QasmArgument.Register("b")),
                                new GateCall("g1", List.of(), List.of(new QasmArgument.Register("b"))),
                                new Barrier(List.of(new QasmArgument.Register("a"), new QasmArgument.Register("b")))
                        )
                ),
                new GateDeclaration(
                        "g3",
                        List.of("theta"),
                        List.of("a"),
                        List.of(new GateCall("g1", List.of(), List.of(new QasmArgument.Register("a"))))
                ),
                new GateCall("g2", List.of(), List.of(new QasmArgument.Indexed("q", 0), new QasmArgument.Indexed("q", 1))),
                new GateCall("g3", List.of(new QasmExpression.RealLiteral(0.5)), List.of(new QasmArgument.Indexed("q", 0))),
                new Barrier(List.of(new QasmArgument.Register("q"), new QasmArgument.Indexed("q", 1))),
                new Measure(new QasmArgument.Register("q"), new QasmArgument.Register("c")),
                new Measure(new QasmArgument.Indexed("q", 0), new QasmArgument.Indexed("c", 1)),
                new Reset(new QasmArgument.Indexed("q", 1)),
                new IfStatement(
                        "c",
                        new BigInteger("18446744073709551615"),
                        new GateCall("x", List.of(), List.of(new QasmArgument.Indexed("q", 0)))
                ),
                new IfStatement(
                        "c",
                        BigInteger.ZERO,
                        new Measure(new QasmArgument.Indexed("q", 0), new QasmArgument.Indexed("c", 0))
                ),
                new IfStatement(
                        "c",
                        BigInteger.ONE,
                        new Reset(new QasmArgument.Register("q"))
                )
        );

        assertEquals(new QasmProgram("2.0", expectedStatements), program);
    }

    @Test
    void expressionPrecedenceAssociativityAndBuiltins() {
        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.ADD,
                        new QasmExpression.IntLiteral(BigInteger.ONE),
                        new QasmExpression.Binary(
                                BinaryOperation.MUL,
                                new QasmExpression.IntLiteral(BigInteger.TWO),
                                new QasmExpression.IntLiteral(BigInteger.valueOf(3))
                        )
                ),
                parseSingleExpr("1 + 2 * 3")
        );

        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.SUB,
                        new QasmExpression.Binary(
                                BinaryOperation.SUB,
                                new QasmExpression.IntLiteral(BigInteger.TEN),
                                new QasmExpression.IntLiteral(BigInteger.valueOf(3))
                        ),
                        new QasmExpression.IntLiteral(BigInteger.TWO)
                ),
                parseSingleExpr("10 - 3 - 2")
        );

        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.DIV,
                        new QasmExpression.Binary(
                                BinaryOperation.DIV,
                                new QasmExpression.IntLiteral(BigInteger.valueOf(8)),
                                new QasmExpression.IntLiteral(BigInteger.valueOf(4))
                        ),
                        new QasmExpression.IntLiteral(BigInteger.TWO)
                ),
                parseSingleExpr("8 / 4 / 2")
        );

        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.POW,
                        new QasmExpression.IntLiteral(BigInteger.TWO),
                        new QasmExpression.Binary(
                                BinaryOperation.POW,
                                new QasmExpression.IntLiteral(BigInteger.valueOf(3)),
                                new QasmExpression.IntLiteral(BigInteger.TWO)
                        )
                ),
                parseSingleExpr("2 ^ 3 ^ 2")
        );

        assertEquals(
                new QasmExpression.Unary(
                        UnaryOperation.NEGATE,
                        new QasmExpression.Binary(
                                BinaryOperation.POW,
                                new QasmExpression.IntLiteral(BigInteger.TWO),
                                new QasmExpression.IntLiteral(BigInteger.TWO)
                        )
                ),
                parseSingleExpr("-2 ^ 2")
        );

        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.POW,
                        new QasmExpression.IntLiteral(BigInteger.TWO),
                        new QasmExpression.Unary(
                                UnaryOperation.NEGATE,
                                new QasmExpression.IntLiteral(BigInteger.valueOf(3))
                        )
                ),
                parseSingleExpr("2 ^ -3")
        );

        assertEquals(
                new QasmExpression.Unary(
                        UnaryOperation.NEGATE,
                        new QasmExpression.Unary(UnaryOperation.NEGATE, new QasmExpression.Identifier("theta"))
                ),
                parseSingleExpr("--theta")
        );

        assertEquals(
                new QasmExpression.Binary(
                        BinaryOperation.MUL,
                        new QasmExpression.Binary(
                                BinaryOperation.ADD,
                                new QasmExpression.IntLiteral(BigInteger.ONE),
                                new QasmExpression.IntLiteral(BigInteger.TWO)
                        ),
                        new QasmExpression.IntLiteral(BigInteger.valueOf(3))
                ),
                parseSingleExpr("(1 + 2) * 3")
        );

        assertEquals(
                new QasmExpression.FunctionCall(
                        MathFunction.SIN,
                        new QasmExpression.FunctionCall(
                                MathFunction.COS,
                                new QasmExpression.FunctionCall(
                                        MathFunction.TAN,
                                        new QasmExpression.FunctionCall(
                                                MathFunction.EXP,
                                                new QasmExpression.FunctionCall(
                                                        MathFunction.LN,
                                                        new QasmExpression.FunctionCall(
                                                                MathFunction.SQRT,
                                                                new QasmExpression.Pi()
                                                        )
                                                )
                                        )
                                )
                        )
                ),
                parseSingleExpr("sin(cos(tan(exp(ln(sqrt(pi))))))")
        );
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
        var emptyError = assertThrows(QasmParserException.class, () -> parseSource(""));
        assertEquals(new SourceSpan(1, 1, 0), emptyError.getSpan());

        var missingHeader = assertThrows(QasmParserException.class, () -> parseSource("qreg q[1];"));
        assertEquals(new SourceSpan(1, 1, 4), missingHeader.getSpan());

        var missingSemicolon = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nqreg q[1]\ncreg c[1];")
        );
        assertEquals(new SourceSpan(3, 1, 4), missingSemicolon.getSpan());

        var barrierInIf = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nif (c == 1) barrier q;")
        );
        assertEquals(new SourceSpan(2, 13, 7), barrierInIf.getSpan());

        var qregInIf = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nif (c == 1) qreg q[1];")
        );
        assertEquals(new SourceSpan(2, 13, 4), qregInIf.getSpan());

        var measureInGate = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\ngate g a { measure a -> c; }")
        );
        assertEquals(new SourceSpan(2, 12, 7), measureInGate.getSpan());

        var indexedInGate = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\ngate g a { CX a[0], a; }")
        );
        assertEquals(new SourceSpan(2, 16, 1), indexedInGate.getSpan());

        var wrongUArity = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 7, 1), wrongUArity.getSpan());

        var wrongCxArity = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nCX q[0];")
        );
        assertEquals(new SourceSpan(2, 8, 1), wrongCxArity.getSpan());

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
        assertEquals(new SourceSpan(2, 8, 1), unclosedParen.getSpan());

        var mathWithoutParen = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(sin + 1, 0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 7, 1), mathWithoutParen.getSpan());

        var overflowInt = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nqreg q[99999999999999999999];")
        );
        assertEquals(new SourceSpan(2, 8, 20), overflowInt.getSpan());

        var nonFiniteReal = assertThrows(
                QasmParserException.class,
                () -> parseSource("OPENQASM 2.0;\nU(1e999, 0, 0) q[0];")
        );
        assertEquals(new SourceSpan(2, 3, 5), nonFiniteReal.getSpan());
    }

    @Test
    void nullInputsThrowNullPointerException() {
        assertThrows(NullPointerException.class, () -> parser.parse((Stream<QasmToken>) null));
    }
}
