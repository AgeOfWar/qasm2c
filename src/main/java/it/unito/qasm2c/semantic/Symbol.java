package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.source.SourceSpan;

import java.util.List;
import java.util.Optional;

public sealed interface Symbol
        permits Symbol.QubitSymbol, Symbol.VariableSymbol, Symbol.AliasSymbol,
                Symbol.GateSymbol, Symbol.FunctionSymbol, Symbol.GateParamSymbol, Symbol.GateQubitSymbol {
    String name();

    SourceSpan span();

    record QubitSymbol(String name, QasmAst.QubitType type, SourceSpan span) implements Symbol {
    }

    enum VariableKind {
        MUTABLE,
        CONST,
        INPUT,
        OUTPUT,
        PARAMETER
    }

    record VariableSymbol(String name, QasmAst.Type type, VariableKind kind, SourceSpan span) implements Symbol {
    }

    record AliasSymbol(String name, QasmAst.AliasDeclaration declaration, SourceSpan span) implements Symbol {
    }

    sealed interface GateSymbol extends Symbol permits GateSymbol.Defined, GateSymbol.Builtin {
        int paramCount();

        int qubitCount();

        record Defined(
                String name,
                List<String> params,
                List<String> qubits,
                QasmAst.GateDeclaration declaration,
                SourceSpan span
        ) implements GateSymbol {
            @Override
            public int paramCount() {
                return params.size();
            }

            @Override
            public int qubitCount() {
                return qubits.size();
            }
        }

        record Builtin(String name, int paramCount, int qubitCount, SourceSpan span) implements GateSymbol {
        }
    }

    sealed interface FunctionSymbol extends Symbol permits FunctionSymbol.Defined, FunctionSymbol.Builtin {
        record Defined(
                String name,
                List<QasmAst.Parameter> parameters,
                Optional<QasmAst.ScalarType> returnType,
                QasmAst.DefDeclaration declaration,
                SourceSpan span
        ) implements FunctionSymbol {
        }

        record Builtin(String name, SourceSpan span) implements FunctionSymbol {
        }
    }

    record GateParamSymbol(String name, SourceSpan span) implements Symbol {
    }

    record GateQubitSymbol(String name, SourceSpan span) implements Symbol {
    }
}
