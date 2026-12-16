package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.parser.QasmAstWalker;
import it.unito.qasm2c.semantic.Symbol.*;
import it.unito.qasm2c.source.SourceSpan;

import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Optional;

public final class SymbolResolver {
    public SymbolResolver() {
    }

    public SymbolResolution resolve(Program program) {
        Objects.requireNonNull(program, "program must not be null");
        var walker = new ResolutionWalker();
        walker.walk(program);
        return new SymbolResolution(walker.globalScope, walker.resolved);
    }

    private static final class ResolutionWalker implements QasmAstWalker {
        private final SymbolTable globalScope = SymbolTable.createGlobal();
        private final IdentityHashMap<Object, Symbol> resolved = new IdentityHashMap<>();

        private SymbolTable currentScope = globalScope;
        private boolean inGate = false;
        private boolean inDef = false;

        @Override
        public void visit(Block block) {
            var savedScope = currentScope;
            currentScope = currentScope.createChild();
            try {
                QasmAstWalker.super.visit(block);
            } finally {
                currentScope = savedScope;
            }
        }

        @Override
        public void visit(QuantumDeclaration decl) {
            QasmAstWalker.super.visit(decl);
            var symbol = new QubitSymbol(decl.name(), decl.type(), decl.span());
            currentScope.define(symbol);
            resolved.put(decl, symbol);
        }

        @Override
        public void visit(ClassicalDeclaration decl) {
            QasmAstWalker.super.visit(decl);
            var symbol = new VariableSymbol(decl.name(), decl.type(), VariableKind.MUTABLE, decl.span());
            currentScope.define(symbol);
            resolved.put(decl, symbol);
        }

        @Override
        public void visit(ConstDeclaration decl) {
            QasmAstWalker.super.visit(decl);
            var symbol = new VariableSymbol(decl.name(), decl.type(), VariableKind.CONST, decl.span());
            currentScope.define(symbol);
            resolved.put(decl, symbol);
        }

        @Override
        public void visit(IoDeclaration decl) {
            QasmAstWalker.super.visit(decl);
            var kind = decl.direction() == IoDirection.INPUT ? VariableKind.INPUT : VariableKind.OUTPUT;
            var symbol = new VariableSymbol(decl.name(), decl.type(), kind, decl.span());
            currentScope.define(symbol);
            resolved.put(decl, symbol);
        }

        @Override
        public void visit(AliasDeclaration decl) {
            QasmAstWalker.super.visit(decl);
            var symbol = new AliasSymbol(decl.name(), decl, decl.span());
            currentScope.define(symbol);
            resolved.put(decl, symbol);
        }

        @Override
        public void visit(GateDeclaration decl) {
            checkGlobalNameAvailable(decl.name(), decl.span());

            var gateScope = SymbolTable.createGlobal();
            for (var param : decl.params()) {
                gateScope.define(new GateParamSymbol(param, decl.span()));
            }
            for (var qubit : decl.qubits()) {
                gateScope.define(new GateQubitSymbol(qubit, decl.span()));
            }

            var savedScope = currentScope;
            var savedInGate = inGate;
            currentScope = gateScope;
            inGate = true;
            try {
                QasmAstWalker.super.visit(decl.body());
            } finally {
                inGate = savedInGate;
                currentScope = savedScope;
            }

            var gateSymbol = new GateSymbol.Defined(decl.name(), decl.params(), decl.qubits(), decl, decl.span());
            globalScope.define(gateSymbol);
            resolved.put(decl, gateSymbol);
        }

        @Override
        public void visit(DefDeclaration decl) {
            checkGlobalNameAvailable(decl.name(), decl.span());

            var defScope = SymbolTable.createGlobal();
            for (var param : decl.parameters()) {
                walk(param.type());
                Symbol paramSymbol;
                if (param.type() instanceof QubitType qubitType) {
                    paramSymbol = new QubitSymbol(param.name(), qubitType, param.span());
                } else {
                    paramSymbol = new VariableSymbol(param.name(), param.type(), VariableKind.PARAMETER, param.span());
                }
                defScope.define(paramSymbol);
                resolved.put(param, paramSymbol);
            }
            decl.returnType().ifPresent(this::walk);

            var savedScope = currentScope;
            var savedInDef = inDef;
            currentScope = defScope;
            inDef = true;
            try {
                QasmAstWalker.super.visit(decl.body());
            } finally {
                inDef = savedInDef;
                currentScope = savedScope;
            }

            var fnSymbol = new FunctionSymbol.Defined(decl.name(), decl.parameters(), decl.returnType(), decl, decl.span());
            globalScope.define(fnSymbol);
            resolved.put(decl, fnSymbol);
        }

