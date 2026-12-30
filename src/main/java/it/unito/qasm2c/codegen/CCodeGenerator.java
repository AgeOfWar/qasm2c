package it.unito.qasm2c.codegen;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import it.unito.qasm2c.ir.QasmIr;

public final class CCodeGenerator {
    public CCodeGenerator() {
    }

    public static void copyRuntime(Path targetDirectory) throws IOException {
        CPauliQuantumEmitter.copyRuntime(targetDirectory);
    }

    public void generate(QasmIr.Program program, Writer output) {
        Objects.requireNonNull(program, "program must not be null");
        Objects.requireNonNull(output, "output must not be null");

        var writer = new CCodeWriter(output);
        var bodyBuffer = new StringWriter();
        var bodyWriter = new CCodeWriter(bodyBuffer);
        var names = new CNameTable();
        var includes = new CIncludes();
        var quantum = new CPauliQuantumEmitter(bodyWriter, names, includes);
        var expressions = new CExpressionEmitter(bodyWriter, names, quantum, includes);
        var statements = new CStatementEmitter(bodyWriter, names, expressions, quantum, includes);

        var qubitCount = 0;
        for (var allocation : program.qubitAllocations()) {
            qubitCount += allocation.size();
        }

        var globalConstants = new ArrayList<QasmIr.Statement.ConstantDeclaration>();
        var mainStatements = new ArrayList<QasmIr.Statement>();
        for (var statement : program.statements()) {
            if (statement instanceof QasmIr.Statement.ConstantDeclaration constantDeclaration) {
                globalConstants.add(constantDeclaration);
            } else {
                mainStatements.add(statement);
            }
        }

        for (var constantDeclaration : globalConstants) {
            names.nameOf(constantDeclaration.variable());
        }
        for (var declaration : program.gates()) {
            names.nameOf(declaration);
        }
        for (var function : program.functions()) {
            names.nameOf(function);
        }

        quantum.emitPreamble(qubitCount);

        var deferredConstants = emitGlobalConstants(globalConstants, bodyWriter, names, expressions, includes);

        for (var declaration : program.gates()) {
            quantum.emitGateDeclaration(declaration, expressions);
        }

        for (var function : program.functions()) {
            emitFunction(function, bodyWriter, names, statements, includes);
        }

        var inputs = program.inputs();
        var outputs = program.outputs();
        if (qubitCount > 0) {
            var circuitName = names.allocateName("circuit");
            var inputNames = emitCircuitFunction(
                    circuitName,
                    inputs,
                    program.qubitAllocations(),
                    outputs,
                    mainStatements,
                    bodyWriter,
                    names,
                    quantum,
                    statements,
                    includes
            );

            names.enterLocalScope();
            try {
                bodyWriter.writeLine("int main(int argc, char **argv) {");
                bodyWriter.indent();

                includes.require(CIncludes.StandardHeader.STDDEF);
                var shotsVar = names.allocateName("shots");
                while (inputNames.contains(shotsVar)) {
                    shotsVar = names.allocateName("shots");
                }
                var shotVar = names.allocateName("shot");
                while (inputNames.contains(shotVar)) {
                    shotVar = names.allocateName("shot");
                }

                var usageArgs = buildUsageArgs(inputs);
                bodyWriter.writeLine(
                        "size_t " + shotsVar + " = parse_args(&argc, argv, "
                                + inputs.size() + ", \"" + usageArgs + "\");"
                );
                emitInputParsers(inputs, bodyWriter, names, includes);
                emitDeferredConstants(deferredConstants, bodyWriter, names, expressions, includes);

                bodyWriter.writeLine();
                bodyWriter.writeLine("for (size_t " + shotVar + " = 0; " + shotVar + " < " + shotsVar + "; ++" + shotVar + ") {");
                bodyWriter.indent();
                quantum.emitStateInit(qubitCount);
                bodyWriter.writeLine(circuitName + "(" + String.join(", ", inputNames) + ");");
                quantum.emitStateCleanup();
                bodyWriter.dedent();
                bodyWriter.writeLine("}");

                bodyWriter.writeLine();
                bodyWriter.writeLine("print_output();");
                bodyWriter.writeLine("return 0;");
                bodyWriter.dedent();
                bodyWriter.writeLine("}");
                bodyWriter.writeLine();
            } finally {
                names.exitLocalScope();
            }
        } else {
            names.enterLocalScope();
            try {
                if (inputs.isEmpty()) {
                    bodyWriter.writeLine("int main(void) {");
                } else {
                    bodyWriter.writeLine("int main(int argc, char **argv) {");
                }
                bodyWriter.indent();

                var hasPreviousSection = false;
                var hasDeclarations = !inputs.isEmpty()
                        || !program.qubitAllocations().isEmpty()
                        || !outputs.isEmpty()
                        || !deferredConstants.isEmpty();
                if (hasDeclarations) {
                    emitInputs(inputs, bodyWriter, names, includes);
                    quantum.emitQubitAllocations(program.qubitAllocations());
                    emitOutputDeclarations(outputs, bodyWriter, names, includes);
                    emitDeferredConstants(deferredConstants, bodyWriter, names, expressions, includes);
                    hasPreviousSection = true;
                }

                if (!mainStatements.isEmpty()) {
                    if (hasPreviousSection) {
                        bodyWriter.writeLine();
                    }
                    for (var statement : mainStatements) {
                        statements.emit(statement);
                    }
                    hasPreviousSection = true;
                }

                if (hasPreviousSection) {
                    bodyWriter.writeLine();
                }
                emitOutputs(outputs, false, bodyWriter, names, includes);
                bodyWriter.writeLine("return 0;");
                bodyWriter.dedent();
                bodyWriter.writeLine("}");
                bodyWriter.writeLine();
            } finally {
                names.exitLocalScope();
            }
        }

        includes.emitTo(writer);

        if (qubitCount == 0 && (expressions.usesPi() || expressions.usesTau() || expressions.usesEuler())) {
            if (expressions.usesPi()) {
                writer.writeLine("#define PI 3.14159265358979323846");
            }
            if (expressions.usesTau()) {
                writer.writeLine("#define TAU 6.28318530717958647692");
            }
            if (expressions.usesEuler()) {
                writer.writeLine("#define EULER 2.71828182845904523536");
            }
            writer.writeLine();
        }

        writer.write(bodyBuffer.toString());
    }

