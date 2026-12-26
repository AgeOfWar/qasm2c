package it.unito.qasm2c.ir;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmParser;
import it.unito.qasm2c.semantic.IncludeMerger;
import it.unito.qasm2c.semantic.IncludeResolver;
import it.unito.qasm2c.semantic.QasmSemanticAnalyzer;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeadCodeEliminatorTest {
    private QasmIr.Program convert(String source) {
        var lexer = new QasmLexer();
        var parser = new QasmParser();
        var parsed = parser.parse(lexer.tokenize(source, SourceSpan.DEFAULT_SOURCE));
        var includes = new IncludeResolver(lexer, parser).resolve(parsed, SourceSpan.DEFAULT_SOURCE);
        var merged = new IncludeMerger().merge(parsed, includes);
        var analyzed = new QasmSemanticAnalyzer().analyze(merged);
        return new QasmIrConverter().convert(analyzed);
    }

    @Test
    void removesUnusedGatesAndFunctionsIncludingTransitiveDeadOnes() {
        var ir = convert("""
                OPENQASM 3.0;
                qubit q;

                gate unused_gate a {
                    U(0.1, 0, 0) a;
                }
                gate gate_only_in_unused_def a {
                    U(0.2, 0, 0) a;
                }
                gate used_leaf a {
                    U(0.3, 0, 0) a;
                }
                gate used_root a {
                    used_leaf a;
                }

                def unused_helper() -> int {
                    return 1;
                }
                def unused_def(qubit a) {
                    int x = unused_helper();
                    gate_only_in_unused_def a;
                }
                def used_leaf_fn() -> int {
                    return 2;
                }
                def used_root_fn(qubit a) -> int {
                    used_root a;
                    return used_leaf_fn();
                }

                int result = used_root_fn(q);
                """);

        var eliminated = new DeadCodeEliminator().eliminate(ir);

        assertEquals(
                List.of("used_leaf", "used_root"),
                eliminated.gates().stream().map(QasmIr.GateDeclaration::name).toList()
        );
        assertEquals(
                List.of("used_leaf_fn", "used_root_fn"),
                eliminated.functions().stream().map(QasmIr.FunctionDeclaration::name).toList()
        );
    }

    @Test
    void keepsFunctionsReferencedInConditionsAndIndicesAndPreservesOrder() {
        var ir = convert("""
                OPENQASM 3.0;
                def idx_fn() -> int {
                    return 0;
                }
                def cond_fn() -> bool {
                    return true;
                }
                def unused_fn() -> int {
                    return 99;
                }
                array[int, 2] a = {1, 2};
                if (cond_fn()) {
                    a[idx_fn()] = 3;
                }
                """);

        var eliminated = new DeadCodeEliminator().eliminate(ir);

        assertEquals(
                List.of("idx_fn", "cond_fn"),
                eliminated.functions().stream().map(QasmIr.FunctionDeclaration::name).toList()
        );
    }
}
