package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

public class QasmSemanticAnalyzer {
    public AnalyzedQasmProgram analyze(QasmAst.Program program) {
        return new AnalyzedQasmProgram(program);
    }
}
