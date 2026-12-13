package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.semantic.Symbol.FunctionSymbol;
import it.unito.qasm2c.semantic.Symbol.GateSymbol;
import it.unito.qasm2c.semantic.Symbol.VariableKind;
import it.unito.qasm2c.semantic.Symbol.VariableSymbol;
import it.unito.qasm2c.source.SourceSpan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class SymbolTable {
    public static final SourceSpan BUILTIN_SPAN = new SourceSpan("<builtin>", 1, 1, 0, 0);

    private static final Map<String, Symbol> BUILTINS = buildBuiltins();

    private final SymbolTable parent;
    private final Map<String, Symbol> symbols = new LinkedHashMap<>();

    private SymbolTable(SymbolTable parent) {
        this.parent = parent;
    }

    public static SymbolTable createGlobal() {
        return new SymbolTable(null);
    }

    public SymbolTable createChild() {
        return new SymbolTable(this);
    }

    public static Optional<Symbol> lookupBuiltin(String name) {
        Objects.requireNonNull(name, "name must not be null");
        return Optional.ofNullable(BUILTINS.get(name));
    }

    public static boolean isBuiltin(String name) {
        Objects.requireNonNull(name, "name must not be null");
        return BUILTINS.containsKey(name);
    }

    public void define(Symbol symbol) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        var name = symbol.name();
        if (isBuiltin(name)) {
            throw new QasmSemanticException("Cannot redefine builtin symbol '" + name + "'", symbol.span());
        }
        var existing = symbols.get(name);
        if (existing != null) {
            throw new QasmSemanticException(
                    "Duplicate declaration of '" + name + "' (previously declared at line " + existing.span().line() + ")",
                    symbol.span()
            );
        }
        symbols.put(name, symbol);
    }

    public Optional<Symbol> lookupLocal(String name) {
        Objects.requireNonNull(name, "name must not be null");
        return Optional.ofNullable(symbols.get(name));
    }

    public Optional<Symbol> lookupLocalChain(String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (var scope = this; scope != null; scope = scope.parent) {
            var found = scope.symbols.get(name);
            if (found != null) {
                return Optional.of(found);
            }
        }
        return Optional.empty();
    }

    public Optional<Symbol> lookup(String name) {
        return lookupLocalChain(name).or(() -> lookupBuiltin(name));
    }

    public Map<String, Symbol> localSymbols() {
        return Collections.unmodifiableMap(symbols);
    }

    private static Map<String, Symbol> buildBuiltins() {
        var map = new LinkedHashMap<String, Symbol>();
        map.put("U", new GateSymbol.Builtin("U", 3, 1, BUILTIN_SPAN));
        var floatType = new QasmAst.ScalarType.Float(Optional.empty(), BUILTIN_SPAN);
        for (var constant : new String[]{"pi", "\u03C0", "tau", "\u03C4", "euler", "\u2107"}) {
            map.put(constant, new VariableSymbol(constant, floatType, VariableKind.CONST, BUILTIN_SPAN));
        }
        for (var fn : new String[]{
                "sin", "cos", "tan", "arcsin", "arccos", "arctan",
                "exp", "log", "sqrt", "ceiling", "floor", "mod",
                "popcount", "rotl", "rotr", "sizeof", "real", "imag"
        }) {
            map.put(fn, new FunctionSymbol.Builtin(fn, BUILTIN_SPAN));
        }
        return Collections.unmodifiableMap(map);
    }
}
