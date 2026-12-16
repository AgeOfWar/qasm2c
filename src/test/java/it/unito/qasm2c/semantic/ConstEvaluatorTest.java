package it.unito.qasm2c.semantic;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.parser.QasmParser;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstEvaluatorTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();
    private final SymbolResolver resolver = new SymbolResolver();
    private final ConstEvaluator evaluator = new ConstEvaluator();

    private ConstEvaluation evaluate(String source) {
        var program = parser.parse(lexer.tokenize(source));
        var symbols = resolver.resolve(program);
        return evaluator.evaluate(program, symbols);
    }

    @Test
    void evaluatesLiteralsBuiltinsOperatorsCastsAndSizeof() {
        var source = """
                OPENQASM 3.0;
                const int[32] A = 2 + 3 * 4;
                const float[64] TAU_HALF = τ / 2;
                const float[64] FROM_EULER = sin(0.0) + euler;
                const complex[float[64]] Z = 1.5 + 2.5im;
                const float[64] Z_RE = real(Z);
                const float[64] Z_IM = imag(Z);
                const uint[8] PC = popcount(7);
                const float[64] M = mod(5.5, 2.0);
                const int[32] CASTED = int[32](3.9);
                array[int[32], 2, A] mat;
                const int[32] ROWS = sizeof(mat);
                const int[32] COLS = sizeof(mat, 1);
                """;
        var program = parser.parse(lexer.tokenize(source));
        var symbols = resolver.resolve(program);
        var eval = evaluator.evaluate(program, symbols);

        var stmts = program.statements();
        var aDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(0));
        var aSym = symbols.resolvedSymbols().get(aDecl);
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(14)), eval.symbolValues().get(aSym));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(14)), eval.expressionValues().get(aDecl.initializer()));

        var tauDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(1));
        assertEquals(new ConstValue.FloatVal(Math.PI), eval.expressionValues().get(tauDecl.initializer()));

        var eulerDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(2));
        assertEquals(new ConstValue.FloatVal(Math.E), eval.expressionValues().get(eulerDecl.initializer()));

        var zReDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(4));
        assertEquals(new ConstValue.FloatVal(1.5), eval.expressionValues().get(zReDecl.initializer()));

        var zImDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(5));
        assertEquals(new ConstValue.FloatVal(2.5), eval.expressionValues().get(zImDecl.initializer()));

        var pcDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(6));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(3)), eval.expressionValues().get(pcDecl.initializer()));

        var modDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(7));
        assertEquals(new ConstValue.FloatVal(1.5), eval.expressionValues().get(modDecl.initializer()));

        var castDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(8));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(3)), eval.expressionValues().get(castDecl.initializer()));

        var rowsDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(10));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(2)), eval.expressionValues().get(rowsDecl.initializer()));

        var colsDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, stmts.get(11));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(14)), eval.expressionValues().get(colsDecl.initializer()));
    }

    @Test
    void coercesConstInitializersToDeclaredType() {
        var source = """
                OPENQASM 3.0;
                const float[64] F = 3;
                const bool B = 2;
                """;
        var program = parser.parse(lexer.tokenize(source));
        var symbols = resolver.resolve(program);
        var eval = evaluator.evaluate(program, symbols);

        var fDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, program.statements().get(0));
        var fSym = symbols.resolvedSymbols().get(fDecl);
        assertEquals(new ConstValue.FloatVal(3.0), eval.symbolValues().get(fSym));
        assertEquals(new ConstValue.FloatVal(3.0), eval.expressionValues().get(fDecl.initializer()));

        var bDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, program.statements().get(1));
        var bSym = symbols.resolvedSymbols().get(bDecl);
        assertEquals(new ConstValue.BoolVal(true), eval.symbolValues().get(bSym));
        assertEquals(new ConstValue.BoolVal(true), eval.expressionValues().get(bDecl.initializer()));
    }

    @Test
    void skipsInvalidArityOrOutOfBoundsSizeofWithoutCrashing() {
        var source = """
                OPENQASM 3.0;
                array[int[32], 2] a;
                int[32] x1 = sizeof(a, 1);
                float[64] x2 = sin();
                float[64] x3 = real();
                uint[8] x4 = popcount();
                """;
        var program = parser.parse(lexer.tokenize(source));
        var symbols = resolver.resolve(program);
        var eval = evaluator.evaluate(program, symbols);

        for (var i = 1; i <= 4; i++) {
            var decl = assertInstanceOf(QasmAst.ClassicalDeclaration.class, program.statements().get(i));
            var init = decl.initializer().orElseThrow();
            assertFalse(eval.expressionValues().containsKey(init));
        }
    }

    @Test
    void throwsOnConstantArithmeticErrorsAndRemainsReusable() {
        assertThrows(QasmSemanticException.class, () -> evaluate("const int[32] x = 1 / 0;"));
        assertThrows(QasmSemanticException.class, () -> evaluate("const int[32] x = 1 % 0;"));
        assertThrows(QasmSemanticException.class, () -> evaluate("const int[32] x = 1 << -1;"));

        var program = parser.parse(lexer.tokenize("OPENQASM 3.0;\nconst int[32] ok = 40 + 2;"));
        var symbols = resolver.resolve(program);
        var eval = evaluator.evaluate(program, symbols);
        var okDecl = assertInstanceOf(QasmAst.ConstDeclaration.class, program.statements().getFirst());
        assertTrue(eval.expressionValues().containsKey(okDecl.initializer()));
        assertEquals(new ConstValue.IntVal(BigInteger.valueOf(42)), eval.expressionValues().get(okDecl.initializer()));
    }
}
