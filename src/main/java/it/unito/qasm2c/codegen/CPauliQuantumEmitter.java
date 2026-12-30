package it.unito.qasm2c.codegen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import it.unito.qasm2c.ir.QasmIr;

final class CPauliQuantumEmitter {
    private static final String RUNTIME_HEADER = "pauli_runtime.h";
    private static final List<String> RUNTIME_FILES = List.of(
            "pauli_runtime.h",
            "pauli_common.h",
            "pauli_common.c",
            "pauli_tape.h",
            "pauli_tape.c",
            "pauli_gates.h",
            "pauli_gates.c",
            "pauli_state.h",
            "pauli_state.c",
            "pauli_propagation.h",
            "pauli_propagation.c",
            "pauli_measure.h",
            "pauli_measure.c",
            "pauli_shots.h",
            "pauli_shots.c"
    );

    private final CCodeWriter writer;
    private final CNameTable names;
    private final CIncludes includes;

    private boolean hasQubits = false;

    CPauliQuantumEmitter(CCodeWriter writer, CNameTable names, CIncludes includes) {
        this.writer = writer;
        this.names = names;
        this.includes = includes;
    }

    void emitPreamble(int qubitCount) {
        if (qubitCount == 0) return;
        hasQubits = true;

        writer.writeLine("#include \"" + RUNTIME_HEADER + "\"");
        writer.writeLine();
    }

    void emitQubitAllocations(List<QasmIr.QubitAllocation> allocations) {
        if (allocations.isEmpty()) return;

        for (var allocation : allocations) {
            var variable = allocation.variable();
            var declaration = CTypes.formatDeclaration(variable.type(), names.nameOf(variable));
            switch (variable.type()) {
                case QasmIr.Qubit _ -> writer.writeLine("const " + declaration + " = " + allocation.baseIndex() + ";");
                case QasmIr.QubitRegister(var size) -> {
                    writer.write("const " + declaration + " = {");
                    for (var i = 0; i < size; i++) {
                        if (i > 0) writer.write(", ");
                        writer.write(Integer.toString(allocation.baseIndex() + i));
                    }
                    writer.writeLine("};");
                }
                default -> throw new IllegalStateException("Unexpected qubit variable type: " + variable.type());
            }
        }
    }

    void emitStateInit(int qubitCount) {
        if (qubitCount == 0) return;

        writer.writeLine("pauli_tape_init(" + qubitCount + ");");
    }

    void emitStateCleanup() {
        if (!hasQubits) return;

        writer.writeLine("pauli_tape_free();");
    }

    void emitGateDeclaration(QasmIr.GateDeclaration declaration, CExpressionEmitter expressions) {
        names.enterLocalScope();
        try {
            var parameters = declaration.parameters();
            var qubits = declaration.qubits();
            var parameterNames = new ArrayList<String>(parameters.size());
            for (var parameter : parameters) {
                parameterNames.add(names.nameOf(parameter));
            }
            var qubitNames = new ArrayList<String>(qubits.size());
            for (var qubit : qubits) {
                qubitNames.add(names.nameOf(qubit));
            }

            writer.write("static void " + names.nameOf(declaration) + "(");
            if (parameters.isEmpty() && qubits.isEmpty()) {
                writer.write("void");
            } else {
                var first = true;
                for (var i = 0; i < parameters.size(); i++) {
                    if (!first) writer.write(", ");
                    writer.write(CTypes.toCType(parameters.get(i).type()) + " " + parameterNames.get(i));
                    first = false;
                }
                for (var i = 0; i < qubits.size(); i++) {
                    if (!first) writer.write(", ");
                    writer.write(CTypes.toCType(qubits.get(i).type()) + " " + qubitNames.get(i));
                    first = false;
                }
            }
            writer.writeLine(") {");

            writer.indent();
            for (var statement : declaration.body()) {
                switch (statement) {
                    case QasmIr.Statement.GateCall gateCall -> emitGateCall(gateCall, expressions);
                    case QasmIr.Statement.Barrier _ -> {
                    }
                    default -> throw new QasmCodegenException(
                            "Unsupported statement in gate body: " + statement.getClass().getSimpleName()
                    );
                }
            }
            writer.dedent();
            writer.writeLine("}");
            writer.writeLine();
        } finally {
            names.exitLocalScope();
        }
    }

    void emitGateCall(QasmIr.Statement.GateCall gateCall, CExpressionEmitter expressions) {
        var broadcastSize = findBroadcastSize(gateCall.operands());
        String broadcastIndexVar = null;
        if (broadcastSize > 0) {
            includes.require(CIncludes.StandardHeader.STDDEF);
            broadcastIndexVar = names.allocateName("i");
            writer.writeLine("for (size_t " + broadcastIndexVar + " = 0; " + broadcastIndexVar + " < " + broadcastSize + "; " + broadcastIndexVar + "++) {");
            writer.indent();
        }

        var inverted = false;
        for (var modifier : gateCall.modifiers()) {
            switch (modifier) {
                case QasmIr.GateModifier.Inverse _ -> inverted = !inverted;
                case QasmIr.GateModifier.Power _ ->
                        throw new QasmCodegenException("Gate modifier 'pow' is not supported");
                case QasmIr.GateModifier.Control _, QasmIr.GateModifier.NegativeControl _ -> {
                }
            }
        }

        if (inverted) {
            writer.writeLine("inv_begin();");
        }

        var operands = gateCall.operands();
        var controlOperandIndex = 0;
        var controlCount = 0;
        for (var modifier : gateCall.modifiers()) {
            switch (modifier) {
                case QasmIr.GateModifier.Control(var count) -> {
                    for (var i = 0; i < count; i++) {
                        writer.write("ctrl_begin(");
                        emitQubitOperand(operands.get(controlOperandIndex++), broadcastIndexVar, expressions);
                        writer.writeLine(");");
                        controlCount++;
                    }
                }
                case QasmIr.GateModifier.NegativeControl(var count) -> {
                    for (var i = 0; i < count; i++) {
                        writer.write("negctrl_begin(");
                        emitQubitOperand(operands.get(controlOperandIndex++), broadcastIndexVar, expressions);
                        writer.writeLine(");");
                        controlCount++;
                    }
                }
                case QasmIr.GateModifier.Inverse _ -> {
                }
                case QasmIr.GateModifier.Power _ ->
                        throw new QasmCodegenException("Gate modifier 'pow' is not supported");
            }
        }

        emitDirectCall(gateCall, controlOperandIndex, broadcastIndexVar, expressions);

        for (var i = 0; i < controlCount; i++) {
            writer.writeLine("ctrl_end();");
        }
        if (inverted) {
            writer.writeLine("inv_end();");
        }

        if (broadcastSize > 0) {
            writer.dedent();
            writer.writeLine("}");
        }
    }

