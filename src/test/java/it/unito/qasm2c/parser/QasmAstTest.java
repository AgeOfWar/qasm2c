package it.unito.qasm2c.parser;

import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QasmAstTest {
    private static final SourceSpan SPAN = new SourceSpan(1, 1, 0, 1);

    private Program buildRepresentativeProgram() {
        var halfPi = new Expression.Binary(
                BinaryOperation.DIV,
                new Expression.Pi(SPAN),
                new Expression.IntLiteral(BigInteger.TWO, SPAN),
                SPAN
        );
        var angle = new Expression.Binary(
                BinaryOperation.ADD,
                new Expression.Unary(UnaryOperation.NEGATE, new Expression.Identifier("theta", SPAN), SPAN),
                new Expression.FunctionCall(MathFunction.SIN, new Expression.RealLiteral(0.5, SPAN), SPAN),
                SPAN
        );
        var q0 = new Argument.Indexed("q", 0, SPAN);
        var q1 = new Argument.Indexed("q", 1, SPAN);
        var qReg = new Argument.Register("q", SPAN);
        var cReg = new Argument.Register("c", SPAN);

        var uOp = new UOperation(
                halfPi,
                new Expression.IntLiteral(BigInteger.ZERO, SPAN),
                new Expression.Pi(SPAN),
                new Argument.Register("a", SPAN),
                SPAN
        );
        var cxOp = new CxOperation(new Argument.Register("a", SPAN), new Argument.Register("b", SPAN), SPAN);
        var barrierOp = new Barrier(List.of(qReg), SPAN);

        var statements = List.<Statement>of(
                new Include("qelib1.inc", SPAN),
                new QregDeclaration("q", 2, SPAN),
                new CregDeclaration("c", 2, SPAN),
                new OpaqueDeclaration("my_opaque", List.of("theta"), List.of("a"), SPAN),
                new GateDeclaration("bell", List.of("theta"), List.of("a", "b"), List.of(uOp, cxOp, barrierOp), SPAN),
                new GateCall("bell", List.of(angle), List.of(q0, q1), SPAN),
                new Measure(qReg, cReg, SPAN),
                new IfStatement("c", BigInteger.ONE, new Reset(q0, SPAN), SPAN),
                new Barrier(List.of(q0, q1), SPAN)
        );
        return new Program(Optional.of("2.0"), statements, SPAN);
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
        assertEquals(SPAN, program.span());

        var statementCount = 0;
        for (var statement : program.statements()) {
            assertEquals(SPAN, statement.span());
            var tag = switch (statement) {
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
                        assertFalse(gateOpTag.isEmpty());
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
            assertFalse(tag.isEmpty());
            statementCount++;
        }
        assertEquals(9, statementCount);

        var args = List.<Argument>of(
                new Argument.Register("q", SPAN),
                new Argument.Indexed("q", 0, SPAN)
        );
        for (var arg : args) {
            assertEquals(SPAN, arg.span());
            var rendered = switch (arg) {
                case Argument.Register r -> r.name();
                case Argument.Indexed i -> i.name() + "[" + i.index() + "]";
            };
            assertFalse(rendered.isEmpty());
        }

        var exprs = List.<Expression>of(
                new Expression.RealLiteral(1.5, SPAN),
                new Expression.IntLiteral(BigInteger.TEN, SPAN),
                new Expression.Pi(SPAN),
                new Expression.Identifier("x", SPAN),
                new Expression.Unary(UnaryOperation.NEGATE, new Expression.Pi(SPAN), SPAN),
                new Expression.Binary(BinaryOperation.POW, new Expression.IntLiteral(BigInteger.TWO, SPAN), new Expression.IntLiteral(BigInteger.TWO, SPAN), SPAN),
                new Expression.FunctionCall(MathFunction.SQRT, new Expression.RealLiteral(4.0, SPAN), SPAN)
        );
        for (var expr : exprs) {
            assertEquals(SPAN, expr.span());
            var kind = switch (expr) {
                case Expression.RealLiteral _ -> "real";
                case Expression.IntLiteral _ -> "int";
                case Expression.Pi _ -> "pi";
                case Expression.Identifier id -> id.name();
                case Expression.Unary u -> u.operator().name();
                case Expression.Binary b -> b.operator().name();
                case Expression.FunctionCall f -> f.function().qasmName();
            };
            assertFalse(kind.isEmpty());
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
