package it.unito.qasm2c.codegen;

import it.unito.qasm2c.ir.QasmIr;

final class CStatementEmitter {
    private final CCodeWriter writer;
    private final CNameTable names;
    private final CExpressionEmitter expressions;
    private final CPauliQuantumEmitter quantum;
    private final CIncludes includes;

    CStatementEmitter(
            CCodeWriter writer,
            CNameTable names,
            CExpressionEmitter expressions,
            CPauliQuantumEmitter quantum,
            CIncludes includes
    ) {
        this.writer = writer;
        this.names = names;
        this.expressions = expressions;
        this.quantum = quantum;
        this.includes = includes;
    }

    void emit(QasmIr.Statement statement) {
        switch (statement) {
            case QasmIr.Statement.VariableDeclaration variableDeclaration -> emit(variableDeclaration);
            case QasmIr.Statement.ConstantDeclaration constantDeclaration -> emit(constantDeclaration);
            case QasmIr.Statement.Assignment assignment -> emit(assignment);
            case QasmIr.Statement.ExpressionStatement expressionStatement -> emit(expressionStatement);
            case QasmIr.Statement.GateCall gateCall -> emit(gateCall);
            case QasmIr.Statement.Reset reset -> emit(reset);
            case QasmIr.Statement.Barrier barrier -> emit(barrier);
            case QasmIr.Statement.If ifStatement -> emit(ifStatement);
            case QasmIr.Statement.While whileStatement -> emit(whileStatement);
            case QasmIr.Statement.Switch switchStatement -> emit(switchStatement);
            case QasmIr.Statement.Break breakStatement -> emit(breakStatement);
            case QasmIr.Statement.Continue continueStatement -> emit(continueStatement);
            case QasmIr.Statement.End endStatement -> emit(endStatement);
            case QasmIr.Statement.Return returnStatement -> emit(returnStatement);
        }
    }

    private void emit(QasmIr.Statement.VariableDeclaration variableDeclaration) {
        var variable = variableDeclaration.variable();
        var name = names.nameOf(variable);
        var type = variable.type();
        includes.requireForType(type);
        var declaration = CTypes.formatDeclaration(type, name);
        if (variableDeclaration.initializer().isEmpty()) {
            writer.writeLine(declaration + " = " + CTypes.zeroInitializer(type) + ";");
            return;
        }
        var initializer = variableDeclaration.initializer().get();
        if (type instanceof QasmIr.BitRegister && initializer instanceof QasmIr.Expression.Measure measure) {
            writer.writeLine(declaration + ";");
            emitRegisterMeasure(measure, name);
            return;
        }
        var isAggregate = type instanceof QasmIr.Array || type instanceof QasmIr.BitRegister;
        var isBraceInitializer = initializer instanceof QasmIr.Expression.ArrayLiteral
                || initializer instanceof QasmIr.Expression.BitstringLiteral;
        if (isAggregate && !isBraceInitializer) {
            includes.require(CIncludes.StandardHeader.STRING);
            writer.writeLine(declaration + ";");
            writer.write("memcpy(" + name + ", ");
            expressions.emit(initializer);
            writer.writeLine(", sizeof(" + name + "));");
        } else {
            writer.write(declaration + " = ");
            expressions.emitInitializer(initializer);
            writer.writeLine(";");
        }
    }

    private void emit(QasmIr.Statement.ConstantDeclaration constantDeclaration) {
        var variable = constantDeclaration.variable();
        includes.requireForType(variable.type());
        var declaration = CTypes.formatDeclaration(variable.type(), names.nameOf(variable));
        writer.write("const " + declaration + " = ");
        expressions.emitInitializer(constantDeclaration.initializer());
        writer.writeLine(";");
    }

    private void emit(QasmIr.Statement.Assignment assignment) {
        var target = assignment.target();
        var variable = target.variable();
        var name = names.nameOf(variable);
        var indices = target.indices();
        var value = assignment.value();

        if (indices.isEmpty()) {
            if (variable.type() instanceof QasmIr.BitRegister && value instanceof QasmIr.Expression.Measure measure) {
                emitRegisterMeasure(measure, name);
            } else if (variable.type() instanceof QasmIr.Array || variable.type() instanceof QasmIr.BitRegister) {
                includes.require(CIncludes.StandardHeader.STRING);
                writer.write("memcpy(" + name + ", ");
                expressions.emit(value);
                writer.writeLine(", sizeof(" + name + "));");
            } else {
                writer.write(name + " = ");
                expressions.emit(value);
                writer.writeLine(";");
            }
            return;
        }

        var expectedIndexCount = switch (variable.type()) {
            case QasmIr.BitRegister _ -> 1;
            case QasmIr.Array(var elementType, var dimensions) ->
                    dimensions.size() + (elementType instanceof QasmIr.BitRegister ? 1 : 0);
            default -> throw new QasmCodegenException("Unsupported indexed assignment target: " + variable.type());
        };

        var singleIndices = CExpressionEmitter.extractSingleIndices(indices, "Slice/set assignment is not supported");
        if (singleIndices.size() != expectedIndexCount) {
            throw new QasmCodegenException("Partial assignment is not supported");
        }

        writer.write(name);
        for (var index : singleIndices) {
            writer.write("[");
            expressions.emit(index);
            writer.write("]");
        }
        writer.write(" = ");
        expressions.emit(value);
        writer.writeLine(";");
    }