    private static List<QasmIr.Statement.ConstantDeclaration> emitGlobalConstants(
            List<QasmIr.Statement.ConstantDeclaration> globalConstants,
            CCodeWriter writer,
            CNameTable names,
            CExpressionEmitter expressions,
            CIncludes includes
    ) {
        var deferred = new ArrayList<QasmIr.Statement.ConstantDeclaration>();
        if (globalConstants.isEmpty()) {
            return deferred;
        }
        for (var constantDeclaration : globalConstants) {
            var variable = constantDeclaration.variable();
            var type = variable.type();
            includes.requireForType(type);
            var initializer = constantDeclaration.initializer();
            var declaration = CTypes.formatDeclaration(type, names.nameOf(variable));
            if (type instanceof QasmIr.BitRegister && initializer instanceof QasmIr.Expression.BitstringLiteral) {
                writer.write("static const " + declaration + " = ");
                expressions.emitInitializer(initializer);
                writer.writeLine(";");
            } else {
                writer.writeLine("static " + declaration + ";");
                deferred.add(constantDeclaration);
            }
        }
        writer.writeLine();
        return deferred;
    }

    private static void emitDeferredConstants(
            List<QasmIr.Statement.ConstantDeclaration> deferredConstants,
            CCodeWriter writer,
            CNameTable names,
            CExpressionEmitter expressions,
            CIncludes includes
    ) {
        for (var constantDeclaration : deferredConstants) {
            var variable = constantDeclaration.variable();
            var name = names.nameOf(variable);
            var type = variable.type();
            var initializer = constantDeclaration.initializer();
            if (type instanceof QasmIr.Array || type instanceof QasmIr.BitRegister) {
                includes.require(CIncludes.StandardHeader.STRING);
                writer.write("memcpy(" + name + ", ");
                expressions.emit(initializer);
                writer.writeLine(", sizeof(" + name + "));");
            } else {
                writer.write(name + " = ");
                expressions.emit(initializer);
                writer.writeLine(";");
            }
        }
    }

    private static List<String> emitCircuitFunction(
            String circuitName,
            List<QasmIr.Variable> inputs,
            List<QasmIr.QubitAllocation> qubitAllocations,
            List<QasmIr.Variable> outputs,
            List<QasmIr.Statement> mainStatements,
            CCodeWriter writer,
            CNameTable names,
            CPauliQuantumEmitter quantum,
            CStatementEmitter statements,
            CIncludes includes
    ) {
        var inputNames = new ArrayList<String>(inputs.size());
        names.enterLocalScope();
        try {
            writer.write("static void " + circuitName + "(");
            if (inputs.isEmpty()) {
                writer.write("void");
            } else {
                for (var i = 0; i < inputs.size(); i++) {
                    var input = inputs.get(i);
                    includes.requireForType(input.type());
                    var inputName = names.nameOf(input);
                    inputNames.add(inputName);
                    writer.write(CTypes.toCType(input.type()) + " " + inputName);
                    if (i < inputs.size() - 1) {
                        writer.write(", ");
                    }
                }
            }
            writer.writeLine(") {");
            writer.indent();

            quantum.emitQubitAllocations(qubitAllocations);
            emitOutputDeclarations(outputs, writer, names, includes);

            if (!mainStatements.isEmpty()) {
                writer.writeLine();
                for (var statement : mainStatements) {
                    statements.emit(statement);
                }
            }

            if (!outputs.isEmpty()) {
                writer.writeLine();
                emitQuantumOutputs(outputs, writer, names, includes);
            }

            writer.dedent();
            writer.writeLine("}");
            writer.writeLine();
        } finally {
            names.exitLocalScope();
        }
        return inputNames;
    }

