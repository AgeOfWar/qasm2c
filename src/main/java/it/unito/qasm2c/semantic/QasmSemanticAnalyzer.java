package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Objects;

public class QasmSemanticAnalyzer {
    private final AstValidator astValidator = new AstValidator();
    private final SymbolResolver symbolResolver = new SymbolResolver();
    private final ConstEvaluator constEvaluator = new ConstEvaluator();
    private final TypeChecker typeChecker = new TypeChecker();

    public AnalyzedQasmProgram analyze(QasmAst.Program program) {
        Objects.requireNonNull(program, "program must not be null");
        astValidator.validate(program);
        var symbols = symbolResolver.resolve(program);
        var constants = constEvaluator.evaluate(program, symbols);
        var types = typeChecker.check(program, symbols, constants);
        return new AnalyzedQasmProgram(program, symbols, constants, types);
    }
}