        @Override
        public void visit(GateCall gateCall) {
            var symbol = resolveSymbol(gateCall.name())
                    .orElseThrow(() -> new QasmSemanticException("Undefined gate '" + gateCall.name() + "'", gateCall.span()));
            resolved.put(gateCall, symbol);
            QasmAstWalker.super.visit(gateCall);
        }

        @Override
        public void visit(IfStatement ifStatement) {
            walk(ifStatement.condition());
            walkScopedStatement(ifStatement.thenBranch());
            ifStatement.elseBranch().ifPresent(this::walkScopedStatement);
        }

        @Override
        public void visit(ForStatement forStatement) {
            walk(forStatement.variableType());
            walk(forStatement.iterable());

            var savedScope = currentScope;
            currentScope = currentScope.createChild();
            try {
                var loopSymbol = new VariableSymbol(
                        forStatement.variableName(),
                        forStatement.variableType(),
                        VariableKind.MUTABLE,
                        forStatement.span()
                );
                currentScope.define(loopSymbol);
                resolved.put(forStatement, loopSymbol);
                walk(forStatement.body());
            } finally {
                currentScope = savedScope;
            }
        }

        @Override
        public void visit(WhileStatement whileStatement) {
            walk(whileStatement.condition());
            walkScopedStatement(whileStatement.body());
        }

        @Override
        public void visit(Assignment assignment) {
            var target = assignment.target();
            var symbol = resolveSymbol(target.name())
                    .orElseThrow(() -> new QasmSemanticException("Undefined identifier '" + target.name() + "'", target.span()));
            resolved.put(target, symbol);
            QasmAstWalker.super.visit(assignment);
        }

        @Override
        public void visit(GateOperand.Indexed indexed) {
            var identifier = indexed.identifier();
            var symbol = resolveSymbol(identifier.name())
                    .orElseThrow(() -> new QasmSemanticException(
                            "Undefined qubit or alias '" + identifier.name() + "'",
                            identifier.span()
                    ));
            resolved.put(identifier, symbol);
            QasmAstWalker.super.visit(indexed);
        }

        @Override
        public void visit(Expression.Identifier identifier) {
            var symbol = resolveSymbol(identifier.name())
                    .orElseThrow(() -> new QasmSemanticException("Undefined identifier '" + identifier.name() + "'", identifier.span()));
            resolved.put(identifier, symbol);
        }

        @Override
        public void visit(Expression.FunctionCall functionCall) {
            var symbol = resolveSymbol(functionCall.name())
                    .orElseThrow(() -> new QasmSemanticException("Undefined function '" + functionCall.name() + "'", functionCall.span()));
            resolved.put(functionCall, symbol);
            QasmAstWalker.super.visit(functionCall);
        }

        @Override
        public void visit(Expression.QuantumCall quantumCall) {
            var symbol = resolveSymbol(quantumCall.name())
                    .orElseThrow(() -> new QasmSemanticException("Undefined gate or subroutine '" + quantumCall.name() + "'", quantumCall.span()));
            resolved.put(quantumCall, symbol);
            QasmAstWalker.super.visit(quantumCall);
        }

        private Optional<Symbol> resolveSymbol(String name) {
            if (!inGate && !inDef) {
                return currentScope.lookup(name);
            }

            var local = currentScope.lookupLocalChain(name);
            if (local.isPresent()) return local;

            var global = globalScope.lookupLocal(name);
            if (global.isPresent()) {
                var sym = global.get();
                var visible = switch (sym) {
                    case GateSymbol _ -> true;
                    case FunctionSymbol _ -> inDef;
                    case VariableSymbol v -> v.kind() == VariableKind.CONST;
                    default -> false;
                };
                if (visible) {
                    return Optional.of(sym);
                }
            }

            return SymbolTable.lookupBuiltin(name);
        }

        private void walkScopedStatement(Statement statement) {
            if (statement instanceof Block) {
                walk(statement);
                return;
            }
            var savedScope = currentScope;
            currentScope = currentScope.createChild();
            try {
                walk(statement);
            } finally {
                currentScope = savedScope;
            }
        }

        private void checkGlobalNameAvailable(String name, SourceSpan span) {
            if (SymbolTable.isBuiltin(name)) {
                throw new QasmSemanticException("Cannot redefine builtin symbol '" + name + "'", span);
            }
            var existing = globalScope.lookupLocal(name);
            if (existing.isPresent()) {
                throw new QasmSemanticException(
                        "Duplicate declaration of '" + name + "' (previously declared at line " + existing.get().span().line() + ")",
                        span
                );
            }
        }
    }
}