    private static String buildUsageArgs(List<QasmIr.Variable> inputs) {
        var sb = new StringBuilder();
        for (var i = 0; i < inputs.size(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append('<').append(escapeCString(inputs.get(i).name())).append('>');
        }
        return sb.toString();
    }

    private static void emitQuantumOutputs(
            List<QasmIr.Variable> outputs,
            CCodeWriter writer,
            CNameTable names,
            CIncludes includes
    ) {
        for (var output : outputs) {
            var label = escapeCString(output.name());
            var name = names.nameOf(output);
            switch (output.type()) {
                case QasmIr.BitRegister(var size) ->
                        writer.writeLine("output_bits(\"" + label + "\", " + name + ", " + size + ");");
                case QasmIr.ScalarType.BIT ->
                        writer.writeLine("output_bit(\"" + label + "\", " + name + ");");
                case QasmIr.ScalarType.BOOL ->
                        writer.writeLine("output_bool(\"" + label + "\", " + name + ");");
                case QasmIr.ScalarType.INT ->
                        writer.writeLine("output_int(\"" + label + "\", " + name + ");");
                case QasmIr.ScalarType.UINT ->
                        writer.writeLine("output_uint(\"" + label + "\", " + name + ");");
                case QasmIr.ScalarType.FLOAT ->
                        writer.writeLine("output_float(\"" + label + "\", " + name + ");");
                case QasmIr.ScalarType.COMPLEX -> {
                    includes.require(CIncludes.StandardHeader.COMPLEX);
                    writer.writeLine("output_complex(\"" + label + "\", creal(" + name + "), cimag(" + name + "));");
                }
                default -> throw new QasmCodegenException("Unsupported output type: " + output.type());
            }
        }
    }

    private static void emitInputs(List<QasmIr.Variable> inputs, CCodeWriter writer, CNameTable names, CIncludes includes) {
        if (inputs.isEmpty()) {
            return;
        }
        includes.require(CIncludes.StandardHeader.STDIO);
        includes.require(CIncludes.StandardHeader.STDLIB);
        var usage = new StringBuilder("Usage: %s");
        for (var input : inputs) {
            usage.append(" <").append(escapeCString(input.name())).append(">");
        }
        writer.writeLine("if (argc != " + (inputs.size() + 1) + ") {");
        writer.indent();
        writer.writeLine("fprintf(stderr, \"" + usage + "\\n\", argv[0]);");
        writer.writeLine("return EXIT_FAILURE;");
        writer.dedent();
        writer.writeLine("}");

        emitInputParsers(inputs, writer, names, includes);
    }

    private static void emitInputParsers(
            List<QasmIr.Variable> inputs,
            CCodeWriter writer,
            CNameTable names,
            CIncludes includes
    ) {
        for (var i = 0; i < inputs.size(); i++) {
            var input = inputs.get(i);
            var name = names.nameOf(input);
            var arg = "argv[" + (i + 1) + "]";
            includes.requireForType(input.type());
            switch (input.type()) {
                case QasmIr.ScalarType.FLOAT -> {
                    includes.require(CIncludes.StandardHeader.STDLIB);
                    writer.writeLine("const double " + name + " = strtod(" + arg + ", NULL);");
                }
                case QasmIr.ScalarType.INT -> {
                    includes.require(CIncludes.StandardHeader.STDLIB);
                    writer.writeLine("const int64_t " + name + " = strtoll(" + arg + ", NULL, 10);");
                }
                case QasmIr.ScalarType.UINT -> {
                    includes.require(CIncludes.StandardHeader.STDLIB);
                    writer.writeLine("const uint64_t " + name + " = strtoull(" + arg + ", NULL, 10);");
                }
                case QasmIr.ScalarType.BOOL, QasmIr.ScalarType.BIT -> {
                    includes.require(CIncludes.StandardHeader.STRING);
                    writer.writeLine("const bool " + name + " = strcmp(" + arg + ", \"1\") == 0 || strcmp(" + arg + ", \"true\") == 0;");
                }
                case QasmIr.BitRegister(var size) -> {
                    includes.require(CIncludes.StandardHeader.STDDEF);
                    var indexVar = names.allocateName("i");
                    writer.writeLine("bool " + name + "[" + size + "] = {false};");
                    writer.writeLine(
                            "for (size_t " + indexVar + " = 0; " + indexVar + " < " + size
                                    + " && " + arg + "[" + indexVar + "] != '\\0'; " + indexVar + "++) {"
                    );
                    writer.indent();
                    writer.writeLine(name + "[" + indexVar + "] = " + arg + "[" + indexVar + "] == '1';");
                    writer.dedent();
                    writer.writeLine("}");
                }
                default -> throw new QasmCodegenException("Unsupported input type: " + input.type());
            }
        }
    }

    private static void emitOutputDeclarations(List<QasmIr.Variable> outputs, CCodeWriter writer, CNameTable names, CIncludes includes) {
        for (var output : outputs) {
            var type = output.type();
            includes.requireForType(type);
            var name = names.nameOf(output);
            writer.writeLine(CTypes.formatDeclaration(type, name) + " = " + CTypes.zeroInitializer(type) + ";");
        }
    }

    private static void emitOutputs(List<QasmIr.Variable> outputs, boolean hasRuntime, CCodeWriter writer, CNameTable names, CIncludes includes) {
        for (var output : outputs) {
            var label = escapeCString(output.name());
            var name = names.nameOf(output);
            switch (output.type()) {
                case QasmIr.ScalarType.BOOL -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    writer.writeLine("printf(\"" + label + "=%s\\n\", " + name + " ? \"true\" : \"false\");");
                }
                case QasmIr.ScalarType.BIT -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    writer.writeLine("printf(\"" + label + "=%d\\n\", " + name + " ? 1 : 0);");
                }
                case QasmIr.ScalarType.INT -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    writer.writeLine("printf(\"" + label + "=%lld\\n\", (long long)" + name + ");");
                }
                case QasmIr.ScalarType.UINT -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    writer.writeLine("printf(\"" + label + "=%llu\\n\", (unsigned long long)" + name + ");");
                }
                case QasmIr.ScalarType.FLOAT -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    writer.writeLine("printf(\"" + label + "=%.17g\\n\", " + name + ");");
                }
                case QasmIr.ScalarType.COMPLEX -> {
                    includes.require(CIncludes.StandardHeader.STDIO);
                    includes.require(CIncludes.StandardHeader.COMPLEX);
                    writer.writeLine("printf(\"" + label + "=%.17g%+.17gi\\n\", creal(" + name + "), cimag(" + name + "));");
                }
                case QasmIr.BitRegister(var size) -> {
                    if (hasRuntime) {
                        writer.writeLine("print_bits(\"" + label + "\", " + name + ", " + size + ");");
                    } else {
                        includes.require(CIncludes.StandardHeader.STDIO);
                        includes.require(CIncludes.StandardHeader.STDDEF);
                        var indexVar = names.allocateName("i");
                        writer.writeLine("printf(\"" + label + "=\");");
                        writer.writeLine("for (size_t " + indexVar + " = 0; " + indexVar + " < " + size + "; " + indexVar + "++) {");
                        writer.indent();
                        writer.writeLine("putchar(" + name + "[" + indexVar + "] ? '1' : '0');");
                        writer.dedent();
                        writer.writeLine("}");
                        writer.writeLine("putchar('\\n');");
                    }
                }
                default -> throw new QasmCodegenException("Unsupported output type: " + output.type());
            }
        }
    }

    private static String escapeCString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("%", "%%");
    }

    private static void emitFunction(
            QasmIr.FunctionDeclaration declaration,
            CCodeWriter writer,
            CNameTable names,
            CStatementEmitter statements,
            CIncludes includes
    ) {
        names.enterLocalScope();
        try {
            var name = names.nameOf(declaration);
            var parameters = declaration.parameters();
            includes.requireForType(declaration.returnType());
            var returnType = CTypes.toCType(declaration.returnType());

            writer.write("static " + returnType + " " + name + "(");
            if (parameters.isEmpty()) {
                writer.write("void");
            } else {
                for (var i = 0; i < parameters.size(); i++) {
                    var parameter = parameters.get(i);
                    includes.requireForType(parameter.type());
                    var parameterType = CTypes.toCType(parameter.type());
                    writer.write(parameterType + " " + names.nameOf(parameter));
                    if (i < parameters.size() - 1) {
                        writer.write(", ");
                    }
                }
            }
            writer.writeLine(") {");
            writer.indent();
            for (var statement : declaration.body()) {
                statements.emit(statement);
            }
            writer.dedent();
            writer.writeLine("}");
            writer.writeLine();
        } finally {
            names.exitLocalScope();
        }
    }
}
