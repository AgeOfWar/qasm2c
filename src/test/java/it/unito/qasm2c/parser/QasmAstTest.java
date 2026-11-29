package it.unito.qasm2c.parser;

import it.unito.qasm2c.parser.QasmAst.*;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QasmAstTest {
    private QasmProgram buildRepresentativeProgram() {
        var halfPi = new QasmExpression.Binary(
                BinaryOperation.DIV,
                new QasmExpression.Pi(),
                new QasmExpression.IntLiteral(BigInteger.TWO)
        );
        var angle = new QasmExpression.Binary(
                BinaryOperation.ADD,
                new QasmExpression.Unary(UnaryOperation.NEGATE, new QasmExpression.Identifier("theta")),
                new QasmExpression.FunctionCall(MathFunction.SIN, new QasmExpression.RealLiteral(0.5))
        );
        var q0 = new QasmArgument.Indexed("q", 0);
        var q1 = new QasmArgument.Indexed("q", 1);
        var qReg = new QasmArgument.Register("q");
        var cReg = new QasmArgument.Register("c");

        var uOp = new UOperation(halfPi, new QasmExpression.IntLiteral(BigInteger.ZERO), new QasmExpression.Pi(), new QasmArgument.Register("a"));
        var cxOp = new CxOperation(new QasmArgument.Register("a"), new QasmArgument.Register("b"));
        var barrierOp = new Barrier(List.of(qReg));

        var statements = List.<QasmStatement>of(
                new Include("qelib1.inc"),
                new QregDeclaration("q", 2),
                new CregDeclaration("c", 2),
                new OpaqueDeclaration("my_opaque", List.of("theta"), List.of("a")),
                new GateDeclaration("bell", List.of("theta"), List.of("a", "b"), List.of(uOp, cxOp, barrierOp)),
                new GateCall("bell", List.of(angle), List.of(q0, q1)),
                new Measure(qReg, cReg),
                new IfStatement("c", BigInteger.ONE, new Reset(q0)),
                new Barrier(List.of(q0, q1))
        );
        return new QasmProgram("2.0", statements);
    }

    @Test
    void structuralEquality() {
        var first = buildRepresentativeProgram();
        var second = buildRepresentativeProgram();
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    void exhaustiveSwitchesCoverAllSealedHierarchies() {
        var program = buildRepresentativeProgram();

        var StatementCount = 0;
        for (var Statement : program.statements()) {
            var tag = switch (Statement) {
                case Include i -> i.path();
                case QregDeclaration q -> q.name();
                case CregDeclaration c -> c.name();
                case GateDeclaration g -> {
                    for (var op : g.body()) {
                        var gateOpTag = switch (op) {
                            case Barrier b -> "barrier:" + b.arguments().size();
                            case UOperation _ -> "U";
                            case CxOperation _ -> "CX";
                            case GateCall call -> call.name();
                        };
                        assertEquals(false, gateOpTag.isEmpty());
                    }
                    yield g.name();
                }
                case OpaqueDeclaration o -> o.name();
                case IfStatement ifs -> {
                    var qOpTag = switch (ifs.operation()) {
                        case Measure _ -> "measure";
                        case Reset _ -> "reset";
                        case UOperation _ -> "U";
                        case CxOperation _ -> "CX";
                        case GateCall call -> call.name();
                    };
                    yield ifs.cregName() + ":" + qOpTag;
                }
                case Measure _ -> "measure";
                case Reset _ -> "reset";
                case Barrier _ -> "barrier";
                case UOperation _ -> "U";
                case CxOperation _ -> "CX";
                case GateCall call -> call.name();
            };
            assertEquals(false, tag.isEmpty());
            StatementCount++;
        }
        assertEquals(9, StatementCount);

        var args = List.<QasmArgument>of(
                new QasmArgument.Register("q"),
                new QasmArgument.Indexed("q", 0)
        );
        for (var arg : args) {
            var rendered = switch (arg) {
                case QasmArgument.Register r -> r.name();
                case QasmArgument.Indexed i -> i.name() + "[" + i.index() + "]";
            };
            assertEquals(false, rendered.isEmpty());
        }

        var exprs = List.<QasmExpression>of(
                new QasmExpression.RealLiteral(1.5),
                new QasmExpression.IntLiteral(BigInteger.TEN),
                new QasmExpression.Pi(),
                new QasmExpression.Identifier("x"),
                new QasmExpression.Unary(UnaryOperation.NEGATE, new QasmExpression.Pi()),
                new QasmExpression.Binary(BinaryOperation.POW, new QasmExpression.IntLiteral(BigInteger.TWO), new QasmExpression.IntLiteral(BigInteger.TWO)),
                new QasmExpression.FunctionCall(MathFunction.SQRT, new QasmExpression.RealLiteral(4.0))
        );
        for (var expr : exprs) {
            var kind = switch (expr) {
                case QasmExpression.RealLiteral _ -> "real";
                case QasmExpression.IntLiteral _ -> "int";
                case QasmExpression.Pi _ -> "pi";
                case QasmExpression.Identifier id -> id.name();
                case QasmExpression.Unary u -> u.operator().name();
                case QasmExpression.Binary b -> b.operator().name();
                case QasmExpression.FunctionCall f -> f.function().qasmName();
            };
            assertEquals(false, kind.isEmpty());
        }
    }

    @Test
    void mathFunctionLookupCoversAllBuiltins() {
        assertEquals(Optional.of(MathFunction.SIN), MathFunction.fromName("sin"));
        assertEquals(Optional.of(MathFunction.COS), MathFunction.fromName("cos"));
        assertEquals(Optional.of(MathFunction.TAN), MathFunction.fromName("tan"));
        assertEquals(Optional.of(MathFunction.EXP), MathFunction.fromName("exp"));
        assertEquals(Optional.of(MathFunction.LN), MathFunction.fromName("ln"));
        assertEquals(Optional.of(MathFunction.SQRT), MathFunction.fromName("sqrt"));

        assertEquals(Optional.empty(), MathFunction.fromName("SIN"));
        assertEquals(Optional.empty(), MathFunction.fromName("log"));
        assertEquals(Optional.empty(), MathFunction.fromName(null));
    }
}
