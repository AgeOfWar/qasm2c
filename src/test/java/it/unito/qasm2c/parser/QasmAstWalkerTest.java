package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QasmAstWalkerTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();

    private Program parse(String source) {
        return parser.parse(lexer.tokenize(source));
    }

    @Test
    void walksRichOpenQasm3ProgramInSourceOrder() {
        var source = """
                OPENQASM 3.0;
                pragma target sim
                @qos.keep high
                qubit[2] q;
                bit[2] c = "00";
                const float[64] theta = pi / 2;
                let pair = q[0:1];
                gate mygate(a) x, y {
                    ctrl @ h x, y;
                }
                def helper(readonly array[int[32], #dim=1] arr) -> bool {
                    return arr[0] == 1;
                }
                if (true) {
                    mygate(theta) q[0], q[1];
                } else {
                    reset $0;
                }
                for int i in [0:1] {
                    delay[10ns] q[i];
                }
                while (false) {
                    break;
                }
                switch (1) {
                    case 0 { nop q[0]; }
                    default { continue; }
                }
                box { barrier q; }
                cal { play(d0, wf); }
                defcal x $0 { play(d0, p); }
                c = measure q;
                """;

        var visited = new ArrayList<String>();
        var walker = new QasmAstWalker() {
            @Override
            public void visit(Program program) {
                visited.add("program");
                QasmAstWalker.super.visit(program);
            }

            @Override
            public void visit(Pragma pragma) {
                visited.add("pragma:" + pragma.content());
            }

            @Override
            public void visit(AnnotatedStatement annotatedStatement) {
                visited.add("annotated");
                QasmAstWalker.super.visit(annotatedStatement);
            }

            @Override
            public void visit(Annotation annotation) {
                visited.add("annotation:" + annotation.keyword());
            }

            @Override
            public void visit(QuantumDeclaration quantumDeclaration) {
                visited.add("qubit:" + quantumDeclaration.name());
                QasmAstWalker.super.visit(quantumDeclaration);
            }

            @Override
            public void visit(ClassicalDeclaration classicalDeclaration) {
                visited.add("classical:" + classicalDeclaration.name());
                QasmAstWalker.super.visit(classicalDeclaration);
            }

            @Override
            public void visit(ConstDeclaration constDeclaration) {
                visited.add("const:" + constDeclaration.name());
                QasmAstWalker.super.visit(constDeclaration);
            }

            @Override
            public void visit(AliasDeclaration aliasDeclaration) {
                visited.add("let:" + aliasDeclaration.name());
                QasmAstWalker.super.visit(aliasDeclaration);
            }

            @Override
            public void visit(GateDeclaration gateDeclaration) {
                visited.add("gate:" + gateDeclaration.name());
                QasmAstWalker.super.visit(gateDeclaration);
            }

            @Override
            public void visit(DefDeclaration defDeclaration) {
                visited.add("def:" + defDeclaration.name());
                QasmAstWalker.super.visit(defDeclaration);
            }

            @Override
            public void visit(IfStatement ifStatement) {
                visited.add("if");
                QasmAstWalker.super.visit(ifStatement);
            }

            @Override
            public void visit(ForStatement forStatement) {
                visited.add("for:" + forStatement.variableName());
                QasmAstWalker.super.visit(forStatement);
            }

            @Override
            public void visit(WhileStatement whileStatement) {
                visited.add("while");
                QasmAstWalker.super.visit(whileStatement);
            }

            @Override
            public void visit(SwitchStatement switchStatement) {
                visited.add("switch");
                QasmAstWalker.super.visit(switchStatement);
            }

            @Override
            public void visit(BoxStatement boxStatement) {
                visited.add("box");
                QasmAstWalker.super.visit(boxStatement);
            }

            @Override
            public void visit(CalStatement calStatement) {
                visited.add("cal");
            }

            @Override
            public void visit(DefcalStatement defcalStatement) {
                visited.add("defcal");
                QasmAstWalker.super.visit(defcalStatement);
            }

            @Override
            public void visit(Assignment assignment) {
                visited.add("assign:" + assignment.target().name());
                QasmAstWalker.super.visit(assignment);
            }

            @Override
            public void visit(GateModifier.Ctrl ctrl) {
                visited.add("ctrl");
            }

            @Override
            public void visit(GateCall gateCall) {
                visited.add("call:" + gateCall.name());
                QasmAstWalker.super.visit(gateCall);
            }

            @Override
            public void visit(Expression.Measure measure) {
                visited.add("measure");
                QasmAstWalker.super.visit(measure);
            }

            @Override
            public void visit(Expression.Binary binary) {
                visited.add("bin:" + binary.operator());
                QasmAstWalker.super.visit(binary);
            }
        };

        walker.walk(parse(source));

        assertEquals(
                List.of(
                        "program",
                        "pragma:target sim",
                        "annotated",
                        "annotation:qos.keep",
                        "qubit:q",
                        "classical:c",
                        "const:theta",
                        "bin:DIV",
                        "let:pair",
                        "gate:mygate",
                        "call:h",
                        "ctrl",
                        "def:helper",
                        "bin:EQ",
                        "if",
                        "call:mygate",
                        "for:i",
                        "while",
                        "switch",
                        "box",
                        "cal",
                        "defcal",
                        "assign:c",
                        "measure"
                ),
                visited
        );
    }

    @Test
    void overridingVisitWithoutSuperSkipsChildSubtree() {
        var program = parse("""
                OPENQASM 3.0;
                gate skip_me a { h a; }
                qubit q;
                h q;
                """);

        var calls = new ArrayList<String>();
        var walker = new QasmAstWalker() {
            @Override
            public void visit(GateDeclaration gateDeclaration) {
            }

            @Override
            public void visit(GateCall gateCall) {
                calls.add(gateCall.name());
                QasmAstWalker.super.visit(gateCall);
            }
        };

        walker.walk(program);
        assertEquals(List.of("h"), calls);
        assertFalse(calls.isEmpty());
    }

    @Test
    void rejectsNullInputs() {
        var walker = new QasmAstWalker() {};
        assertThrows(NullPointerException.class, () -> walker.walk((Program) null));
        assertThrows(NullPointerException.class, () -> walker.walk((Statement) null));
        assertThrows(NullPointerException.class, () -> walker.walk((Expression) null));
        assertThrows(NullPointerException.class, () -> walker.walk((Type) null));
        assertThrows(NullPointerException.class, () -> walker.walk((GateModifier) null));
        assertThrows(NullPointerException.class, () -> walker.walk((GateOperand) null));
        assertTrue(walker.getClass().getInterfaces().length > 0);
    }
}