    private void emitDirectCall(
            QasmIr.Statement.GateCall gateCall,
            int targetStartIndex,
            String broadcastIndexVar,
            CExpressionEmitter expressions
    ) {
        var arguments = gateCall.arguments();
        var operands = gateCall.operands();
        switch (gateCall.gate()) {
            case QasmIr.BuiltinGate.U -> {
                writer.write("U(");
                for (var argument : arguments) {
                    expressions.emit(argument);
                    writer.write(", ");
                }
                emitQubitOperand(operands.get(targetStartIndex), broadcastIndexVar, expressions);
                writer.writeLine(");");
            }
            case QasmIr.BuiltinGate.GLOBAL_PHASE -> {
                writer.write("gphase(");
                expressions.emit(arguments.getFirst());
                writer.writeLine(");");
            }
            case QasmIr.GateDeclaration declaration -> {
                writer.write(names.nameOf(declaration) + "(");
                var first = true;
                for (var argument : arguments) {
                    if (!first) writer.write(", ");
                    expressions.emit(argument);
                    first = false;
                }
                for (var i = targetStartIndex; i < operands.size(); i++) {
                    if (!first) writer.write(", ");
                    emitQubitOperand(operands.get(i), broadcastIndexVar, expressions);
                    first = false;
                }
                writer.writeLine(");");
            }
        }
    }

    private void emitQubitOperand(
            QasmIr.Expression operand,
            String broadcastIndexVar,
            CExpressionEmitter expressions
    ) {
        if (operand.type() instanceof QasmIr.QubitRegister) {
            var needsParens = operand instanceof QasmIr.Expression.Unary
                    || operand instanceof QasmIr.Expression.Binary
                    || operand instanceof QasmIr.Expression.Cast;
            if (needsParens) {
                writer.write("(");
            }
            expressions.emit(operand);
            if (needsParens) {
                writer.write(")");
            }
            writer.write("[" + broadcastIndexVar + "]");
            return;
        }
        expressions.emit(operand);
    }

    private static int findBroadcastSize(List<QasmIr.Expression> operands) {
        for (var operand : operands) {
            if (operand.type() instanceof QasmIr.QubitRegister(var size)) {
                return size;
            }
        }
        return 0;
    }

    void emitReset(QasmIr.Statement.Reset reset, CExpressionEmitter expressions) {
        var target = reset.target();
        if (target.type() instanceof QasmIr.QubitRegister(var size)) {
            includes.require(CIncludes.StandardHeader.STDDEF);
            var indexVar = names.allocateName("i");
            writer.writeLine("for (size_t " + indexVar + " = 0; " + indexVar + " < " + size + "; " + indexVar + "++) {");
            writer.indent();
            writer.write("reset(");
            emitQubitOperand(target, indexVar, expressions);
            writer.writeLine(");");
            writer.dedent();
            writer.writeLine("}");
            return;
        }
        writer.write("reset(");
        expressions.emit(target);
        writer.writeLine(");");
    }

    void emitBarrier(QasmIr.Statement.Barrier barrier) {
    }

    void emitMeasure(QasmIr.Expression.Measure measure, CExpressionEmitter expressions) {
        if (measure.type() instanceof QasmIr.BitRegister) {
            throw new QasmCodegenException("Register measure is only supported as a statement or assignment target");
        }
        writer.write("measure(");
        expressions.emit(measure.target());
        writer.write(")");
    }

    void emitMeasureQubit(QasmIr.Expression target, String indexVar, CExpressionEmitter expressions) {
        writer.write("measure(");
        emitQubitOperand(target, indexVar, expressions);
        writer.write(")");
    }

    void emitMeasureRegister(
            QasmIr.Expression target,
            String targetName,
            int size,
            CExpressionEmitter expressions
    ) {
        writer.write("measure_register(");
        expressions.emit(target);
        writer.writeLine(", " + targetName + ", " + size + ");");
    }

    static void copyRuntime(Path targetDirectory) throws IOException {
        Objects.requireNonNull(targetDirectory, "targetDirectory must not be null");
        Files.createDirectories(targetDirectory);
        for (var fileName : RUNTIME_FILES) {
            var resource = "/runtime/" + fileName;
            try (var stream = CPauliQuantumEmitter.class.getResourceAsStream(resource)) {
                if (stream == null) {
                    throw new IllegalStateException("Missing runtime resource: " + resource);
                }
                Files.copy(stream, targetDirectory.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
