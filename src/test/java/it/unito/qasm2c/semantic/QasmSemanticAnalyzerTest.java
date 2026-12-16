package it.unito.qasm2c.semantic;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.parser.QasmParser;
import it.unito.qasm2c.semantic.Symbol.*;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QasmSemanticAnalyzerTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();
    private final QasmSemanticAnalyzer analyzer = new QasmSemanticAnalyzer();

    private AnalyzedQasmProgram analyze(String source) {
        return analyzer.analyze(parser.parse(lexer.tokenize(source)));
    }

    private AnalyzedQasmProgram analyzeWithIncludes(String source, Path baseDir) {
        var program = parser.parse(lexer.tokenize(source, "main.qasm"));
        var includes = new IncludeResolver(lexer, parser, baseDir).resolve(program, "main.qasm");
        var merged = new IncludeMerger().merge(program, includes);
        return analyzer.analyze(merged);
    }

    @Test
    void analyzesBundledStdgatesCleanly() throws IOException {
        try (var stream = QasmSemanticAnalyzerTest.class.getResourceAsStream("/stdlib/stdgates.inc")) {
            assertNotNull(stream);
            var stdgatesSource = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            var analyzed = analyze(stdgatesSource);

            for (var name : List.of("p", "x", "y", "z", "h", "s", "sdg", "t", "tdg", "sx", "rx", "ry", "rz",
                    "cx", "cy", "cz", "cp", "crx", "cry", "crz", "ch", "swap", "ccx", "cswap", "cu", "CX", "u1", "u2", "u3")) {
                var sym = analyzed.symbols().globalSymbols().lookupLocal(name).orElseThrow();
                assertInstanceOf(GateSymbol.Defined.class, sym);
            }
        }
    }

    @Test
    void analyzesEndToEndProgramsWithStdgatesAndResolvesAstNodes() {
        var bell = analyzeWithIncludes("""
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                bit[2] c;
                h q[0];
                cx q[0], q[1];
                c = measure q;
                """, Path.of("."));

        assertInstanceOf(QubitSymbol.class, bell.symbols().globalSymbols().lookupLocal("q").orElseThrow());
        assertInstanceOf(VariableSymbol.class, bell.symbols().globalSymbols().lookupLocal("c").orElseThrow());
        var hCall = bell.program().statements().stream()
                .filter(s -> s instanceof QasmAst.GateCall g && g.name().equals("h"))
                .map(QasmAst.GateCall.class::cast)
                .findFirst()
                .orElseThrow();
        var resolvedGate = assertInstanceOf(GateSymbol.Defined.class, bell.symbols().resolvedSymbols().get(hCall));
        assertEquals("h", resolvedGate.name());

        var teleportation = analyzeWithIncludes("""
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[3] q;
                bit c0;
                bit c1;
                bit c2;
                U(pi / 4, 0, pi / 2) q[0];
                h q[1];
                cx q[1], q[2];
                barrier q;
                cx q[0], q[1];
                h q[0];
                c0 = measure q[0];
                c1 = measure q[1];
                if (c1 == 1) { x q[2]; }
                if (c0 == 1) { z q[2]; }
                c2 = measure q[2];
                reset q[0];
                """, Path.of("."));
        assertTrue(teleportation.symbols().globalSymbols().lookupLocal("c2").isPresent());

        var qft3 = analyzeWithIncludes("""
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[3] q;
                bit[3] c;
                h q[0];
                cp(pi / 2) q[1], q[0];
                cp(pi / 4) q[2], q[0];
                h q[1];
                cp(pi / 2) q[2], q[1];
                h q[2];
                swap q[0], q[2];
                c = measure q;
                """, Path.of("."));
        assertTrue(qft3.symbols().globalSymbols().lookupLocal("q").isPresent());
    }

    @Test
    void enforcesLexicalScopingShadowingAndRejectsUndefinedOrForwardRefs() {
        var analyzed = analyze("""
                OPENQASM 3.0;
                int[32] x = 1;
                {
                    int[32] x = 2;
                    x = x + 1;
                }
                for int i in [0:2] {
                    int[32] y = x + i;
                }
                """);
        var globalX = assertInstanceOf(VariableSymbol.class, analyzed.symbols().globalSymbols().lookupLocal("x").orElseThrow());
        assertEquals(VariableKind.MUTABLE, globalX.kind());

        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 1; int[32] x = 2;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = x + 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] y = unknown + 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("for int i in [0:1] {} int[32] z = i;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; h q; gate h a { U(pi/2, 0, pi) a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] y = fn(); def fn() -> int[32] { return 1; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; CX q[0], q[1];"));
    }

    @Test
    void validatesGateIsolationParametersModifiersArityAndBodyRules() {
        var ok = analyze("""
                OPENQASM 3.0;
                const float[64] ANGLE = pi / 2;
                qubit[3] q;
                gate my_x a { U(π, 0, π) a; gphase(-ANGLE); }
                gate my_pair(theta) a, b { my_x a; ctrl @ my_x a, b; }
                inv @ pow(0.5) @ ctrl(2) @ my_x q[0], q[1], q[2];
                my_pair(ANGLE) q[0], q[1];
                ctrl @ gphase(pi) q[0];
                """);
        assertTrue(ok.symbols().globalSymbols().lookupLocal("my_pair").isPresent());

        assertThrows(QasmSemanticException.class, () -> analyze("gate g(a, a) q { }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a, a { }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g(a) a { }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a { g a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; gate g a { U(0, 0, 0) q; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] t = 1.0; gate g a { U(t, 0, 0) a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a { reset a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a { if (true) U(0,0,0) a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a { bit b = measure a; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("gate g a { U(0, 0, 0) a[0]; }"));
    }

    @Test
    void validatesSubroutinesControlFlowAndScopeIsolation() {
        var analyzed = analyze("""
                OPENQASM 3.0;
                const int[32] K = 2;
                gate x_gate a { U(pi, 0, pi) a; }
                def helper(qubit[2] reg, readonly array[int[32], #dim=1] arr) -> bit {
                    bit r = measure reg[0];
                    x_gate reg[1];
                    int[32] v = arr[0] + K;
                    if (v > 0) {
                        for int i in [0:1] {
                            continue;
                        }
                    }
                    return r;
                }
                """);
        var helper = assertInstanceOf(FunctionSymbol.Defined.class, analyzed.symbols().globalSymbols().lookupLocal("helper").orElseThrow());
        assertEquals(2, helper.parameters().size());

        var builtinProgram = analyze("""
                OPENQASM 3.0;
                qubit q;
                U(pi / 2, 0, sin(0.5)) q;
                """);
        var uCall = assertInstanceOf(QasmAst.GateCall.class, builtinProgram.program().statements().get(1));
        assertInstanceOf(GateSymbol.Builtin.class, builtinProgram.symbols().resolvedSymbols().get(uCall));
        var divExpr = assertInstanceOf(QasmAst.Expression.Binary.class, uCall.arguments().getFirst());
        var piExpr = assertInstanceOf(QasmAst.Expression.Identifier.class, divExpr.left());
        var piSym = assertInstanceOf(VariableSymbol.class, builtinProgram.symbols().resolvedSymbols().get(piExpr));
        assertEquals(VariableKind.CONST, piSym.kind());
        var sinExpr = assertInstanceOf(QasmAst.Expression.FunctionCall.class, uCall.arguments().get(2));
        assertInstanceOf(FunctionSymbol.Builtin.class, builtinProgram.symbols().resolvedSymbols().get(sinExpr));

        assertThrows(QasmSemanticException.class, () -> analyze("return 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("break;"));
        assertThrows(QasmSemanticException.class, () -> analyze("continue;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] g = 1; def f() -> int[32] { return g; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; def f() { reset q; }"));
    }

    @Test
    void enforcesBuiltinProtectionAndGlobalOnlyDeclarations() {
        assertThrows(QasmSemanticException.class, () -> analyze("gate U a {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] pi = 3.0;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] sin = 1;"));

        assertThrows(QasmSemanticException.class, () -> analyze("{ qubit q; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("{ gate g a {} }"));
        assertThrows(QasmSemanticException.class, () -> analyze("{ def f() {} }"));
        assertThrows(QasmSemanticException.class, () -> analyze("{ input int[32] x; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("{ output bit c; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("if (true) qubit q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("while (false) qubit q;"));
    }

    @Test
    void validatesVersionsAndUnresolvedIncludes() {
        assertTrue(analyze("OPENQASM 3.0;\nqubit q;").symbols().globalSymbols().lookupLocal("q").isPresent());
        assertTrue(analyze("OPENQASM 3;\nqubit q;").symbols().globalSymbols().lookupLocal("q").isPresent());

        assertThrows(QasmSemanticException.class, () -> analyze("OPENQASM 2.0;\nqubit q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("OPENQASM 4.0;\nqubit q;"));

        var unresolved = assertThrows(
                QasmSemanticException.class,
                () -> analyze("OPENQASM 3.0;\ninclude \"stdgates.inc\";")
        );
        assertEquals(new SourceSpan(2, 1, 14, 23), unresolved.getSpan());
    }

    @Test
    void rejectsUnsupportedOpenQasm3ConstructsWithAccurateSpans() {
        var calEx = assertThrows(QasmSemanticException.class, () -> analyze("cal {}"));
        assertEquals(new SourceSpan(1, 1, 0, 6), calEx.getSpan());

        assertThrows(QasmSemanticException.class, () -> analyze("defcalgrammar \"openpulse\";"));
        assertThrows(QasmSemanticException.class, () -> analyze("defcal x $0 { play(d, w); }"));
        assertThrows(QasmSemanticException.class, () -> analyze("extern ext(int[32]);"));
        assertThrows(QasmSemanticException.class, () -> analyze("U(0, 0, 0) $0;"));
        assertThrows(QasmSemanticException.class, () -> analyze("$0;"));
        assertThrows(QasmSemanticException.class, () -> analyze("box {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; delay[10ns] q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("duration d;"));
        assertThrows(QasmSemanticException.class, () -> analyze("stretch s;"));
        assertThrows(QasmSemanticException.class, () -> analyze("duration d = durationof({});"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; U(0, 0, 0)[10ns] q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("gphase(pi)[10ns];"));
    }

    @Test
    void resolverInstanceCanAnalyzeMultipleIndependentPrograms() {
        var resolver = new SymbolResolver();

        var broken = parser.parse(lexer.tokenize("OPENQASM 3.0;\nint[32] x = unknown;"));
        assertThrows(QasmSemanticException.class, () -> resolver.resolve(broken));

        var first = parser.parse(lexer.tokenize("OPENQASM 3.0;\nqubit q;\nint[32] x = 1;"));
        var second = parser.parse(lexer.tokenize("OPENQASM 3.0;\nbit q;\nfloat[64] x = 2.0;"));

        var firstAnalyzed = resolver.resolve(first);
        var secondAnalyzed = resolver.resolve(second);

        assertInstanceOf(QubitSymbol.class, firstAnalyzed.globalSymbols().lookupLocal("q").orElseThrow());
        var secondQ = assertInstanceOf(VariableSymbol.class, secondAnalyzed.globalSymbols().lookupLocal("q").orElseThrow());
        assertInstanceOf(QasmAst.ScalarType.Bit.class, secondQ.type());
        assertInstanceOf(VariableSymbol.class, secondAnalyzed.globalSymbols().lookupLocal("x").orElseThrow());
    }
}
