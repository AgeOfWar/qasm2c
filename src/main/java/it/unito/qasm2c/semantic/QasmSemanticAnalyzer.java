package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Objects;

public class QasmSemanticAnalyzer {
    private final AstValidator astValidator = new AstValidator();
    private final SymbolResolver symbolResolver = new SymbolResolver();

    public AnalyzedQasmProgram analyze(QasmAst.Program program) {
        Objects.requireNonNull(program, "program must not be null");
        astValidator.validate(program);
        return symbolResolver.resolve(program);
    }
}
