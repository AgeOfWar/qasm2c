package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

public record AnalyzedQasmProgram(
        QasmAst.Program program,
        SymbolTable globalSymbols,
        Map<Object, Symbol> resolvedSymbols
) {
    public AnalyzedQasmProgram {
        Objects.requireNonNull(program, "program must not be null");
        Objects.requireNonNull(globalSymbols, "globalSymbols must not be null");
        Objects.requireNonNull(resolvedSymbols, "resolvedSymbols must not be null");

        var copy = new IdentityHashMap<Object, Symbol>(resolvedSymbols);
        resolvedSymbols = Collections.unmodifiableMap(copy);
    }
}
