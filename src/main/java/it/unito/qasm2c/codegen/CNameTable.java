package it.unito.qasm2c.codegen;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import it.unito.qasm2c.ir.QasmIr;

final class CNameTable {
    private final Map<QasmIr.Variable, String> variableNames = new HashMap<>();
    private final Map<QasmIr.FunctionDeclaration, String> functionNames = new HashMap<>();
    private final Map<QasmIr.GateDeclaration, String> gateNames = new HashMap<>();
    private final Set<String> globalNames = new HashSet<>();
    private Set<String> localNames;

    void enterLocalScope() {
        localNames = new HashSet<>();
    }

    void exitLocalScope() {
        localNames = null;
    }

    public String nameOf(QasmIr.Variable variable) {
        return variableNames.computeIfAbsent(variable, v -> allocateName(v.name()));
    }

    public String nameOf(QasmIr.FunctionDeclaration declaration) {
        return functionNames.computeIfAbsent(declaration, fn -> allocateName(fn.name()));
    }

    public String nameOf(QasmIr.GateDeclaration declaration) {
        return gateNames.computeIfAbsent(declaration, g -> allocateName(g.name()));
    }

    public String allocateName(String rawName) {
        var base = CIdentifiers.sanitize(rawName);
        var candidate = base;
        var suffix = 1;
        while (globalNames.contains(candidate) || (localNames != null && localNames.contains(candidate))) {
            candidate = base + "_" + suffix++;
        }
        if (localNames != null) {
            localNames.add(candidate);
        } else {
            globalNames.add(candidate);
        }
        return candidate;
    }
}