    private void emit(QasmIr.Statement.ExpressionStatement expressionStatement) {
        if (expressionStatement.expression() instanceof QasmIr.Expression.Measure measure
                && measure.type() instanceof QasmIr.BitRegister) {
            emitRegisterMeasure(measure, null);
            return;
        }
        expressions.emit(expressionStatement.expression());
        writer.writeLine(";");
    }

    private void emitRegisterMeasure(QasmIr.Expression.Measure measure, String targetName) {
        var size = ((QasmIr.BitRegister) measure.type()).size();
        if (targetName != null) {
            quantum.emitMeasureRegister(measure.target(), targetName, size, expressions);
            return;
        }
        includes.require(CIncludes.StandardHeader.STDDEF);
        var indexVar = names.allocateName("i");
        writer.writeLine("for (size_t " + indexVar + " = 0; " + indexVar + " < " + size + "; " + indexVar + "++) {");
        writer.indent();
        quantum.emitMeasureQubit(measure.target(), indexVar, expressions);
        writer.writeLine(";");
        writer.dedent();
        writer.writeLine("}");
    }

    private void emit(QasmIr.Statement.GateCall gateCall) {
        quantum.emitGateCall(gateCall, expressions);
    }

    private void emit(QasmIr.Statement.Reset reset) {
        quantum.emitReset(reset, expressions);
    }

    private void emit(QasmIr.Statement.Barrier barrier) {
        quantum.emitBarrier(barrier);
    }

    private void emit(QasmIr.Statement.If ifStatement) {
        writer.write("if (");
        expressions.emit(ifStatement.condition());
        writer.writeLine(") {");
        writer.indent();
        for (var statement : ifStatement.thenBranch()) {
            emit(statement);
        }
        writer.dedent();
        if (!ifStatement.elseBranch().isEmpty()) {
            writer.writeLine("} else {");
            writer.indent();
            for (var statement : ifStatement.elseBranch()) {
                emit(statement);
            }
            writer.dedent();
        }
        writer.writeLine("}");
    }

    private void emit(QasmIr.Statement.While whileStatement) {
        writer.write("while (");
        expressions.emit(whileStatement.condition());
        writer.writeLine(") {");
        writer.indent();
        for (var statement : whileStatement.body()) {
            emit(statement);
        }
        writer.dedent();
        writer.writeLine("}");
    }

    private void emit(QasmIr.Statement.Switch switchStatement) {
        writer.write("switch (");
        expressions.emit(switchStatement.target());
        writer.writeLine(") {");
        writer.indent();
        for (var switchCase : switchStatement.cases()) {
            for (var value : switchCase.values()) {
                writer.writeLine("case " + CExpressionEmitter.formatIntLiteral(value, QasmIr.ScalarType.INT, includes) + ":");
            }
            writer.writeLine("{");
            writer.indent();
            for (var statement : switchCase.body()) {
                emit(statement);
            }
            writer.writeLine("break;");
            writer.dedent();
            writer.writeLine("}");
        }
        if (!switchStatement.defaultBranch().isEmpty()) {
            writer.writeLine("default:");
            writer.writeLine("{");
            writer.indent();
            for (var statement : switchStatement.defaultBranch()) {
                emit(statement);
            }
            writer.writeLine("break;");
            writer.dedent();
            writer.writeLine("}");
        }
        writer.dedent();
        writer.writeLine("}");
    }

    private void emit(QasmIr.Statement.Break breakStatement) {
        writer.writeLine("break;");
    }

    private void emit(QasmIr.Statement.Continue continueStatement) {
        writer.writeLine("continue;");
    }

    private void emit(QasmIr.Statement.End endStatement) {
        includes.require(CIncludes.StandardHeader.STDLIB);
        quantum.emitStateCleanup();
        writer.writeLine("exit(0);");
    }

    private void emit(QasmIr.Statement.Return returnStatement) {
        if (returnStatement.value().isPresent()) {
            writer.write("return ");
            expressions.emit(returnStatement.value().get());
            writer.writeLine(";");
        } else {
            writer.writeLine("return;");
        }
    }
}
