package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class IncludeMerger {
    public IncludeMerger() {
    }

    public QasmAst.Program merge(QasmAst.Program program, Map<String, QasmAst.Program> includes) {
        var merged = new ArrayList<QasmAst.Statement>();
        var active = new LinkedHashSet<String>();
        if (includes.get(program.span().source()) == program) {
            active.add(program.span().source());
        }
        mergeStatements(program.statements(), includes, merged, active);
        return new QasmAst.Program(program.version(), List.copyOf(merged), program.span());
    }

    private void mergeStatements(
            List<QasmAst.Statement> statements,
            Map<String, QasmAst.Program> includes,
            List<QasmAst.Statement> merged,
            Set<String> active
    ) {
        for (var statement : statements) {
            if (!(statement instanceof QasmAst.Include include)) {
                merged.add(statement);
                continue;
            }
            var path = include.path();
            var included = includes.get(path);
            if (included == null) {
                throw new IllegalArgumentException("Unresolved include: " + path);
            }
            if (!active.add(path)) {
                throw new IllegalStateException("Circular include detected: " + String.join(" -> ", active) + " -> " + path);
            }
            mergeStatements(included.statements(), includes, merged, active);
            active.remove(path);
        }
    }
}
