package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

public record TypeCheckResult(
        Map<QasmAst.Expression, SemanticType> expressionTypes,
        Map<Symbol, SemanticType> symbolTypes
) {
    public TypeCheckResult {
        Objects.requireNonNull(expressionTypes, "expressionTypes must not be null");
        Objects.requireNonNull(symbolTypes, "symbolTypes must not be null");

        expressionTypes = Collections.unmodifiableMap(new IdentityHashMap<>(expressionTypes));
        symbolTypes = Collections.unmodifiableMap(new IdentityHashMap<>(symbolTypes));
    }
}
