package it.unito.qasm2c.semantic;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

public record SymbolResolution(
        SymbolTable globalSymbols,
        Map<Object, Symbol> resolvedSymbols
) {
    public SymbolResolution {
        Objects.requireNonNull(globalSymbols, "globalSymbols must not be null");
        Objects.requireNonNull(resolvedSymbols, "resolvedSymbols must not be null");

        var copy = new IdentityHashMap<Object, Symbol>(resolvedSymbols);
        resolvedSymbols = Collections.unmodifiableMap(copy);
    }
}
