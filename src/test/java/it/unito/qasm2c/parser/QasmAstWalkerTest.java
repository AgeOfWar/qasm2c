package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmLexer;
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
import it.unito.qasm2c.parser.QasmAst.UOperation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QasmAstWalkerTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();

    private Program parse(String source) {
        return parser.parse(lexer.tokenize(source));
    }

    @Test
    void walksAllNodeTypesInOrder() {
        var program = parse("""
                OPENQASM 2.0;
                include "qelib1.inc";
                opaque op(theta) a;
                gate g(phi) a, b {
                    U(-phi, pi, sin(0.5)) a;
                    CX a, b;
                    barrier a, b;
                }
                qreg q[2];
                creg c[2];
                g(1 + 2) q[0], q[1];
                measure q[0] -> c[0];
                if (c == 1) reset q;
                """);

        var visited = new ArrayList<String>();
        var walker = new QasmAstWalker() {
            @Override
            public void visit(Program p) {
                visited.add("program");
                QasmAstWalker.super.visit(p);
            }

            @Override
            public void visit(Include include) {
                visited.add("include:" + include.path());
            }

            @Override
            public void visit(OpaqueDeclaration opaque) {
                visited.add("opaque:" + opaque.name());
            }

            @Override
            public void visit(GateDeclaration gate) {
                visited.add("gate:" + gate.name());
                QasmAstWalker.super.visit(gate);
            }

            @Override
            public void visit(QregDeclaration qreg) {
                visited.add("qreg:" + qreg.name());
            }

            @Override
            public void visit(CregDeclaration creg) {
                visited.add("creg:" + creg.name());
            }

            @Override
            public void visit(IfStatement ifStatement) {
                visited.add("if:" + ifStatement.cregName());
                QasmAstWalker.super.visit(ifStatement);
            }

            @Override
            public void visit(Measure measure) {
                visited.add("measure");
                QasmAstWalker.super.visit(measure);
            }

            @Override
            public void visit(Reset reset) {
                visited.add("reset");
                QasmAstWalker.super.visit(reset);
            }

            @Override
            public void visit(Barrier barrier) {
                visited.add("barrier");
                QasmAstWalker.super.visit(barrier);
            }

            @Override
            public void visit(UOperation uOperation) {
                visited.add("U");
                QasmAstWalker.super.visit(uOperation);
            }

            @Override
            public void visit(CxOperation cxOperation) {
                visited.add("CX");
                QasmAstWalker.super.visit(cxOperation);
            }

            @Override
            public void visit(GateCall gateCall) {
                visited.add("call:" + gateCall.name());
                QasmAstWalker.super.visit(gateCall);
            }

            @Override
            public void visit(Argument.Register register) {
                visited.add("reg:" + register.name());
            }

            @Override
            public void visit(Argument.Indexed indexed) {
                visited.add("idx:" + indexed.name() + "[" + indexed.index() + "]");
            }

            @Override
            public void visit(Expression.RealLiteral realLiteral) {
                visited.add("real:" + realLiteral.value());
            }

            @Override
            public void visit(Expression.IntLiteral intLiteral) {
                visited.add("int:" + intLiteral.value());
            }

            @Override
            public void visit(Expression.Pi pi) {
                visited.add("pi");
            }

            @Override
            public void visit(Expression.Identifier identifier) {
                visited.add("id:" + identifier.name());
            }

            @Override
            public void visit(Expression.Unary unary) {
                visited.add("unary");
                QasmAstWalker.super.visit(unary);
            }

            @Override
            public void visit(Expression.Binary binary) {
                visited.add("binary:" + binary.operator());
                QasmAstWalker.super.visit(binary);
            }

            @Override
            public void visit(Expression.FunctionCall functionCall) {
                visited.add("fn:" + functionCall.function().qasmName());
                QasmAstWalker.super.visit(functionCall);
            }
        };

        walker.walk(program);

        assertEquals(
                List.of(
                        "program",
                        "include:qelib1.inc",
                        "opaque:op",
                        "gate:g",
                        "U",
                        "unary",
                        "id:phi",
                        "pi",
                        "fn:sin",
                        "real:0.5",
                        "reg:a",
                        "CX",
                        "reg:a",
                        "reg:b",
                        "barrier",
                        "reg:a",
                        "reg:b",
                        "qreg:q",
                        "creg:c",
                        "call:g",
                        "binary:ADD",
                        "int:1",
                        "int:2",
                        "idx:q[0]",
                        "idx:q[1]",
                        "measure",
                        "idx:q[0]",
                        "idx:c[0]",
                        "if:c",
                        "reset",
                        "reg:q"
                ),
                visited
        );
    }

    @Test
    void targetedOverrideCollectsOnlyIdentifiers() {
        var program = parse("""
                OPENQASM 2.0;
                gate g(a, b) q0 {
                    U(a + sin(b), -a, 0) q0;
                }
                qreg q[1];
                g(x, y * 2) q[0];
                """);

        var identifiers = new ArrayList<String>();
        var walker = new QasmAstWalker() {
            @Override
            public void visit(Expression.Identifier identifier) {
                identifiers.add(identifier.name());
            }
        };

        walker.walk(program);
        assertEquals(List.of("a", "b", "a", "x", "y"), identifiers);
    }

    @Test
    void overrideControlsGateBodyDescent() {
        var program = parse("""
                OPENQASM 2.0;
                gate g(a) q0 {
                    U(a, 0, 0) q0;
                }
                qreg q[1];
                g(b) q[0];
                """);

        var skippedBodyIdentifiers = new ArrayList<String>();
        var skippingWalker = new QasmAstWalker() {
            @Override
            public void visit(GateDeclaration gate) {
            }

            @Override
            public void visit(Expression.Identifier identifier) {
                skippedBodyIdentifiers.add(identifier.name());
            }
        };
        skippingWalker.walk(program);
        assertEquals(List.of("b"), skippedBodyIdentifiers);

        var trace = new ArrayList<String>();
        var wrappedWalker = new QasmAstWalker() {
            @Override
            public void visit(GateDeclaration gate) {
                trace.add("enter:" + gate.name());
                QasmAstWalker.super.visit(gate);
                trace.add("exit:" + gate.name());
            }

            @Override
            public void visit(Expression.Identifier identifier) {
                trace.add("id:" + identifier.name());
            }
        };
        wrappedWalker.walk(program);
        assertEquals(List.of("enter:g", "id:a", "exit:g", "id:b"), trace);
    }
}
