package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Objects;

public record AnalyzedQasmProgram(
        QasmAst.Program program,
        SymbolResolution symbols,
        ConstEvaluation constants,
        TypeCheckResult types
) {
    public AnalyzedQasmProgram {
        Objects.requireNonNull(program, "program must not be null");
        Objects.requireNonNull(symbols, "symbols must not be null");
        Objects.requireNonNull(constants, "constants must not be null");
        Objects.requireNonNull(types, "types must not be null");
    }
}
