package it.unito.qasm2c.semantic;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.parser.QasmParser;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypeCheckerTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();
    private final QasmSemanticAnalyzer analyzer = new QasmSemanticAnalyzer();

    private AnalyzedQasmProgram analyze(String source) {
        return analyzer.analyze(parser.parse(lexer.tokenize(source)));
    }

    @Test
    void recordsSymbolTypesExpressionTypesAndConstValues() {
        var analyzed = analyze("""
                OPENQASM 3.0;
                const int[32] N = 1 + 2;
                const float[64] HALF_PI = pi / 2;
                input angle[32] phi;
                output bit[3] result;
                qubit[N + 1] q;
                let pair = q[0:1];
                let both = q[0] ++ q[3];
                complex[float[64]] z = 0.5 + 0.5im;
                array[int[32], 2, 3] mat = {{1, 2, 3}, {4, 5, 6}};
                bit[2] low = "10";
                def check(qubit[2] reg, readonly array[int[32], #dim=2] a) -> bit {
                    bit b0 = measure reg[0];
                    bit b1 = measure reg[1];
                    return b0 ^ b1;
                }
                result[0] = check(pair, mat);
                int[32] rows = sizeof(mat);
                int[32] cols = sizeof(mat, 1);
                float[64] re = real(z);
                float[64] im_part = imag(z);
                uint[8] bits = popcount(low);
                uint[8] shifted = rotl(bits, 1);
                float[64] m = mod(5.5, 2.0);
                """);

        var nDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, analyzed.program().statements().get(0));
        var nSym = analyzed.symbols().resolvedSymbols().get(nDecl);
        assertEquals(new SemanticType.Int(OptionalInt.of(32)), analyzed.types().symbolTypes().get(nSym));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(3)), analyzed.constants().symbolValues().get(nSym));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(3)), analyzed.constants().expressionValues().get(nDecl.initializer()));

        var halfPiDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, analyzed.program().statements().get(1));
        assertEquals(
                new ConstValue.FloatVal(Math.PI / 2.0),
                analyzed.constants().expressionValues().get(halfPiDecl.initializer())
        );

        var qDecl = assertInstanceOf(QasmAst.QuantumDeclaration.class, analyzed.program().statements().get(4));
        assertEquals(
                new SemanticType.Qubit(OptionalInt.of(4)),
                analyzed.types().symbolTypes().get(analyzed.symbols().resolvedSymbols().get(qDecl))
        );

        var pairDecl = assertInstanceOf(QasmAst.AliasDeclaration.class, analyzed.program().statements().get(5));
        assertEquals(
                new SemanticType.Qubit(OptionalInt.of(2)),
                analyzed.types().symbolTypes().get(analyzed.symbols().resolvedSymbols().get(pairDecl))
        );

        var bothDecl = assertInstanceOf(QasmAst.AliasDeclaration.class, analyzed.program().statements().get(6));
        assertEquals(
                new SemanticType.Qubit(OptionalInt.of(2)),
                analyzed.types().symbolTypes().get(analyzed.symbols().resolvedSymbols().get(bothDecl))
        );

        var matDecl = assertInstanceOf(QasmAst.ClassicalDeclaration.class, analyzed.program().statements().get(8));
        assertEquals(
                new SemanticType.Array(new SemanticType.Int(OptionalInt.of(32)), List.of(2, 3), 2, false),
                analyzed.types().symbolTypes().get(analyzed.symbols().resolvedSymbols().get(matDecl))
        );

        var checkAssign = assertInstanceOf(QasmAst.Assignment.class, analyzed.program().statements().get(11));
        assertInstanceOf(SemanticType.Bit.class, analyzed.types().expressionTypes().get(checkAssign.value()));
        assertTrue(analyzed.constants().expressionValues().containsKey(nDecl.initializer()));
    }

    @Test
    void enforcesGateAndModifierArityTypesAndBroadcasting() {
        var valid = analyze("""
                OPENQASM 3.0;
                const int[32] K = 2;
                qubit[2] qa;
                qubit[2] qb;
                qubit q0;
                qubit[3] q3;
                gate my_x a { U(pi, 0, pi) a; }
                ctrl(K) @ my_x qa, qb, q0;
                pow(0.5) @ my_x qa;
                inv @ my_x qa;
                ctrl @ gphase(pi) q0;
                my_x qa;
                """);
        assertTrue(valid.symbols().globalSymbols().lookupLocal("my_x").isPresent());

        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; U(0, 0) q[0];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; U(0, 0, 0) q[0], q[1];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; ctrl @ U(0, 0, 0) q[0];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; gphase(0, 1);"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; ctrl @ gphase(pi);"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; ctrl(0) @ U(0, 0, 0) q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; int[32] k = 1; ctrl(k) @ U(0, 0, 0) q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; ctrl(1.5) @ U(0, 0, 0) q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; pow(true) @ U(0, 0, 0) q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; bool b = true; U(b, 0, 0) q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] c = 0; U(0, 0, 0) c;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] a; qubit[3] b; ctrl @ U(0, 0, 0) a, b;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] c = 0; reset c;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] c = 0; barrier c;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] c = 0; nop c;"));
    }

    @Test
    void enforcesMutabilityForVariablesArraysAndAliases() {
        analyze("""
                OPENQASM 3.0;
                bit[2] c = "00";
                let alias_c = c[0:1];
                alias_c[0] = 1;
                alias_c = "10";
                int[32] n = 1;
                n += 2;
                n <<= 1;
                n **= 3;
                """);

        assertThrows(QasmSemanticException.class, () -> analyze("const int[32] c = 1; c = 2;"));
        assertThrows(QasmSemanticException.class, () -> analyze("input int[32] inp; inp = 2;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; q = 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; let a = q[0:1]; a = 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; let a = q[0:1]; a[0] = 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("""
                def f(readonly array[int[32], 2] arr) {
                    arr[0] = 1;
                }
                """));
        assertThrows(QasmSemanticException.class, () -> analyze("""
                def inner(mutable array[int[32], 2] m) {}
                def outer(readonly array[int[32], 2] r) {
                    inner(r);
                }
                """));
        assertThrows(QasmSemanticException.class, () -> analyze("bool b = true; b += 1;"));
    }

    @Test
    void validatesTypesConstantsAliasesArraysAndIndexing() {
        assertThrows(QasmSemanticException.class, () -> analyze("complex[int[32]] z;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 1; const int[32] y = x;"));
        assertThrows(QasmSemanticException.class, () -> analyze("const int[32] x = 1 / 0;"));
        assertThrows(QasmSemanticException.class, () -> analyze("const int[32] x = 1 << -1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[0] q;"));
        assertThrows(QasmSemanticException.class, () -> analyze("bit[2] c = \"101\";"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 0.5 + 0.5im;"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; bit b; let mixed = q ++ b;"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 1; let bad = x;"));

        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 2] a = {1, 2, 3};"));
        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 2, 2] a = {1, 2};"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] a = {1, 2};"));

        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; U(0, 0, 0) q[2];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; U(0, 0, 0) q[-3];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; U(0, 0, 0) q[0];"));
        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 3] a; int[32] x = a[{0, 1}];"));
        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 3] a; int[32] x = a[3];"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[3] q; let s = q[0:0:2];"));

        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; int[32] x = int[32](q);"));
        assertThrows(QasmSemanticException.class, () -> analyze("def v() {} int[32] x = v();"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; int[32] x = q + 1;"));
        assertThrows(QasmSemanticException.class, () -> analyze("complex z1 = 1im; complex z2 = 2im; bool b = z1 < z2;"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] f = 1.5; float[64] g = f << 1;"));
    }

    @Test
    void validatesControlFlowReturnAndBuiltinFunctions() {
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] f = 1.0; if (f) {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit q; while (q) {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("for float[64] f in [0:2] {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("for int i in [:2] {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("qubit[2] q; for int i in q {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 2, 2] m; for int i in m {}"));

        assertThrows(QasmSemanticException.class, () -> analyze("float[64] f = 1.0; switch (f) {}"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 0; int[32] y = 1; switch (x) { case y {} }"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 0; switch (x) { case 1 {} case 1 {} }"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] x = 0; switch (x) { default {} default {} }"));

        assertThrows(QasmSemanticException.class, () -> analyze("def f() { return 1; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("def f() -> int[32] { return; }"));
        assertThrows(QasmSemanticException.class, () -> analyze("def f(int[32] a) -> int[32] { return a; } int[32] r = f(1, 2);"));
        assertThrows(QasmSemanticException.class, () -> analyze("def f(qubit[2] q) {} qubit[3] q3; f(q3);"));

        assertThrows(QasmSemanticException.class, () -> analyze("float[64] x = sin();"));
        assertThrows(QasmSemanticException.class, () -> analyze("bool b = true; float[64] x = sin(b);"));
        assertThrows(QasmSemanticException.class, () -> analyze("array[int[32], 2] a; int[32] x = sizeof(a, 1);"));
        assertThrows(QasmSemanticException.class, () -> analyze("int[32] n = 1; int[32] x = sizeof(n);"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] x = 1.0; float[64] y = mod(x);"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] x = 1.0; uint[8] y = popcount(x);"));
        assertThrows(QasmSemanticException.class, () -> analyze("float[64] x = 1.0; float[64] y = rotl(x, 1);"));
    }
}
