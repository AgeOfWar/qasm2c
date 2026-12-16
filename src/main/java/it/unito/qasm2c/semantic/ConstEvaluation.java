package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

public record ConstEvaluation(
        Map<QasmAst.Expression, ConstValue> expressionValues,
        Map<Symbol, ConstValue> symbolValues
) {
    public ConstEvaluation {
        Objects.requireNonNull(expressionValues, "expressionValues must not be null");
        Objects.requireNonNull(symbolValues, "symbolValues must not be null");

        expressionValues = Collections.unmodifiableMap(new IdentityHashMap<>(expressionValues));
        symbolValues = Collections.unmodifiableMap(new IdentityHashMap<>(symbolValues));
    }
}
