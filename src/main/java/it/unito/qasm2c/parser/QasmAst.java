package it.unito.qasm2c.parser;

import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

public interface QasmAst {
    record Program(Optional<String> version, List<Statement> statements, SourceSpan span) {
    }

    sealed interface Statement permits Include, QregDeclaration, CregDeclaration, GateDeclaration, OpaqueDeclaration, IfStatement, QuantumOperation, GateOperation {
        SourceSpan span();
    }

    record Include(String path, SourceSpan span) implements Statement {
    }

    record QregDeclaration(String name, int size, SourceSpan span) implements Statement {
    }

    record CregDeclaration(String name, int size, SourceSpan span) implements Statement {
    }

    record GateDeclaration(String name, List<String> params, List<String> qubits, List<GateOperation> body, SourceSpan span) implements Statement {
    }

    record OpaqueDeclaration(String name, List<String> params, List<String> qubits, SourceSpan span) implements Statement {
    }

    record IfStatement(String cregName, BigInteger value, QuantumOperation operation, SourceSpan span) implements Statement {
    }

    sealed interface QuantumOperation extends Statement permits Measure, Reset, UnitaryOperation {
    }

    record Measure(Argument source, Argument target, SourceSpan span) implements QuantumOperation {
    }

    record Reset(Argument target, SourceSpan span) implements QuantumOperation {
    }

    sealed interface GateOperation extends Statement permits Barrier, UnitaryOperation {
    }

    record Barrier(List<Argument> arguments, SourceSpan span) implements GateOperation {
    }

    sealed interface UnitaryOperation extends QuantumOperation, GateOperation permits UOperation, CxOperation, GateCall {
    }

    record UOperation(Expression theta, Expression phi, Expression lambda, Argument target, SourceSpan span) implements UnitaryOperation {
    }

    record CxOperation(Argument control, Argument target, SourceSpan span) implements UnitaryOperation {
    }

    record GateCall(String name, List<Expression> params, List<Argument> arguments, SourceSpan span) implements UnitaryOperation {
    }

    sealed interface Argument permits Argument.Register, Argument.Indexed {
        String name();

        SourceSpan span();

        record Register(String name, SourceSpan span) implements Argument {
        }

        record Indexed(String name, int index, SourceSpan span) implements Argument {
        }
    }

    sealed interface Expression
            permits Expression.RealLiteral, Expression.IntLiteral, Expression.Pi,
                    Expression.Identifier, Expression.Unary, Expression.Binary, Expression.FunctionCall {

        SourceSpan span();

        record RealLiteral(double value, SourceSpan span) implements Expression {
        }

        record IntLiteral(BigInteger value, SourceSpan span) implements Expression {
        }

        record Pi(SourceSpan span) implements Expression {
        }

        record Identifier(String name, SourceSpan span) implements Expression {
        }

        record Unary(UnaryOperation operator, Expression operand, SourceSpan span) implements Expression {
        }

        record Binary(BinaryOperation operator, Expression left, Expression right, SourceSpan span) implements Expression {
        }

        record FunctionCall(MathFunction function, Expression argument, SourceSpan span) implements Expression {
        }
    }

    enum UnaryOperation {
        NEGATE
    }

    enum BinaryOperation {
        ADD,
        SUB,
        MUL,
        DIV,
        POW
    }

    enum MathFunction {
        SIN("sin"),
        COS("cos"),
        TAN("tan"),
        EXP("exp"),
        LN("ln"),
        SQRT("sqrt");

        private final String qasmName;

        MathFunction(String qasmName) {
            this.qasmName = qasmName;
        }

        public String qasmName() {
            return qasmName;
        }

        public static Optional<MathFunction> fromName(String name) {
            if (name == null) {
                return Optional.empty();
            }
            for (var fn : values()) {
                if (fn.qasmName.equals(name)) {
                    return Optional.of(fn);
                }
            }
            return Optional.empty();
        }
    }
}
