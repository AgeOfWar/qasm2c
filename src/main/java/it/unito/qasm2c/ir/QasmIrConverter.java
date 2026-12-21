package it.unito.qasm2c.ir;

import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.semantic.AnalyzedQasmProgram;
import it.unito.qasm2c.semantic.ConstValue;
import it.unito.qasm2c.semantic.SemanticType;
import it.unito.qasm2c.semantic.Symbol;
import it.unito.qasm2c.semantic.SymbolTable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class QasmIrConverter {
    public QasmIrConverter() {
    }

    public QasmIr.Program convert(AnalyzedQasmProgram analyzed) {
        Objects.requireNonNull(analyzed, "analyzed must not be null");
        return new Converter(analyzed).convertProgram();
    }

    private static final class Converter {
        private final AnalyzedQasmProgram analyzed;
        private final Map<Symbol, QasmIr.Variable> variables = new IdentityHashMap<>();
        private final Map<Symbol, QasmIr.Expression> aliases = new IdentityHashMap<>();
        private final Map<Symbol, QasmIr.GateDeclaration> declaredGates = new IdentityHashMap<>();
        private final Map<Symbol, QasmIr.FunctionDeclaration> declaredFunctions = new IdentityHashMap<>();
        private final List<QasmIr.QubitAllocation> qubitAllocations = new ArrayList<>();
        private final List<QasmIr.Variable> inputs = new ArrayList<>();
        private final List<QasmIr.Variable> outputs = new ArrayList<>();
        private final List<QasmIr.GateDeclaration> gates = new ArrayList<>();
        private final List<QasmIr.FunctionDeclaration> functions = new ArrayList<>();
        private Map<String, QasmIr.Variable> gateParamsByName;
        private Map<String, QasmIr.Variable> gateQubitsByName;
        private int nextQubitIndex = 0;

        private Converter(AnalyzedQasmProgram analyzed) {
            this.analyzed = analyzed;
        }

        private QasmIr.Program convertProgram() {
            var statements = new ArrayList<QasmIr.Statement>();
            for (var statement : analyzed.program().statements()) {
                convertStatement(statement, statements);
            }
            return new QasmIr.Program(qubitAllocations, inputs, outputs, gates, functions, statements);
        }

        private List<QasmIr.Statement> convertBody(QasmAst.Statement statement) {
            var out = new ArrayList<QasmIr.Statement>();
            convertStatement(statement, out);
            return out;
        }

        private void convertStatement(QasmAst.Statement rawStatement, List<QasmIr.Statement> out) {
            var statement = unwrapAnnotations(rawStatement);
            switch (statement) {
                case QasmAst.Pragma _, QasmAst.Nop _ -> {
                }
                case QasmAst.Block(var innerStatements, _) -> {
                    for (var inner : innerStatements) {
                        convertStatement(inner, out);
                    }
                }
                case QasmAst.QuantumDeclaration decl -> {
                    var symbol = requireSymbol(decl);
                    var type = convertType(requireSymbolType(symbol), false);
                    var variable = registerVariable(symbol, decl.name(), type);
                    var allocation = new QasmIr.QubitAllocation(variable, nextQubitIndex);
                    qubitAllocations.add(allocation);
                    nextQubitIndex += allocation.size();
                }
                case QasmAst.IoDeclaration decl -> {
                    var symbol = requireSymbol(decl);
                    var type = convertType(requireSymbolType(symbol), decl.type() instanceof QasmAst.ArrayReferenceType);
                    var variable = registerVariable(symbol, decl.name(), type);
                    if (decl.direction() == QasmAst.IoDirection.INPUT) {
                        inputs.add(variable);
                    } else {
                        outputs.add(variable);
                    }
                }
                case QasmAst.ClassicalDeclaration decl -> {
                    var initializer = decl.initializer().map(this::convertExpression);
                    var symbol = requireSymbol(decl);
                    var type = convertType(requireSymbolType(symbol), decl.type() instanceof QasmAst.ArrayReferenceType);
                    var variable = registerVariable(symbol, decl.name(), type);
                    out.add(new QasmIr.Statement.VariableDeclaration(variable, initializer));
                }
                case QasmAst.ConstDeclaration decl -> {
                    var initializer = convertExpression(decl.initializer());
                    var symbol = requireSymbol(decl);
                    var type = convertType(requireSymbolType(symbol), false);
                    var variable = registerVariable(symbol, decl.name(), type);
                    out.add(new QasmIr.Statement.ConstantDeclaration(variable, initializer));
                }
                case QasmAst.AliasDeclaration decl -> {
                    if (decl.values().size() != 1) {
                        throw new UnsupportedOperationException("Alias concatenation '++' is not supported");
                    }
                    var value = convertExpression(decl.values().getFirst());
                    aliases.put(requireSymbol(decl), value);
                }
                case QasmAst.GateDeclaration decl -> convertGateDeclaration(decl);
                case QasmAst.DefDeclaration decl -> convertDefDeclaration(decl);
                case QasmAst.GateCall gateCall -> {
                    var symbol = requireSymbol(gateCall);
                    var gate = resolveGate(symbol);
                    var modifiers = convertGateModifiers(gateCall.modifiers());
                    var arguments = convertExpressions(gateCall.arguments());
                    var operands = convertGateOperands(gateCall.operands());
                    out.add(new QasmIr.Statement.GateCall(gate, modifiers, arguments, operands));
                }
                case QasmAst.GphaseCall gphaseCall -> {
                    var modifiers = convertGateModifiers(gphaseCall.modifiers());
                    var arguments = convertExpressions(gphaseCall.arguments());
                    var operands = convertGateOperands(gphaseCall.operands());
                    out.add(new QasmIr.Statement.GateCall(QasmIr.BuiltinGate.GLOBAL_PHASE, modifiers, arguments, operands));
                }
                case QasmAst.Reset reset -> out.add(new QasmIr.Statement.Reset(convertGateOperand(reset.operand())));
                case QasmAst.Barrier barrier -> out.add(new QasmIr.Statement.Barrier(convertGateOperands(barrier.operands())));
                case QasmAst.IfStatement ifStatement -> {
                    var condition = convertExpression(ifStatement.condition());
                    var thenBranch = convertBody(ifStatement.thenBranch());
                    var elseBranch = ifStatement.elseBranch().map(this::convertBody).orElse(List.of());
                    out.add(new QasmIr.Statement.If(condition, thenBranch, elseBranch));
                }
                case QasmAst.WhileStatement whileStatement -> {
                    var condition = convertExpression(whileStatement.condition());
                    var body = convertBody(whileStatement.body());
                    out.add(new QasmIr.Statement.While(condition, body));
                }
                case QasmAst.SwitchStatement switchStatement -> convertSwitch(switchStatement, out);
                case QasmAst.ForStatement forStatement -> convertFor(forStatement, out);
                case QasmAst.BreakStatement _ -> out.add(new QasmIr.Statement.Break());
                case QasmAst.ContinueStatement _ -> out.add(new QasmIr.Statement.Continue());
                case QasmAst.EndStatement _ -> out.add(new QasmIr.Statement.End());
                case QasmAst.ReturnStatement returnStatement ->
                        out.add(new QasmIr.Statement.Return(returnStatement.value().map(this::convertExpression)));
                case QasmAst.Assignment assignment -> convertAssignment(assignment, out);
                case QasmAst.ExpressionStatement expressionStatement -> convertExpressionStatement(expressionStatement, out);
                case QasmAst.AnnotatedStatement _ -> throw new IllegalStateException("AnnotatedStatement should be unwrapped");
                case QasmAst.Include _, QasmAst.DefcalGrammar _, QasmAst.ExternDeclaration _,
                     QasmAst.CalStatement _, QasmAst.DefcalStatement _, QasmAst.Delay _, QasmAst.BoxStatement _ ->
                        throw new IllegalStateException("Unsupported statement passed semantic analysis: " + statement.getClass().getSimpleName());
            }
        }

        private void convertGateDeclaration(QasmAst.GateDeclaration decl) {
            var parameters = new ArrayList<QasmIr.Variable>(decl.params().size());
            var paramsMap = new LinkedHashMap<String, QasmIr.Variable>(decl.params().size());
            for (var paramName : decl.params()) {
                var paramVar = new QasmIr.Variable(paramName, QasmIr.ScalarType.FLOAT);
                parameters.add(paramVar);
                paramsMap.put(paramName, paramVar);
            }

            var qubits = new ArrayList<QasmIr.Variable>(decl.qubits().size());
            var qubitsMap = new LinkedHashMap<String, QasmIr.Variable>(decl.qubits().size());
            for (var qubitName : decl.qubits()) {
                var qubitVar = new QasmIr.Variable(qubitName, new QasmIr.Qubit());
                qubits.add(qubitVar);
                qubitsMap.put(qubitName, qubitVar);
            }

            var savedParams = gateParamsByName;
            var savedQubits = gateQubitsByName;
            gateParamsByName = paramsMap;
            gateQubitsByName = qubitsMap;
            List<QasmIr.Statement> body;
            try {
                body = convertBody(decl.body());
            } finally {
                gateParamsByName = savedParams;
                gateQubitsByName = savedQubits;
            }

            var gateSymbol = requireSymbol(decl);
            var irGate = new QasmIr.GateDeclaration(decl.name(), parameters, qubits, body);
            declaredGates.put(gateSymbol, irGate);
            gates.add(irGate);
        }

        private void convertDefDeclaration(QasmAst.DefDeclaration decl) {
            var fnSymbol = requireSymbol(decl);
            var parameters = new ArrayList<QasmIr.Variable>(decl.parameters().size());
            for (var param : decl.parameters()) {
                var paramSymbol = requireSymbol(param);
                var paramType = convertType(requireSymbolType(paramSymbol), param.type() instanceof QasmAst.ArrayReferenceType);
                parameters.add(registerVariable(paramSymbol, param.name(), paramType));
            }

            QasmIr.ReturnType returnType = decl.returnType().isPresent()
                    ? convertElementType(requireSymbolType(fnSymbol))
                    : new QasmIr.Void();
            var body = convertBody(decl.body());
            var irFunction = new QasmIr.FunctionDeclaration(decl.name(), parameters, returnType, body);
            declaredFunctions.put(fnSymbol, irFunction);
            functions.add(irFunction);
        }

        private void convertSwitch(QasmAst.SwitchStatement switchStatement, List<QasmIr.Statement> out) {
            var target = convertExpression(switchStatement.target());
            var cases = new ArrayList<QasmIr.SwitchCase>();
            var defaultBranch = List.<QasmIr.Statement>of();
            for (var switchCase : switchStatement.cases()) {
                switch (switchCase) {
                    case QasmAst.SwitchCase.Case(var valueExprs, var body, _) -> {
                        var labels = new ArrayList<BigInteger>(valueExprs.size());
                        for (var valueExpr : valueExprs) {
                            labels.add(requireConstInt(valueExpr, "switch case label"));
                        }
                        cases.add(new QasmIr.SwitchCase(labels, convertBody(body)));
                    }
                    case QasmAst.SwitchCase.Default(var body, _) -> defaultBranch = convertBody(body);
                }
            }
            out.add(new QasmIr.Statement.Switch(target, cases, defaultBranch));
        }

        private void convertFor(QasmAst.ForStatement forStatement, List<QasmIr.Statement> out) {
            var loopSymbol = requireSymbol(forStatement);
            var loopVarType = convertType(requireSymbolType(loopSymbol), false);

            switch (forStatement.iterable()) {
                case QasmAst.ForIterable.Range(var range, _) -> convertForRange(forStatement, loopSymbol, loopVarType, range, out);
                case QasmAst.ForIterable.Set(var elements, _) -> convertForSet(forStatement, loopSymbol, loopVarType, elements, out);
                case QasmAst.ForIterable.Expr(var expr, _) -> convertForExpr(forStatement, loopSymbol, loopVarType, expr, out);
            }
        }

        private void convertForRange(
                QasmAst.ForStatement forStatement,
                Symbol loopSymbol,
                QasmIr.Type loopVarType,
                QasmAst.RangeExpression range,
                List<QasmIr.Statement> out
        ) {
            var startExpr = ensureSignedInt(convertExpression(range.start().orElseThrow()));
            var endExpr = ensureSignedInt(convertExpression(range.end().orElseThrow()));
            var stepExpr = range.step()
                    .map(expr -> ensureSignedInt(convertExpression(expr)))
                    .orElse(new QasmIr.Expression.IntLiteral(BigInteger.ONE, QasmIr.ScalarType.INT));

            var endOperand = hoistIfNotSimple(endExpr, "$end", out);
            var stepOperand = hoistIfNotSimple(stepExpr, "$step", out);

            var cursorVar = new QasmIr.Variable("$cursor", QasmIr.ScalarType.INT);
            out.add(new QasmIr.Statement.VariableDeclaration(cursorVar, Optional.of(startExpr)));
            var cursorRef = new QasmIr.Expression.VariableReference(cursorVar);

            var constantStep = range.step().flatMap(this::tryGetConstInt);
            QasmIr.Expression condition;
            if (range.step().isEmpty() || (constantStep.isPresent() && constantStep.get().signum() > 0)) {
                condition = binary(QasmIr.BinaryOperation.LE, cursorRef, endOperand, QasmIr.ScalarType.BOOL);
            } else if (constantStep.isPresent() && constantStep.get().signum() < 0) {
                condition = binary(QasmIr.BinaryOperation.GE, cursorRef, endOperand, QasmIr.ScalarType.BOOL);
            } else {
                var zero = new QasmIr.Expression.IntLiteral(BigInteger.ZERO, QasmIr.ScalarType.INT);
                var positive = binary(
                        QasmIr.BinaryOperation.LOGICAL_AND,
                        binary(QasmIr.BinaryOperation.GT, stepOperand, zero, QasmIr.ScalarType.BOOL),
                        binary(QasmIr.BinaryOperation.LE, cursorRef, endOperand, QasmIr.ScalarType.BOOL),
                        QasmIr.ScalarType.BOOL
                );
                var negative = binary(
                        QasmIr.BinaryOperation.LOGICAL_AND,
                        binary(QasmIr.BinaryOperation.LT, stepOperand, zero, QasmIr.ScalarType.BOOL),
                        binary(QasmIr.BinaryOperation.GE, cursorRef, endOperand, QasmIr.ScalarType.BOOL),
                        QasmIr.ScalarType.BOOL
                );
                condition = binary(QasmIr.BinaryOperation.LOGICAL_OR, positive, negative, QasmIr.ScalarType.BOOL);
            }

            var loopVar = registerVariable(loopSymbol, forStatement.variableName(), loopVarType);
            var loopVarInit = loopVarType == QasmIr.ScalarType.INT
                    ? cursorRef
                    : new QasmIr.Expression.Cast(loopVarType, cursorRef);
            var stepUpdate = new QasmIr.Statement.Assignment(
                    new QasmIr.IndexedVariable(cursorVar, List.of()),
                    binary(QasmIr.BinaryOperation.ADD, cursorRef, stepOperand, QasmIr.ScalarType.INT)
            );
            var body = buildForLoopBody(loopVar, loopVarInit, forStatement.body(), stepUpdate);
            out.add(new QasmIr.Statement.While(condition, body));
        }

        private void convertForSet(
                QasmAst.ForStatement forStatement,
                Symbol loopSymbol,
                QasmIr.Type loopVarType,
                List<QasmAst.Expression> elements,
                List<QasmIr.Statement> out
        ) {
            var irElements = convertExpressions(elements);
            if (irElements.isEmpty()) {
                return;
            }
            var arrayType = new QasmIr.Array(asElementType(loopVarType), List.of(irElements.size()));
            var setVar = new QasmIr.Variable("$set", arrayType);
            out.add(new QasmIr.Statement.VariableDeclaration(
                    setVar,
                    Optional.of(new QasmIr.Expression.ArrayLiteral(irElements, arrayType))
            ));

            var lengthExpr = new QasmIr.Expression.IntLiteral(BigInteger.valueOf(irElements.size()), QasmIr.ScalarType.INT);
            emitIndexedForLoop(
                    loopSymbol,
                    forStatement.variableName(),
                    loopVarType,
                    new QasmIr.Expression.VariableReference(setVar),
                    lengthExpr,
                    loopVarType,
                    forStatement.body(),
                    out
            );
        }

        private void convertForExpr(
                QasmAst.ForStatement forStatement,
                Symbol loopSymbol,
                QasmIr.Type loopVarType,
                QasmAst.Expression iterableExpr,
                List<QasmIr.Statement> out
        ) {
            var irIterable = convertExpression(iterableExpr);
            QasmIr.Expression iterableRef;
            if (irIterable instanceof QasmIr.Expression.VariableReference ref) {
                iterableRef = ref;
            } else {
                var tempVar = new QasmIr.Variable("$iterable", irIterable.type());
                out.add(new QasmIr.Statement.VariableDeclaration(tempVar, Optional.of(irIterable)));
                iterableRef = new QasmIr.Expression.VariableReference(tempVar);
            }

            QasmIr.Expression lengthExpr;
            QasmIr.Type elementType;
            switch (iterableRef.type()) {
                case QasmIr.BitRegister(var size) -> {
                    lengthExpr = new QasmIr.Expression.IntLiteral(BigInteger.valueOf(size), QasmIr.ScalarType.INT);
                    elementType = QasmIr.ScalarType.BIT;
                }
                case QasmIr.Array(var elemType, var dimensions) -> {
                    lengthExpr = new QasmIr.Expression.IntLiteral(BigInteger.valueOf(dimensions.getFirst()), QasmIr.ScalarType.INT);
                    elementType = elemType;
                }
                case QasmIr.ArrayReference(var elemType, var dimensions, _, _) -> {
                    lengthExpr = !dimensions.isEmpty()
                            ? new QasmIr.Expression.IntLiteral(BigInteger.valueOf(dimensions.getFirst()), QasmIr.ScalarType.INT)
                            : new QasmIr.Expression.Cast(
                                    QasmIr.ScalarType.INT,
                                    new QasmIr.Expression.FunctionCall(
                                            QasmIr.BuiltinFunction.SIZEOF,
                                            List.of(iterableRef),
                                            QasmIr.ScalarType.UINT
                                    )
                            );
                    elementType = elemType;
                }
                default -> throw new IllegalStateException("Unexpected for-loop iterable type: " + iterableRef.type());
            }

            emitIndexedForLoop(
                    loopSymbol,
                    forStatement.variableName(),
                    loopVarType,
                    iterableRef,
                    lengthExpr,
                    elementType,
                    forStatement.body(),
                    out
            );
        }

        private void emitIndexedForLoop(
                Symbol loopSymbol,
                String loopVarName,
                QasmIr.Type loopVarType,
                QasmIr.Expression iterableRef,
                QasmIr.Expression lengthExpr,
                QasmIr.Type elementType,
                QasmAst.Statement astBody,
                List<QasmIr.Statement> out
        ) {
            var indexVar = new QasmIr.Variable("$index", QasmIr.ScalarType.INT);
            out.add(new QasmIr.Statement.VariableDeclaration(
                    indexVar,
                    Optional.of(new QasmIr.Expression.IntLiteral(BigInteger.ZERO, QasmIr.ScalarType.INT))
            ));
            var indexRef = new QasmIr.Expression.VariableReference(indexVar);
            var condition = binary(QasmIr.BinaryOperation.LT, indexRef, lengthExpr, QasmIr.ScalarType.BOOL);
            var elementAccess = new QasmIr.Expression.Index(
                    iterableRef,
                    new QasmIr.IndexOperator.Items(List.of(new QasmIr.IndexElement.Single(indexRef))),
                    elementType
            );

            var loopVar = registerVariable(loopSymbol, loopVarName, loopVarType);
            var stepUpdate = new QasmIr.Statement.Assignment(
                    new QasmIr.IndexedVariable(indexVar, List.of()),
                    binary(
                            QasmIr.BinaryOperation.ADD,
                            indexRef,
                            new QasmIr.Expression.IntLiteral(BigInteger.ONE, QasmIr.ScalarType.INT),
                            QasmIr.ScalarType.INT
                    )
            );
            var body = buildForLoopBody(loopVar, elementAccess, astBody, stepUpdate);
            out.add(new QasmIr.Statement.While(condition, body));
        }

        private List<QasmIr.Statement> buildForLoopBody(
                QasmIr.Variable loopVar,
                QasmIr.Expression loopVarInit,
                QasmAst.Statement astBody,
                QasmIr.Statement stepUpdate
        ) {
            var body = new ArrayList<QasmIr.Statement>();
            body.add(new QasmIr.Statement.VariableDeclaration(loopVar, Optional.of(loopVarInit)));
            body.addAll(rewriteContinues(convertBody(astBody), stepUpdate));
            body.add(stepUpdate);
            return body;
        }

        private static List<QasmIr.Statement> rewriteContinues(
                List<QasmIr.Statement> statements,
                QasmIr.Statement stepUpdate
        ) {
            var rewritten = new ArrayList<QasmIr.Statement>(statements.size());
            for (var statement : statements) {
                switch (statement) {
                    case QasmIr.Statement.Continue _ -> {
                        rewritten.add(stepUpdate);
                        rewritten.add(statement);
                    }
                    case QasmIr.Statement.If(var condition, var thenBranch, var elseBranch) ->
                            rewritten.add(new QasmIr.Statement.If(
                                    condition,
                                    rewriteContinues(thenBranch, stepUpdate),
                                    rewriteContinues(elseBranch, stepUpdate)
                            ));
                    case QasmIr.Statement.Switch(var target, var cases, var defaultBranch) -> {
                        var rewrittenCases = new ArrayList<QasmIr.SwitchCase>(cases.size());
                        for (var switchCase : cases) {
                            rewrittenCases.add(new QasmIr.SwitchCase(
                                    switchCase.values(),
                                    rewriteContinues(switchCase.body(), stepUpdate)
                            ));
                        }
                        rewritten.add(new QasmIr.Statement.Switch(
                                target,
                                rewrittenCases,
                                rewriteContinues(defaultBranch, stepUpdate)
                        ));
                    }
                    default -> rewritten.add(statement);
                }
            }
            return rewritten;
        }

        private void convertAssignment(QasmAst.Assignment assignment, List<QasmIr.Statement> out) {
            var target = assignment.target();
            var symbol = requireSymbol(target);
            var value = convertExpression(assignment.value());

            QasmIr.Variable targetVar;
            var baseIndices = new ArrayList<QasmIr.IndexOperator>();
            QasmIr.Expression lhs;
            if (symbol instanceof Symbol.AliasSymbol) {
                lhs = requireAlias(symbol);
                var baseTarget = toIndexedVariable(lhs);
                targetVar = baseTarget.variable();
                baseIndices.addAll(baseTarget.indices());
            } else {
                targetVar = resolveValueVariable(symbol);
                lhs = new QasmIr.Expression.VariableReference(targetVar);
            }

            if (assignment.operator() == QasmAst.AssignmentOperator.ASSIGN) {
                baseIndices.addAll(convertIndexOperators(target.indices()));
                out.add(new QasmIr.Statement.Assignment(new QasmIr.IndexedVariable(targetVar, baseIndices), value));
                return;
            }

            for (var astIndex : target.indices()) {
                var irIndex = convertAndHoistIndexOperator(astIndex, out);
                baseIndices.add(irIndex);
                lhs = new QasmIr.Expression.Index(lhs, irIndex, computeIndexedType(lhs.type(), astIndex));
            }
            var binaryOp = compoundToBinary(assignment.operator());
            var resultType = computeBinaryResultType(binaryOp, lhs.type(), value.type());
            var rhs = new QasmIr.Expression.Binary(binaryOp, lhs, value, resultType);
            out.add(new QasmIr.Statement.Assignment(new QasmIr.IndexedVariable(targetVar, baseIndices), rhs));
        }

        private QasmIr.Expression requireAlias(Symbol symbol) {
            var alias = aliases.get(symbol);
            if (alias == null) {
                throw new IllegalStateException("Missing alias definition for symbol '" + symbol.name() + "'");
            }
            return alias;
        }

        private static QasmIr.IndexedVariable toIndexedVariable(QasmIr.Expression expression) {
            var indices = new ArrayList<QasmIr.IndexOperator>();
            var current = expression;
            while (current instanceof QasmIr.Expression.Index(var target, var indexOp, _)) {
                indices.addFirst(indexOp);
                current = target;
            }
            if (current instanceof QasmIr.Expression.VariableReference(var variable)) {
                return new QasmIr.IndexedVariable(variable, indices);
            }
            throw new IllegalStateException("Expected variable reference at base of alias assignment, got " + current);
        }

        private void convertExpressionStatement(QasmAst.ExpressionStatement statement, List<QasmIr.Statement> out) {
            if (statement.expression() instanceof QasmAst.Expression.QuantumCall quantumCall
                    && requireSymbol(quantumCall) instanceof Symbol.GateSymbol gateSymbol) {
                var gate = resolveGate(gateSymbol);
                var arguments = convertExpressions(quantumCall.arguments());
                var operands = convertGateOperands(quantumCall.operands());
                out.add(new QasmIr.Statement.GateCall(gate, List.of(), arguments, operands));
                return;
            }
            out.add(new QasmIr.Statement.ExpressionStatement(convertExpression(statement.expression())));
        }

        private List<QasmIr.Expression> convertExpressions(List<QasmAst.Expression> expressions) {
            var result = new ArrayList<QasmIr.Expression>(expressions.size());
            for (var expression : expressions) {
                result.add(convertExpression(expression));
            }
            return result;
        }

        private QasmIr.Expression convertExpression(QasmAst.Expression expression) {
            return switch (expression) {
                case QasmAst.Expression.IntLiteral intLiteral -> new QasmIr.Expression.IntLiteral(
                        intLiteral.value(),
                        convertIntLiteralType(requireExpressionType(intLiteral))
                );
                case QasmAst.Expression.FloatLiteral(var value, _) -> new QasmIr.Expression.FloatLiteral(value);
                case QasmAst.Expression.ImaginaryLiteral(var value, _) -> new QasmIr.Expression.ComplexLiteral(0.0, value);
                case QasmAst.Expression.BooleanLiteral(var value, _) -> new QasmIr.Expression.BooleanLiteral(value);
                case QasmAst.Expression.BitstringLiteral(var value, _) -> new QasmIr.Expression.BitstringLiteral(value);
                case QasmAst.Expression.ArrayLiteral arrayLiteral -> {
                    var type = (QasmIr.Array) convertType(requireExpressionType(arrayLiteral), false);
                    yield new QasmIr.Expression.ArrayLiteral(convertExpressions(arrayLiteral.elements()), type);
                }
                case QasmAst.Expression.Identifier identifier -> convertIdentifier(identifier);
                case QasmAst.Expression.Unary unary -> {
                    if (unary.operator() == QasmAst.UnaryOperation.PLUS) {
                        yield convertExpression(unary.operand());
                    }
                    var op = QasmIr.UnaryOperation.valueOf(unary.operator().name());
                    var operand = convertExpression(unary.operand());
                    var type = convertType(requireExpressionType(unary), false);
                    yield new QasmIr.Expression.Unary(op, operand, type);
                }
                case QasmAst.Expression.Binary binary -> {
                    var op = QasmIr.BinaryOperation.valueOf(binary.operator().name());
                    var left = convertExpression(binary.left());
                    var right = convertExpression(binary.right());
                    var type = convertType(requireExpressionType(binary), false);
                    yield new QasmIr.Expression.Binary(op, left, right, type);
                }
                case QasmAst.Expression.Cast cast -> new QasmIr.Expression.Cast(
                        convertType(requireExpressionType(cast), false),
                        convertExpression(cast.operand())
                );
                case QasmAst.Expression.Index index -> new QasmIr.Expression.Index(
                        convertExpression(index.target()),
                        convertIndexOperator(index.index()),
                        convertType(requireExpressionType(index), false)
                );
                case QasmAst.Expression.FunctionCall call -> {
                    var function = resolveFunction(requireSymbol(call));
                    var arguments = convertExpressions(call.arguments());
                    var type = convertType(requireExpressionType(call), false);
                    yield new QasmIr.Expression.FunctionCall(function, arguments, type);
                }
                case QasmAst.Expression.Measure measure -> new QasmIr.Expression.Measure(
                        convertGateOperand(measure.operand()),
                        convertType(requireExpressionType(measure), false)
                );
                case QasmAst.Expression.QuantumCall quantumCall -> {
                    var function = resolveFunction(requireSymbol(quantumCall));
                    var arguments = new ArrayList<QasmIr.Expression>(
                            quantumCall.arguments().size() + quantumCall.operands().size()
                    );
                    arguments.addAll(convertExpressions(quantumCall.arguments()));
                    arguments.addAll(convertGateOperands(quantumCall.operands()));
                    var type = convertType(requireExpressionType(quantumCall), false);
                    yield new QasmIr.Expression.FunctionCall(function, arguments, type);
                }
                case QasmAst.Expression.TimingLiteral _, QasmAst.Expression.HardwareQubit _, QasmAst.Expression.DurationOf _ ->
                        throw new IllegalStateException("Unsupported expression passed semantic analysis: " + expression.getClass().getSimpleName());
            };
        }

        private QasmIr.Expression convertIdentifier(QasmAst.Expression.Identifier identifier) {
            var symbol = requireSymbol(identifier);
            if (symbol instanceof Symbol.AliasSymbol) {
                return requireAlias(symbol);
            }
            if (symbol instanceof Symbol.VariableSymbol variableSymbol
                    && variableSymbol.span().equals(SymbolTable.BUILTIN_SPAN)) {
                return switch (identifier.name()) {
                    case "pi", "\u03C0" -> new QasmIr.Expression.FloatLiteral(Math.PI);
                    case "tau", "\u03C4" -> new QasmIr.Expression.FloatLiteral(2.0 * Math.PI);
                    case "euler", "\u2107" -> new QasmIr.Expression.FloatLiteral(Math.E);
                    default -> throw new IllegalStateException("Unknown builtin constant: " + identifier.name());
                };
            }
            return new QasmIr.Expression.VariableReference(resolveValueVariable(symbol));
        }

        private List<QasmIr.GateModifier> convertGateModifiers(List<QasmAst.GateModifier> modifiers) {
            var result = new ArrayList<QasmIr.GateModifier>(modifiers.size());
            for (var modifier : modifiers) {
                result.add(switch (modifier) {
                    case QasmAst.GateModifier.Inv _ -> new QasmIr.GateModifier.Inverse();
                    case QasmAst.GateModifier.Pow(var exponent, _) ->
                            new QasmIr.GateModifier.Power(convertExpression(exponent));
                    case QasmAst.GateModifier.Ctrl(var count, _) ->
                            new QasmIr.GateModifier.Control(evalControlCount(count));
                    case QasmAst.GateModifier.Negctrl(var count, _) ->
                            new QasmIr.GateModifier.NegativeControl(evalControlCount(count));
                });
            }
            return result;
        }

        private int evalControlCount(Optional<QasmAst.Expression> count) {
            if (count.isEmpty()) {
                return 1;
            }
            return requireConstInt(count.get(), "control modifier count").intValueExact();
        }

        private List<QasmIr.Expression> convertGateOperands(List<QasmAst.GateOperand> operands) {
            var result = new ArrayList<QasmIr.Expression>(operands.size());
            for (var operand : operands) {
                result.add(convertGateOperand(operand));
            }
            return result;
        }

        private QasmIr.Expression convertGateOperand(QasmAst.GateOperand operand) {
            return switch (operand) {
                case QasmAst.GateOperand.Indexed(var identifier, _) -> {
                    var symbol = requireSymbol(identifier);
                    QasmIr.Expression current = symbol instanceof Symbol.AliasSymbol
                            ? requireAlias(symbol)
                            : new QasmIr.Expression.VariableReference(resolveValueVariable(symbol));
                    for (var astIndex : identifier.indices()) {
                        var irIndex = convertIndexOperator(astIndex);
                        current = new QasmIr.Expression.Index(current, irIndex, computeIndexedType(current.type(), astIndex));
                    }
                    yield current;
                }
                case QasmAst.GateOperand.HardwareQubit _ ->
                        throw new IllegalStateException("Hardware qubits are not supported");
            };
        }

        private List<QasmIr.IndexOperator> convertIndexOperators(List<QasmAst.IndexOperator> operators) {
            var result = new ArrayList<QasmIr.IndexOperator>(operators.size());
            for (var operator : operators) {
                result.add(convertIndexOperator(operator));
            }
            return result;
        }

        private QasmIr.IndexOperator convertIndexOperator(QasmAst.IndexOperator operator) {
            return switch (operator) {
                case QasmAst.IndexOperator.Set(var elements, _) ->
                        new QasmIr.IndexOperator.Set(convertExpressions(elements));
                case QasmAst.IndexOperator.Items(var items, _) -> {
                    var irItems = new ArrayList<QasmIr.IndexElement>(items.size());
                    for (var item : items) {
                        irItems.add(switch (item) {
                            case QasmAst.IndexElement.Expr(var expr, _) ->
                                    new QasmIr.IndexElement.Single(convertExpression(expr));
                            case QasmAst.IndexElement.Range(var range, _) ->
                                    new QasmIr.IndexElement.Range(convertRangeExpression(range));
                        });
                    }
                    yield new QasmIr.IndexOperator.Items(irItems);
                }
            };
        }

        private QasmIr.IndexOperator convertAndHoistIndexOperator(
                QasmAst.IndexOperator operator,
                List<QasmIr.Statement> out
        ) {
            return switch (operator) {
                case QasmAst.IndexOperator.Set(var elements, _) -> {
                    var hoisted = new ArrayList<QasmIr.Expression>(elements.size());
                    for (var element : elements) {
                        hoisted.add(hoistIfNotSimple(convertExpression(element), "$index", out));
                    }
                    yield new QasmIr.IndexOperator.Set(hoisted);
                }
                case QasmAst.IndexOperator.Items(var items, _) -> {
                    var irItems = new ArrayList<QasmIr.IndexElement>(items.size());
                    for (var item : items) {
                        irItems.add(switch (item) {
                            case QasmAst.IndexElement.Expr(var expr, _) ->
                                    new QasmIr.IndexElement.Single(hoistIfNotSimple(convertExpression(expr), "$index", out));
                            case QasmAst.IndexElement.Range(var range, _) ->
                                    new QasmIr.IndexElement.Range(new QasmIr.RangeExpression(
                                            range.start().map(expr -> hoistIfNotSimple(convertExpression(expr), "$start", out)),
                                            range.step().map(expr -> hoistIfNotSimple(convertExpression(expr), "$step", out)),
                                            range.end().map(expr -> hoistIfNotSimple(convertExpression(expr), "$end", out))
                                    ));
                        });
                    }
                    yield new QasmIr.IndexOperator.Items(irItems);
                }
            };
        }

        private QasmIr.RangeExpression convertRangeExpression(QasmAst.RangeExpression range) {
            return new QasmIr.RangeExpression(
                    range.start().map(this::convertExpression),
                    range.step().map(this::convertExpression),
                    range.end().map(this::convertExpression)
            );
        }

        private QasmIr.Expression hoistIfNotSimple(
                QasmIr.Expression expression,
                String tempName,
                List<QasmIr.Statement> out
        ) {
            if (isSimpleExpression(expression)) {
                return expression;
            }
            var tempVar = new QasmIr.Variable(tempName, expression.type());
            out.add(new QasmIr.Statement.VariableDeclaration(tempVar, Optional.of(expression)));
            return new QasmIr.Expression.VariableReference(tempVar);
        }

        private static boolean isSimpleExpression(QasmIr.Expression expression) {
            return expression instanceof QasmIr.Expression.IntLiteral
                    || expression instanceof QasmIr.Expression.FloatLiteral
                    || expression instanceof QasmIr.Expression.ComplexLiteral
                    || expression instanceof QasmIr.Expression.BooleanLiteral
                    || expression instanceof QasmIr.Expression.BitstringLiteral
                    || expression instanceof QasmIr.Expression.VariableReference;
        }

        private QasmIr.Type computeIndexedType(QasmIr.Type targetType, QasmAst.IndexOperator operator) {
            return switch (targetType) {
                case QasmIr.QubitRegister(var size) -> indexRegisterType(true, size, operator);
                case QasmIr.BitRegister(var size) -> indexRegisterType(false, size, operator);
                case QasmIr.Array(var elementType, var dimensions) ->
                        indexArrayType(elementType, dimensions, dimensions.size(), false, operator);
                case QasmIr.ArrayReference(var elementType, var dimensions, var rank, var readonly) ->
                        indexArrayType(elementType, dimensions, rank, readonly, operator);
                default -> throw new IllegalStateException("Cannot index type: " + targetType);
            };
        }

        private QasmIr.Type indexRegisterType(boolean isQubit, int registerSize, QasmAst.IndexOperator operator) {
            return switch (operator) {
                case QasmAst.IndexOperator.Set(var elements, _) ->
                        isQubit ? new QasmIr.QubitRegister(elements.size()) : new QasmIr.BitRegister(elements.size());
                case QasmAst.IndexOperator.Items(var items, _) -> switch (items.getFirst()) {
                    case QasmAst.IndexElement.Expr _ -> isQubit ? new QasmIr.Qubit() : QasmIr.ScalarType.BIT;
                    case QasmAst.IndexElement.Range(var range, _) -> {
                        var sliceSize = computeSliceSize(range, registerSize);
                        yield isQubit ? new QasmIr.QubitRegister(sliceSize) : new QasmIr.BitRegister(sliceSize);
                    }
                };
            };
        }

        private QasmIr.Type indexArrayType(
                QasmIr.ElementType elementType,
                List<Integer> dimensions,
                int rank,
                boolean readonly,
                QasmAst.IndexOperator operator
        ) {
            var items = ((QasmAst.IndexOperator.Items) operator).items();
            var hasDimensions = !dimensions.isEmpty();
            var newDimensions = new ArrayList<Integer>();
            var newDimensionsKnown = hasDimensions;
            var newRank = rank;

            for (var i = 0; i < items.size(); i++) {
                var item = items.get(i);
                switch (item) {
                    case QasmAst.IndexElement.Expr _ -> newRank--;
                    case QasmAst.IndexElement.Range(var range, _) -> {
                        if (hasDimensions) {
                            var sliceSize = tryComputeSliceSize(range, dimensions.get(i));
                            if (sliceSize.isPresent()) {
                                newDimensions.add(sliceSize.get());
                            } else {
                                newDimensionsKnown = false;
                            }
                        } else {
                            newDimensionsKnown = false;
                        }
                    }
                }
            }

            if (newRank == 0) {
                return elementType;
            }
            if (hasDimensions && newDimensionsKnown) {
                for (var i = items.size(); i < dimensions.size(); i++) {
                    newDimensions.add(dimensions.get(i));
                }
                return readonly
                        ? new QasmIr.ArrayReference(elementType, newDimensions, newRank, true)
                        : new QasmIr.Array(elementType, newDimensions);
            }
            return new QasmIr.ArrayReference(elementType, List.of(), newRank, readonly);
        }

        private int computeSliceSize(QasmAst.RangeExpression range, int size) {
            return tryComputeSliceSize(range, size)
                    .orElseThrow(() -> new IllegalStateException("Cannot statically determine register slice size"));
        }

        private Optional<Integer> tryComputeSliceSize(QasmAst.RangeExpression range, int dimension) {
            var startConst = range.start().flatMap(this::tryGetConstInt);
            var stepConst = range.step().flatMap(this::tryGetConstInt);
            var endConst = range.end().flatMap(this::tryGetConstInt);
            if ((range.start().isPresent() && startConst.isEmpty())
                    || (range.step().isPresent() && stepConst.isEmpty())
                    || (range.end().isPresent() && endConst.isEmpty())) {
                return Optional.empty();
            }
            var step = stepConst.orElse(BigInteger.ONE).intValueExact();
            var startRaw = startConst.map(BigInteger::intValueExact).orElse(step > 0 ? 0 : dimension - 1);
            var endRaw = endConst.map(BigInteger::intValueExact).orElse(step > 0 ? dimension - 1 : 0);
            var start = startRaw < 0 ? startRaw + dimension : startRaw;
            var end = endRaw < 0 ? endRaw + dimension : endRaw;
            if (step > 0) {
                return Optional.of(end >= start ? (end - start) / step + 1 : 0);
            }
            return Optional.of(start >= end ? (start - end) / (-step) + 1 : 0);
        }

        private static QasmIr.Expression ensureSignedInt(QasmIr.Expression expression) {
            if (expression.type() == QasmIr.ScalarType.INT) {
                return expression;
            }
            return new QasmIr.Expression.Cast(QasmIr.ScalarType.INT, expression);
        }

        private static QasmIr.Expression.Binary binary(
                QasmIr.BinaryOperation operator,
                QasmIr.Expression left,
                QasmIr.Expression right,
                QasmIr.Type type
        ) {
            return new QasmIr.Expression.Binary(operator, left, right, type);
        }

        private static QasmIr.BinaryOperation compoundToBinary(QasmAst.AssignmentOperator operator) {
            return switch (operator) {
                case ADD_ASSIGN -> QasmIr.BinaryOperation.ADD;
                case SUB_ASSIGN -> QasmIr.BinaryOperation.SUB;
                case MUL_ASSIGN -> QasmIr.BinaryOperation.MUL;
                case DIV_ASSIGN -> QasmIr.BinaryOperation.DIV;
                case MOD_ASSIGN -> QasmIr.BinaryOperation.MOD;
                case BIT_AND_ASSIGN -> QasmIr.BinaryOperation.BIT_AND;
                case BIT_OR_ASSIGN -> QasmIr.BinaryOperation.BIT_OR;
                case BIT_XOR_ASSIGN -> QasmIr.BinaryOperation.BIT_XOR;
                case SHL_ASSIGN -> QasmIr.BinaryOperation.SHL;
                case SHR_ASSIGN -> QasmIr.BinaryOperation.SHR;
                case POW_ASSIGN -> QasmIr.BinaryOperation.POW;
                case ASSIGN -> throw new IllegalStateException("ASSIGN is not a compound assignment");
            };
        }

        private static QasmIr.Type computeBinaryResultType(
                QasmIr.BinaryOperation operator,
                QasmIr.Type left,
                QasmIr.Type right
        ) {
            return switch (operator) {
                case ADD, SUB, MUL, DIV, MOD, POW -> {
                    if (left == QasmIr.ScalarType.COMPLEX || right == QasmIr.ScalarType.COMPLEX) {
                        yield QasmIr.ScalarType.COMPLEX;
                    }
                    if (left == QasmIr.ScalarType.FLOAT || right == QasmIr.ScalarType.FLOAT) {
                        yield QasmIr.ScalarType.FLOAT;
                    }
                    if (left == QasmIr.ScalarType.INT || right == QasmIr.ScalarType.INT) {
                        yield QasmIr.ScalarType.INT;
                    }
                    yield QasmIr.ScalarType.UINT;
                }
                case SHL, SHR -> left;
                case BIT_AND, BIT_XOR, BIT_OR -> {
                    if (left == QasmIr.ScalarType.BOOL && right == QasmIr.ScalarType.BOOL) {
                        yield QasmIr.ScalarType.BOOL;
                    }
                    if (left == QasmIr.ScalarType.BIT && right == QasmIr.ScalarType.BIT) {
                        yield QasmIr.ScalarType.BIT;
                    }
                    if (left instanceof QasmIr.BitRegister && right instanceof QasmIr.BitRegister) {
                        yield left;
                    }
                    if (left == QasmIr.ScalarType.INT || right == QasmIr.ScalarType.INT) {
                        yield QasmIr.ScalarType.INT;
                    }
                    yield QasmIr.ScalarType.UINT;
                }
                case LT, LE, GT, GE, EQ, NEQ, LOGICAL_AND, LOGICAL_OR -> QasmIr.ScalarType.BOOL;
            };
        }

        private static QasmAst.Statement unwrapAnnotations(QasmAst.Statement statement) {
            var current = statement;
            while (current instanceof QasmAst.AnnotatedStatement annotated) {
                current = annotated.statement();
            }
            return current;
        }

        private QasmIr.Variable registerVariable(Symbol symbol, String name, QasmIr.Type type) {
            var variable = new QasmIr.Variable(name, type);
            variables.put(symbol, variable);
            return variable;
        }

        private QasmIr.Variable resolveValueVariable(Symbol symbol) {
            if (symbol instanceof Symbol.GateParamSymbol) {
                var variable = gateParamsByName != null ? gateParamsByName.get(symbol.name()) : null;
                if (variable != null) {
                    return variable;
                }
            }
            if (symbol instanceof Symbol.GateQubitSymbol) {
                var variable = gateQubitsByName != null ? gateQubitsByName.get(symbol.name()) : null;
                if (variable != null) {
                    return variable;
                }
            }
            var variable = variables.get(symbol);
            if (variable == null) {
                throw new IllegalStateException("Missing IR variable for symbol '" + symbol.name() + "'");
            }
            return variable;
        }

        private QasmIr.Gate resolveGate(Symbol symbol) {
            return switch (symbol) {
                case Symbol.GateSymbol.Builtin builtin -> QasmIr.BuiltinGate.valueOf(builtin.name());
                case Symbol.GateSymbol.Defined _ -> {
                    var gate = declaredGates.get(symbol);
                    if (gate == null) {
                        throw new IllegalStateException("Missing IR gate for symbol '" + symbol.name() + "'");
                    }
                    yield gate;
                }
                default -> throw new IllegalStateException("Expected gate symbol, got " + symbol);
            };
        }

        private QasmIr.Function resolveFunction(Symbol symbol) {
            return switch (symbol) {
                case Symbol.FunctionSymbol.Builtin builtin ->
                        QasmIr.BuiltinFunction.valueOf(builtin.name().toUpperCase(Locale.ROOT));
                case Symbol.FunctionSymbol.Defined _ -> {
                    var function = declaredFunctions.get(symbol);
                    if (function == null) {
                        throw new IllegalStateException("Missing IR function for symbol '" + symbol.name() + "'");
                    }
                    yield function;
                }
                default -> throw new IllegalStateException("Expected function symbol, got " + symbol);
            };
        }

        private Optional<BigInteger> tryGetConstInt(QasmAst.Expression expression) {
            var value = analyzed.constants().expressionValues().get(expression);
            if (value instanceof ConstValue.IntVal(var intVal)) {
                return Optional.of(intVal);
            }
            return Optional.empty();
        }

        private BigInteger requireConstInt(QasmAst.Expression expression, String context) {
            return tryGetConstInt(expression)
                    .orElseThrow(() -> new IllegalStateException("Expected compile-time integer constant for " + context));
        }

        private Symbol requireSymbol(Object node) {
            var symbol = analyzed.symbols().resolvedSymbols().get(node);
            if (symbol == null) {
                throw new IllegalStateException("Missing resolved symbol for " + node.getClass().getSimpleName());
            }
            return symbol;
        }

        private SemanticType requireSymbolType(Symbol symbol) {
            var type = analyzed.types().symbolTypes().get(symbol);
            if (type == null) {
                throw new IllegalStateException("Missing semantic type for symbol '" + symbol.name() + "'");
            }
            return type;
        }

        private SemanticType requireExpressionType(QasmAst.Expression expression) {
            var type = analyzed.types().expressionTypes().get(expression);
            if (type == null) {
                throw new IllegalStateException("Missing semantic type for expression " + expression.getClass().getSimpleName());
            }
            return type;
        }

        private static QasmIr.ScalarType convertIntLiteralType(SemanticType semanticType) {
            return switch (semanticType) {
                case SemanticType.Uint _ -> QasmIr.ScalarType.UINT;
                default -> QasmIr.ScalarType.INT;
            };
        }

        private QasmIr.Type convertType(SemanticType semanticType, boolean isArrayReference) {
            return switch (semanticType) {
                case SemanticType.Bool _ -> QasmIr.ScalarType.BOOL;
                case SemanticType.Bit(var size) -> size.isPresent()
                        ? new QasmIr.BitRegister(size.getAsInt())
                        : QasmIr.ScalarType.BIT;
                case SemanticType.Int _ -> QasmIr.ScalarType.INT;
                case SemanticType.Uint _ -> QasmIr.ScalarType.UINT;
                case SemanticType.Float _, SemanticType.Angle _ -> QasmIr.ScalarType.FLOAT;
                case SemanticType.Complex _ -> QasmIr.ScalarType.COMPLEX;
                case SemanticType.Qubit(var size) -> size.isPresent()
                        ? new QasmIr.QubitRegister(size.getAsInt())
                        : new QasmIr.Qubit();
                case SemanticType.Array(var elementType, var dimensions, var rank, var readonly) -> {
                    var irElementType = convertElementType(elementType);
                    yield isArrayReference || dimensions.isEmpty() || readonly
                            ? new QasmIr.ArrayReference(irElementType, dimensions, rank, readonly)
                            : new QasmIr.Array(irElementType, dimensions);
                }
                case SemanticType.Void _ -> new QasmIr.Void();
            };
        }

        private QasmIr.ElementType convertElementType(SemanticType semanticType) {
            return asElementType(convertType(semanticType, false));
        }

        private static QasmIr.ElementType asElementType(QasmIr.Type type) {
            return switch (type) {
                case QasmIr.ElementType elementType -> elementType;
                case QasmIr.Type other -> throw new IllegalStateException("Expected element type, got " + other);
            };
        }
    }
}
