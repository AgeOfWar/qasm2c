package it.unito.qasm2c.parser;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

public interface QasmAst {
    record QasmProgram(String version, List<QasmStatement> statements) {
    }

    sealed interface QasmStatement permits Include, QregDeclaration, CregDeclaration, GateDeclaration, OpaqueDeclaration, IfStatement, QasmQuantumOperation, QasmGateOperation {
    }

    record Include(String path) implements QasmStatement {
    }

    record QregDeclaration(String name, int size) implements QasmStatement {
    }

    record CregDeclaration(String name, int size) implements QasmStatement {
    }

    record GateDeclaration(String name, List<String> params, List<String> qubits, List<QasmGateOperation> body) implements QasmStatement {
    }

    record OpaqueDeclaration(String name, List<String> params, List<String> qubits) implements QasmStatement {
    }

    record IfStatement(String cregName, BigInteger value, QasmQuantumOperation operation) implements QasmStatement {
    }

    sealed interface QasmQuantumOperation extends QasmStatement permits Measure, Reset, QasmUnitaryOperation {
    }

    record Measure(QasmArgument source, QasmArgument target) implements QasmQuantumOperation {
    }

    record Reset(QasmArgument target) implements QasmQuantumOperation {
    }

    sealed interface QasmGateOperation extends QasmStatement permits Barrier, QasmUnitaryOperation {
    }

    record Barrier(List<QasmArgument> arguments) implements QasmGateOperation {
    }

    sealed interface QasmUnitaryOperation extends QasmQuantumOperation, QasmGateOperation permits UOperation, CxOperation, GateCall {
    }

    record UOperation(QasmExpression theta, QasmExpression phi, QasmExpression lambda, QasmArgument target) implements QasmUnitaryOperation {
    }

    record CxOperation(QasmArgument control, QasmArgument target) implements QasmUnitaryOperation {
    }

    record GateCall(String name, List<QasmExpression> params, List<QasmArgument> arguments) implements QasmUnitaryOperation {
    }

    sealed interface QasmArgument permits QasmArgument.Register, QasmArgument.Indexed {
        String name();

        record Register(String name) implements QasmArgument {
        }

        record Indexed(String name, int index) implements QasmArgument {
        }
    }

    sealed interface QasmExpression
            permits QasmExpression.RealLiteral, QasmExpression.IntLiteral, QasmExpression.Pi,
                    QasmExpression.Identifier, QasmExpression.Unary, QasmExpression.Binary, QasmExpression.FunctionCall {

        record RealLiteral(double value) implements QasmExpression {
        }

        record IntLiteral(BigInteger value) implements QasmExpression {
        }

        record Pi() implements QasmExpression {
        }

        record Identifier(String name) implements QasmExpression {
        }

        record Unary(UnaryOperation operator, QasmExpression operand) implements QasmExpression {
        }

        record Binary(BinaryOperation operator, QasmExpression left, QasmExpression right) implements QasmExpression {
        }

        record FunctionCall(MathFunction function, QasmExpression argument) implements QasmExpression {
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
