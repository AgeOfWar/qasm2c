package it.unito.qasm2c.parser;

import it.unito.qasm2c.parser.QasmAst.Argument;
import it.unito.qasm2c.parser.QasmAst.Barrier;
import it.unito.qasm2c.parser.QasmAst.CregDeclaration;
import it.unito.qasm2c.parser.QasmAst.CxOperation;
import it.unito.qasm2c.parser.QasmAst.Expression;
import it.unito.qasm2c.parser.QasmAst.GateCall;
import it.unito.qasm2c.parser.QasmAst.GateDeclaration;
import it.unito.qasm2c.parser.QasmAst.IfStatement;
import it.unito.qasm2c.parser.QasmAst.Include;
import it.unito.qasm2c.parser.QasmAst.Measure;
import it.unito.qasm2c.parser.QasmAst.OpaqueDeclaration;
import it.unito.qasm2c.parser.QasmAst.Program;
import it.unito.qasm2c.parser.QasmAst.QregDeclaration;
import it.unito.qasm2c.parser.QasmAst.Reset;
import it.unito.qasm2c.parser.QasmAst.Statement;
import it.unito.qasm2c.parser.QasmAst.UOperation;

import java.util.Objects;

public interface QasmAstWalker {
    default void walk(Program program) {
        Objects.requireNonNull(program, "program must not be null");
        visit(program);
    }

    default void walk(Statement statement) {
        Objects.requireNonNull(statement, "statement must not be null");
        switch (statement) {
            case Include include -> visit(include);
            case QregDeclaration qreg -> visit(qreg);
            case CregDeclaration creg -> visit(creg);
            case GateDeclaration gate -> visit(gate);
            case OpaqueDeclaration opaque -> visit(opaque);
            case IfStatement ifStatement -> visit(ifStatement);
            case Measure measure -> visit(measure);
            case Reset reset -> visit(reset);
            case Barrier barrier -> visit(barrier);
            case UOperation uOperation -> visit(uOperation);
            case CxOperation cxOperation -> visit(cxOperation);
            case GateCall gateCall -> visit(gateCall);
        }
    }

    default void walk(Argument argument) {
        Objects.requireNonNull(argument, "argument must not be null");
        switch (argument) {
            case Argument.Register register -> visit(register);
            case Argument.Indexed indexed -> visit(indexed);
        }
    }

    default void walk(Expression expression) {
        Objects.requireNonNull(expression, "expression must not be null");
        switch (expression) {
            case Expression.RealLiteral realLiteral -> visit(realLiteral);
            case Expression.IntLiteral intLiteral -> visit(intLiteral);
            case Expression.Pi pi -> visit(pi);
            case Expression.Identifier identifier -> visit(identifier);
            case Expression.Unary unary -> visit(unary);
            case Expression.Binary binary -> visit(binary);
            case Expression.FunctionCall functionCall -> visit(functionCall);
        }
    }

    default void visit(Program program) {
        for (var statement : program.statements()) {
            walk(statement);
        }
    }

    default void visit(Include include) {
    }

    default void visit(QregDeclaration qreg) {
    }

    default void visit(CregDeclaration creg) {
    }

    default void visit(GateDeclaration gate) {
        for (var operation : gate.body()) {
            walk(operation);
        }
    }

    default void visit(OpaqueDeclaration opaque) {
    }

    default void visit(IfStatement ifStatement) {
        walk(ifStatement.operation());
    }

    default void visit(Measure measure) {
        walk(measure.source());
        walk(measure.target());
    }

    default void visit(Reset reset) {
        walk(reset.target());
    }

    default void visit(Barrier barrier) {
        for (var argument : barrier.arguments()) {
            walk(argument);
        }
    }

    default void visit(UOperation uOperation) {
        walk(uOperation.theta());
        walk(uOperation.phi());
        walk(uOperation.lambda());
        walk(uOperation.target());
    }

    default void visit(CxOperation cxOperation) {
        walk(cxOperation.control());
        walk(cxOperation.target());
    }

    default void visit(GateCall gateCall) {
        for (var param : gateCall.params()) {
            walk(param);
        }
        for (var argument : gateCall.arguments()) {
            walk(argument);
        }
    }

    default void visit(Argument.Register register) {
    }

    default void visit(Argument.Indexed indexed) {
    }

    default void visit(Expression.RealLiteral realLiteral) {
    }

    default void visit(Expression.IntLiteral intLiteral) {
    }

    default void visit(Expression.Pi pi) {
    }

    default void visit(Expression.Identifier identifier) {
    }

    default void visit(Expression.Unary unary) {
        walk(unary.operand());
    }

    default void visit(Expression.Binary binary) {
        walk(binary.left());
        walk(binary.right());
    }

    default void visit(Expression.FunctionCall functionCall) {
        walk(functionCall.argument());
    }
}
