package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.parser.QasmAstWalker;
import it.unito.qasm2c.semantic.Symbol.*;
import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

public final class TypeChecker {
    private static final int MAX_ARRAY_RANK = 7;

    public TypeChecker() {
    }

    public TypeCheckResult check(Program program, SymbolResolution symbols, ConstEvaluation constants) {
        Objects.requireNonNull(program, "program must not be null");
        Objects.requireNonNull(symbols, "symbols must not be null");
        Objects.requireNonNull(constants, "constants must not be null");
        var walker = new CheckWalker(symbols.resolvedSymbols(), constants.expressionValues());
        walker.walk(program);
        return new TypeCheckResult(walker.expressionTypes, walker.symbolTypes);
    }

    private static final class CheckWalker implements QasmAstWalker {
        private final Map<Object, Symbol> resolvedSymbols;
        private final Map<Expression, ConstValue> constValues;
        private final IdentityHashMap<Expression, SemanticType> expressionTypes = new IdentityHashMap<>();
        private final IdentityHashMap<Symbol, SemanticType> symbolTypes = new IdentityHashMap<>();

        private Optional<SemanticType> currentReturnType = Optional.empty();

        private CheckWalker(Map<Object, Symbol> resolvedSymbols, Map<Expression, ConstValue> constValues) {
            this.resolvedSymbols = resolvedSymbols;
            this.constValues = constValues;
        }

        @Override
        public void visit(QuantumDeclaration decl) {
            var sym = requireSymbol(decl, decl.span());
            symbolTypes.put(sym, resolveType(decl.type()));
        }

        @Override
        public void visit(ClassicalDeclaration decl) {
            var sym = requireSymbol(decl, decl.span());
            var declaredType = resolveType(decl.type());
            symbolTypes.put(sym, declaredType);

            if (decl.initializer().isEmpty()) {
                return;
            }
            var init = decl.initializer().get();
            if (init instanceof Expression.ArrayLiteral arrayLiteral) {
                validateArrayLiteral(arrayLiteral, declaredType);
                return;
            }
            var initType = checkExpr(init);
            if (!isAssignable(declaredType, initType)) {
                throw new QasmSemanticException(
                        "Cannot initialize '" + decl.name() + "' of type " + describeType(declaredType)
                                + " with value of type " + describeType(initType),
                        init.span()
                );
            }
        }

        @Override
        public void visit(ConstDeclaration decl) {
            var sym = requireSymbol(decl, decl.span());
            var declaredType = resolveType(decl.type());
            symbolTypes.put(sym, declaredType);

            var init = decl.initializer();
            var initType = checkExpr(init);
            if (!isAssignable(declaredType, initType)) {
                throw new QasmSemanticException(
                        "Cannot initialize constant '" + decl.name() + "' of type " + describeType(declaredType)
                                + " with value of type " + describeType(initType),
                        init.span()
                );
            }
            if (constValueOf(init).isEmpty()) {
                throw new QasmSemanticException(
                        "Initializer of constant '" + decl.name() + "' must be a compile-time constant expression",
                        init.span()
                );
            }
        }

        @Override
        public void visit(IoDeclaration decl) {
            var sym = requireSymbol(decl, decl.span());
            symbolTypes.put(sym, resolveType(decl.type()));
        }

        @Override
        public void visit(AliasDeclaration decl) {
            var sym = requireSymbol(decl, decl.span());
            Boolean isQubitAlias = null;
            var knownTotalSize = true;
            var totalSize = 0;

            for (var expr : decl.values()) {
                var valueType = checkExpr(expr);
                boolean elementIsQubit;
                OptionalInt elementSize;
                switch (valueType) {
                    case SemanticType.Qubit(var size) -> {
                        elementIsQubit = true;
                        elementSize = size;
                    }
                    case SemanticType.Bit(var size) -> {
                        elementIsQubit = false;
                        elementSize = size;
                    }
                    default -> throw new QasmSemanticException(
                            "Alias element must have qubit or bit type, found " + describeType(valueType),
                            expr.span()
                    );
                }

                if (isQubitAlias == null) {
                    isQubitAlias = elementIsQubit;
                } else if (isQubitAlias != elementIsQubit) {
                    throw new QasmSemanticException(
                            "Cannot mix qubit and bit references in alias '" + decl.name() + "'",
                            expr.span()
                    );
                }

                if (elementSize.isPresent()) {
                    totalSize += elementSize.getAsInt();
                } else if (!isRangeSlice(expr)) {
                    totalSize += 1;
                } else {
                    knownTotalSize = false;
                }
            }

            OptionalInt resultSize;
            if (!knownTotalSize) {
                resultSize = OptionalInt.empty();
            } else if (decl.values().size() == 1 && !isRegisterSized(decl.values().getFirst(), expressionTypes.get(decl.values().getFirst()))) {
                resultSize = OptionalInt.empty();
            } else {
                resultSize = OptionalInt.of(totalSize);
            }
            var aliasType = Boolean.TRUE.equals(isQubitAlias)
                    ? new SemanticType.Qubit(resultSize)
                    : new SemanticType.Bit(resultSize);
            symbolTypes.put(sym, aliasType);
        }

        @Override
        public void visit(GateDeclaration decl) {
            walk(decl.body());
        }

        @Override
        public void visit(DefDeclaration decl) {
            var fnSym = requireSymbol(decl, decl.span());
            for (var param : decl.parameters()) {
                var paramSym = requireSymbol(param, param.span());
                symbolTypes.put(paramSym, resolveType(param.type()));
            }
            var retType = decl.returnType().isPresent()
                    ? resolveType(decl.returnType().get())
                    : new SemanticType.Void();
            symbolTypes.put(fnSym, retType);

            var savedReturnType = currentReturnType;
            currentReturnType = decl.returnType().isPresent() ? Optional.of(retType) : Optional.empty();
            try {
                walk(decl.body());
            } finally {
                currentReturnType = savedReturnType;
            }
        }

        @Override
        public void visit(GateCall gateCall) {
            var sym = requireSymbol(gateCall, gateCall.span());
            if (!(sym instanceof GateSymbol gate)) {
                throw new QasmSemanticException("'" + gateCall.name() + "' is not a gate", gateCall.span());
            }

            if (gateCall.arguments().size() != gate.paramCount()) {
                throw new QasmSemanticException(
                        "Gate '" + gateCall.name() + "' expects " + gate.paramCount()
                                + " parameter(s), got " + gateCall.arguments().size(),
                        gateCall.span()
                );
            }
            for (var arg : gateCall.arguments()) {
                var argType = checkExpr(arg);
                if (!isNumericOrAngle(argType)) {
                    throw new QasmSemanticException(
                            "Gate parameter must be numeric or angle, found " + describeType(argType),
                            arg.span()
                    );
                }
            }

            var controlCount = checkGateModifiers(gateCall.modifiers());
            var expectedOperands = gate.qubitCount() + controlCount;
            if (gateCall.operands().size() != expectedOperands) {
                throw new QasmSemanticException(
                        "Gate '" + gateCall.name() + "' expects " + expectedOperands
                                + " operand(s), got " + gateCall.operands().size(),
                        gateCall.span()
                );
            }
            checkQubitOperandsBroadcast(gateCall.operands());
        }

        @Override
        public void visit(GphaseCall gphaseCall) {
            if (gphaseCall.arguments().size() != 1) {
                throw new QasmSemanticException(
                        "'gphase' expects 1 parameter, got " + gphaseCall.arguments().size(),
                        gphaseCall.span()
                );
            }
            var arg = gphaseCall.arguments().getFirst();
            var argType = checkExpr(arg);
            if (!isNumericOrAngle(argType)) {
                throw new QasmSemanticException(
                        "'gphase' parameter must be numeric or angle, found " + describeType(argType),
                        arg.span()
                );
            }

            var controlCount = checkGateModifiers(gphaseCall.modifiers());
            if (gphaseCall.operands().size() != controlCount) {
                throw new QasmSemanticException(
                        "'gphase' expects " + controlCount
                                + " operand(s), got " + gphaseCall.operands().size(),
                        gphaseCall.span()
                );
            }
            checkQubitOperandsBroadcast(gphaseCall.operands());
        }

        @Override
        public void visit(Reset reset) {
            checkQubitOperand(reset.operand());
        }

        @Override
        public void visit(Barrier barrier) {
            for (var operand : barrier.operands()) {
                checkQubitOperand(operand);
            }
        }

        @Override
        public void visit(Nop nop) {
            for (var operand : nop.operands()) {
                checkQubitOperand(operand);
            }
        }

        @Override
        public void visit(IfStatement ifStatement) {
            checkCondition(ifStatement.condition());
            walk(ifStatement.thenBranch());
            ifStatement.elseBranch().ifPresent(this::walk);
        }

        @Override
        public void visit(WhileStatement whileStatement) {
            checkCondition(whileStatement.condition());
            walk(whileStatement.body());
        }

        @Override
        public void visit(ForStatement forStatement) {
            var sym = requireSymbol(forStatement, forStatement.span());
            var loopVarType = resolveType(forStatement.variableType());
            symbolTypes.put(sym, loopVarType);

            switch (forStatement.iterable()) {
                case ForIterable.Range rangeItem -> {
                    if (!isIntegerType(loopVarType)) {
                        throw new QasmSemanticException(
                                "Range loop variable must have integer type, found " + describeType(loopVarType),
                                forStatement.variableType().span()
                        );
                    }
                    checkRangeBounds(rangeItem.range(), true);
                }
                case ForIterable.Set set -> {
                    for (var el : set.elements()) {
                        var elType = checkExpr(el);
                        if (!isAssignable(loopVarType, elType)) {
                            throw new QasmSemanticException(
                                    "Set element of type " + describeType(elType)
                                            + " is not assignable to loop variable of type " + describeType(loopVarType),
                                    el.span()
                            );
                        }
                    }
                }
                case ForIterable.Expr exprItem -> {
                    var iterType = checkExpr(exprItem.expression());
                    switch (iterType) {
                        case SemanticType.Bit(var size) when size.isPresent() -> {
                            if (!isAssignable(loopVarType, new SemanticType.Bit(OptionalInt.empty()))) {
                                throw new QasmSemanticException(
                                        "Loop variable over bit register must accept bit, found " + describeType(loopVarType),
                                        forStatement.variableType().span()
                                );
                            }
                        }
                        case SemanticType.Array(var elemType, _, var rank, _) when rank == 1 -> {
                            if (!isAssignable(loopVarType, elemType)) {
                                throw new QasmSemanticException(
                                        "Array element of type " + describeType(elemType)
                                                + " is not assignable to loop variable of type " + describeType(loopVarType),
                                        exprItem.span()
                                );
                            }
                        }
                        default -> throw new QasmSemanticException(
                                "Cannot iterate over expression of type " + describeType(iterType),
                                exprItem.span()
                        );
                    }
                }
            }

            walk(forStatement.body());
        }

        @Override
        public void visit(SwitchStatement switchStatement) {
            var targetType = checkExpr(switchStatement.target());
            if (!isIntegerType(targetType)) {
                throw new QasmSemanticException(
                        "Switch target must have integer type, found " + describeType(targetType),
                        switchStatement.target().span()
                );
            }

            var seenCases = new HashSet<BigInteger>();
            var hasDefault = false;
            for (var switchCase : switchStatement.cases()) {
                switch (switchCase) {
                    case SwitchCase.Case(var values, var body, _) -> {
                        for (var caseExpr : values) {
                            var caseType = checkExpr(caseExpr);
                            if (!isIntegerType(caseType)) {
                                throw new QasmSemanticException(
                                        "Switch case label must have integer type, found " + describeType(caseType),
                                        caseExpr.span()
                                );
                            }
                            var constVal = constValueOf(caseExpr);
                            if (constVal.isEmpty() || !(constVal.get() instanceof ConstValue.IntVal(var intVal))) {
                                throw new QasmSemanticException(
                                        "Switch case label must be a compile-time integer constant",
                                        caseExpr.span()
                                );
                            }
                            if (!seenCases.add(intVal)) {
                                throw new QasmSemanticException(
                                        "Duplicate switch case value: " + intVal,
                                        caseExpr.span()
                                );
                            }
                        }
                        walk(body);
                    }
                    case SwitchCase.Default(var body, var span) -> {
                        if (hasDefault) {
                            throw new QasmSemanticException("Duplicate default branch in switch statement", span);
                        }
                        hasDefault = true;
                        walk(body);
                    }
                }
            }
        }

        @Override
        public void visit(ReturnStatement returnStatement) {
            if (currentReturnType.isEmpty()) {
                if (returnStatement.value().isPresent()) {
                    throw new QasmSemanticException(
                            "Void subroutine cannot return a value",
                            returnStatement.value().get().span()
                    );
                }
                return;
            }
            var expected = currentReturnType.get();
            if (returnStatement.value().isEmpty()) {
                throw new QasmSemanticException(
                        "Subroutine must return a value of type " + describeType(expected),
                        returnStatement.span()
                );
            }
            var expr = returnStatement.value().get();
            var actual = checkExpr(expr);
            if (!isAssignable(expected, actual)) {
                throw new QasmSemanticException(
                        "Cannot return value of type " + describeType(actual)
                                + " from subroutine returning " + describeType(expected),
                        expr.span()
                );
            }
        }

        @Override
        public void visit(Assignment assignment) {
            var target = assignment.target();
            var sym = requireSymbol(target, target.span());
            var baseType = typeOfSymbol(sym, target.span());

            var isMutable = switch (sym) {
                case VariableSymbol v -> v.kind() == VariableKind.MUTABLE
                        || v.kind() == VariableKind.OUTPUT
                        || v.kind() == VariableKind.PARAMETER;
                case AliasSymbol _ -> !(baseType instanceof SemanticType.Qubit);
                default -> false;
            };
            if (!isMutable) {
                throw new QasmSemanticException(
                        "Cannot assign to immutable symbol '" + target.name() + "'",
                        target.span()
                );
            }
            if (baseType instanceof SemanticType.Array arr && arr.readonly()) {
                throw new QasmSemanticException(
                        "Cannot assign to readonly array '" + target.name() + "'",
                        target.span()
                );
            }

            var targetType = applyIndices(baseType, target.indices(), target.span());
            var rhsType = checkExpr(assignment.value());
            if (rhsType instanceof SemanticType.Void) {
                throw new QasmSemanticException("Cannot assign void expression", assignment.value().span());
            }

            if (assignment.operator() == AssignmentOperator.ASSIGN) {
                if (!isAssignable(targetType, rhsType)) {
                    throw new QasmSemanticException(
                            "Cannot assign value of type " + describeType(rhsType)
                                    + " to target of type " + describeType(targetType),
                            assignment.span()
                    );
                }
            } else {
                var binaryOp = compoundToBinary(assignment.operator());
                var resultType = computeBinaryType(binaryOp, targetType, rhsType, assignment.span());
                if (!isAssignable(targetType, resultType)) {
                    throw new QasmSemanticException(
                            "Compound assignment result of type " + describeType(resultType)
                                    + " is not assignable to " + describeType(targetType),
                            assignment.span()
                    );
                }
            }
        }

        @Override
        public void visit(ExpressionStatement expressionStatement) {
            checkExpr(expressionStatement.expression());
        }

        private SemanticType checkExpr(Expression expr) {
            var type = switch (expr) {
                case Expression.IntLiteral _ -> new SemanticType.Int(OptionalInt.empty());
                case Expression.FloatLiteral _ -> new SemanticType.Float(OptionalInt.empty());
                case Expression.ImaginaryLiteral _ -> new SemanticType.Complex(OptionalInt.empty());
                case Expression.BooleanLiteral _ -> new SemanticType.Bool();
                case Expression.BitstringLiteral(var bits, _) -> new SemanticType.Bit(OptionalInt.of(bits.length()));
                case Expression.Identifier id -> {
                    var sym = requireSymbol(id, id.span());
                    yield typeOfValueSymbol(sym, id.span());
                }
                case Expression.Measure measure -> {
                    var operandType = checkQubitOperand(measure.operand());
                    yield new SemanticType.Bit(operandType.size());
                }
                case Expression.Unary(var op, var operand, var span) -> {
                    var operandType = checkExpr(operand);
                    yield computeUnaryType(op, operandType, span);
                }
                case Expression.Binary(var op, var left, var right, var span) -> {
                    var leftType = checkExpr(left);
                    var rightType = checkExpr(right);
                    yield computeBinaryType(op, leftType, rightType, span);
                }
                case Expression.Index(var target, var indexOp, var span) -> {
                    var targetType = checkExpr(target);
                    yield applyIndex(targetType, indexOp, span);
                }
                case Expression.Cast(var astType, var operand, var span) -> {
                    var targetType = resolveType(astType);
                    var operandType = checkExpr(operand);
                    checkCastAllowed(targetType, operandType, span);
                    yield targetType;
                }
                case Expression.FunctionCall fnCall -> checkFunctionCall(fnCall);
                case Expression.QuantumCall qCall -> checkQuantumCall(qCall);
                case Expression.ArrayLiteral arrayLiteral -> throw new QasmSemanticException(
                        "Array literal is only allowed as variable initializer",
                        arrayLiteral.span()
                );
                case Expression.TimingLiteral timing -> throw new QasmSemanticException(
                        "Timing types and literals are not supported",
                        timing.span()
                );
                case Expression.HardwareQubit hw -> throw new QasmSemanticException(
                        "Hardware qubits are not supported",
                        hw.span()
                );
                case Expression.DurationOf dur -> throw new QasmSemanticException(
                        "durationof expressions are not supported",
                        dur.span()
                );
            };

            expressionTypes.put(expr, type);
            return type;
        }

        private SemanticType checkFunctionCall(Expression.FunctionCall fnCall) {
            var sym = requireSymbol(fnCall, fnCall.span());
            var argTypes = new ArrayList<SemanticType>(fnCall.arguments().size());
            for (var arg : fnCall.arguments()) {
                argTypes.add(checkNonVoidExpr(arg));
            }

            return switch (sym) {
                case FunctionSymbol.Defined def -> {
                    if (argTypes.size() != def.parameters().size()) {
                        throw new QasmSemanticException(
                                "Subroutine '" + fnCall.name() + "' expects " + def.parameters().size()
                                        + " argument(s), got " + argTypes.size(),
                                fnCall.span()
                        );
                    }
                    for (var i = 0; i < def.parameters().size(); i++) {
                        var expected = typeOfSymbol(requireSymbol(def.parameters().get(i), def.parameters().get(i).span()), def.span());
                        var actual = argTypes.get(i);
                        if (!isAssignable(expected, actual)) {
                            throw new QasmSemanticException(
                                    "Argument " + (i + 1) + " of subroutine '" + fnCall.name() + "' expects "
                                            + describeType(expected) + ", found " + describeType(actual),
                                    fnCall.arguments().get(i).span()
                            );
                        }
                    }
                    var ret = typeOfSymbol(def, fnCall.span());
                    yield ret;
                }
                case FunctionSymbol.Builtin builtin -> checkBuiltinFunctionCall(builtin.name(), fnCall, argTypes);
                default -> throw new QasmSemanticException(
                        "'" + fnCall.name() + "' is not a function",
                        fnCall.span()
                );
            };
        }

        private SemanticType checkBuiltinFunctionCall(
                String name,
                Expression.FunctionCall call,
                List<SemanticType> argTypes
        ) {
            return switch (name) {
                case "sin", "cos", "tan", "arcsin", "arccos", "arctan",
                     "exp", "log", "sqrt", "ceiling", "floor" -> {
                    if (argTypes.size() != 1) {
                        throw new QasmSemanticException("'" + name + "' expects 1 argument", call.span());
                    }
                    if (!isNumericOrAngle(argTypes.getFirst())) {
                        throw new QasmSemanticException(
                                "'" + name + "' requires numeric or angle argument, found " + describeType(argTypes.getFirst()),
                                call.arguments().getFirst().span()
                        );
                    }
                    yield new SemanticType.Float(OptionalInt.empty());
                }
                case "mod" -> {
                    if (argTypes.size() != 2) {
                        throw new QasmSemanticException("'mod' expects 2 arguments", call.span());
                    }
                    var t0 = argTypes.get(0);
                    var t1 = argTypes.get(1);
                    if (!isRealNumeric(t0) || !isRealNumeric(t1)) {
                        throw new QasmSemanticException("'mod' requires real or integer arguments", call.span());
                    }
                    yield promoteRealNumeric(t0, t1);
                }
                case "popcount" -> {
                    if (argTypes.size() != 1) {
                        throw new QasmSemanticException("'popcount' expects 1 argument", call.span());
                    }
                    var t0 = argTypes.getFirst();
                    if (!(t0 instanceof SemanticType.Bit) && !isIntegerType(t0)) {
                        throw new QasmSemanticException("'popcount' requires bit or integer argument", call.arguments().getFirst().span());
                    }
                    yield new SemanticType.Uint(OptionalInt.empty());
                }
                case "rotl", "rotr" -> {
                    if (argTypes.size() != 2) {
                        throw new QasmSemanticException("'" + name + "' expects 2 arguments", call.span());
                    }
                    var valType = argTypes.get(0);
                    var distType = argTypes.get(1);
                    if (!(valType instanceof SemanticType.Bit) && !isIntegerType(valType)) {
                        throw new QasmSemanticException("'" + name + "' first argument must be bit or integer", call.arguments().get(0).span());
                    }
                    if (!isIntegerType(distType)) {
                        throw new QasmSemanticException("'" + name + "' distance must be integer", call.arguments().get(1).span());
                    }
                    yield valType;
                }
                case "sizeof" -> {
                    if (argTypes.isEmpty() || argTypes.size() > 2) {
                        throw new QasmSemanticException("'sizeof' expects 1 or 2 arguments", call.span());
                    }
                    if (!(argTypes.getFirst() instanceof SemanticType.Array arr)) {
                        throw new QasmSemanticException("'sizeof' first argument must be an array", call.arguments().getFirst().span());
                    }
                    if (argTypes.size() == 2) {
                        if (!isIntegerType(argTypes.get(1))) {
                            throw new QasmSemanticException("'sizeof' dimension argument must be integer", call.arguments().get(1).span());
                        }
                        var dimConst = constValueOf(call.arguments().get(1));
                        if (dimConst.isPresent() && dimConst.get() instanceof ConstValue.IntVal(var dimVal)) {
                            if (dimVal.signum() < 0 || dimVal.compareTo(BigInteger.valueOf(arr.rank())) >= 0) {
                                throw new QasmSemanticException(
                                        "'sizeof' dimension " + dimVal + " out of range for rank " + arr.rank(),
                                        call.arguments().get(1).span()
                                );
                            }
                        }
                    }
                    yield new SemanticType.Uint(OptionalInt.empty());
                }
                case "real", "imag" -> {
                    if (argTypes.size() != 1) {
                        throw new QasmSemanticException("'" + name + "' expects 1 argument", call.span());
                    }
                    var t0 = argTypes.getFirst();
                    yield switch (t0) {
                        case SemanticType.Complex(var width) -> new SemanticType.Float(width);
                        case SemanticType.Float(var width) -> new SemanticType.Float(width);
                        case SemanticType.Int _, SemanticType.Uint _ -> new SemanticType.Float(OptionalInt.empty());
                        default -> throw new QasmSemanticException(
                                "'" + name + "' requires numeric or complex argument, found " + describeType(t0),
                                call.arguments().getFirst().span()
                        );
                    };
                }
                default -> throw new QasmSemanticException("Unsupported builtin function '" + name + "'", call.span());
            };
        }

        private SemanticType checkQuantumCall(Expression.QuantumCall qCall) {
            var sym = requireSymbol(qCall, qCall.span());
            var argTypes = new ArrayList<SemanticType>(qCall.arguments().size());
            for (var arg : qCall.arguments()) {
                argTypes.add(checkNonVoidExpr(arg));
            }
            var operandTypes = checkQubitOperandsBroadcast(qCall.operands());

            return switch (sym) {
                case GateSymbol gate -> {
                    if (argTypes.size() != gate.paramCount()) {
                        throw new QasmSemanticException(
                                "Gate '" + qCall.name() + "' expects " + gate.paramCount()
                                        + " parameter(s), got " + argTypes.size(),
                                qCall.span()
                        );
                    }
                    for (var i = 0; i < argTypes.size(); i++) {
                        if (!isNumericOrAngle(argTypes.get(i))) {
                            throw new QasmSemanticException(
                                    "Gate parameter must be numeric or angle, found " + describeType(argTypes.get(i)),
                                    qCall.arguments().get(i).span()
                            );
                        }
                    }
                    if (operandTypes.size() != gate.qubitCount()) {
                        throw new QasmSemanticException(
                                "Gate '" + qCall.name() + "' expects " + gate.qubitCount()
                                        + " operand(s), got " + operandTypes.size(),
                                qCall.span()
                        );
                    }
                    yield new SemanticType.Void();
                }
                case FunctionSymbol.Defined def -> {
                    var totalArgs = argTypes.size() + operandTypes.size();
                    if (totalArgs != def.parameters().size()) {
                        throw new QasmSemanticException(
                                "Subroutine '" + qCall.name() + "' expects " + def.parameters().size()
                                        + " argument(s), got " + totalArgs,
                                qCall.span()
                        );
                    }
                    var combined = new ArrayList<SemanticType>(totalArgs);
                    combined.addAll(argTypes);
                    combined.addAll(operandTypes);
                    for (var i = 0; i < def.parameters().size(); i++) {
                        var param = def.parameters().get(i);
                        var expected = typeOfSymbol(requireSymbol(param, param.span()), qCall.span());
                        if (!isAssignable(expected, combined.get(i))) {
                            throw new QasmSemanticException(
                                    "Argument " + (i + 1) + " of subroutine '" + qCall.name() + "' expects "
                                            + describeType(expected) + ", found " + describeType(combined.get(i)),
                                    qCall.span()
                            );
                        }
                    }
                    yield typeOfSymbol(def, qCall.span());
                }
                default -> throw new QasmSemanticException(
                        "'" + qCall.name() + "' is not a gate or subroutine",
                        qCall.span()
                );
            };
        }

        private SemanticType checkNonVoidExpr(Expression expr) {
            var type = checkExpr(expr);
            if (type instanceof SemanticType.Void) {
                throw new QasmSemanticException("Void expression cannot be used as a value", expr.span());
            }
            return type;
        }

        private int checkGateModifiers(List<GateModifier> modifiers) {
            var controls = 0;
            for (var modifier : modifiers) {
                switch (modifier) {
                    case GateModifier.Inv _ -> {
                    }
                    case GateModifier.Pow(var exp, _) -> {
                        var expType = checkExpr(exp);
                        if (!isRealNumeric(expType)) {
                            throw new QasmSemanticException(
                                    "Power modifier exponent must be numeric, found " + describeType(expType),
                                    exp.span()
                            );
                        }
                    }
                    case GateModifier.Ctrl(var countExpr, var span) -> {
                        controls += evaluateControlCount(countExpr, span);
                    }
                    case GateModifier.Negctrl(var countExpr, var span) -> {
                        controls += evaluateControlCount(countExpr, span);
                    }
                }
            }
            return controls;
        }

        private int evaluateControlCount(Optional<Expression> countExpr, SourceSpan span) {
            if (countExpr.isEmpty()) {
                return 1;
            }
            var expr = countExpr.get();
            var type = checkExpr(expr);
            if (!isIntegerType(type)) {
                throw new QasmSemanticException(
                        "Control modifier count must be integer, found " + describeType(type),
                        expr.span()
                );
            }
            return evalPositiveConstInt(expr, "control modifier count", span);
        }

        private List<SemanticType.Qubit> checkQubitOperandsBroadcast(List<GateOperand> operands) {
            var types = new ArrayList<SemanticType.Qubit>(operands.size());
            OptionalInt registerSize = null;
            for (var operand : operands) {
                var qubitType = checkQubitOperand(operand);
                types.add(qubitType);
                if (qubitType.size().isPresent()) {
                    if (registerSize == null) {
                        registerSize = qubitType.size();
                    } else if (!registerSize.equals(qubitType.size())) {
                        throw new QasmSemanticException(
                                "Mismatched qubit register sizes in gate call: "
                                        + registerSize.getAsInt() + " vs " + qubitType.size().getAsInt(),
                                operand.span()
                        );
                    }
                }
            }
            return types;
        }

        private SemanticType.Qubit checkQubitOperand(GateOperand operand) {
            return switch (operand) {
                case GateOperand.HardwareQubit hw -> throw new QasmSemanticException(
                        "Hardware qubits are not supported",
                        hw.span()
                );
                case GateOperand.Indexed(var identifier, var span) -> {
                    var sym = requireSymbol(identifier, span);
                    var baseType = typeOfValueSymbol(sym, identifier.span());
                    var indexedType = applyIndices(baseType, identifier.indices(), span);
                    if (!(indexedType instanceof SemanticType.Qubit qubitType)) {
                        throw new QasmSemanticException(
                                "Gate operand must be a qubit or qubit register, found " + describeType(indexedType),
                                span
                        );
                    }
                    yield qubitType;
                }
            };
        }

        private SemanticType applyIndices(SemanticType baseType, List<IndexOperator> indices, SourceSpan span) {
            var current = baseType;
            for (var indexOp : indices) {
                current = applyIndex(current, indexOp, span);
            }
            return current;
        }

        private SemanticType applyIndex(SemanticType targetType, IndexOperator indexOp, SourceSpan span) {
            return switch (targetType) {
                case SemanticType.Qubit(var size) -> {
                    if (size.isEmpty()) {
                        throw new QasmSemanticException("Cannot index scalar qubit", indexOp.span());
                    }
                    yield indexRegister(true, size.getAsInt(), indexOp, span);
                }
                case SemanticType.Bit(var size) -> {
                    if (size.isEmpty()) {
                        throw new QasmSemanticException("Cannot index scalar bit", indexOp.span());
                    }
                    yield indexRegister(false, size.getAsInt(), indexOp, span);
                }
                case SemanticType.Array arr -> indexArray(arr, indexOp);
                default -> throw new QasmSemanticException(
                        "Cannot index expression of type " + describeType(targetType),
                        indexOp.span()
                );
            };
        }

        private SemanticType indexRegister(boolean isQubit, int registerSize, IndexOperator indexOp, SourceSpan span) {
            switch (indexOp) {
                case IndexOperator.Set(var elements, _) -> {
                    for (var el : elements) {
                        var elType = checkExpr(el);
                        if (!isIntegerType(elType)) {
                            throw new QasmSemanticException(
                                    "Index set element must have integer type, found " + describeType(elType),
                                    el.span()
                            );
                        }
                        checkIndexBoundsIfConst(el, registerSize);
                    }
                    var newSize = OptionalInt.of(elements.size());
                    return isQubit ? new SemanticType.Qubit(newSize) : new SemanticType.Bit(newSize);
                }
                case IndexOperator.Items(var items, var opSpan) -> {
                    if (items.size() != 1) {
                        throw new QasmSemanticException(
                                "Register indexing expects 1 index or range, got " + items.size(),
                                opSpan
                        );
                    }
                    return switch (items.getFirst()) {
                        case IndexElement.Expr(var expr, _) -> {
                            var idxType = checkExpr(expr);
                            if (!isIntegerType(idxType)) {
                                throw new QasmSemanticException(
                                        "Register index must have integer type, found " + describeType(idxType),
                                        expr.span()
                                );
                            }
                            checkIndexBoundsIfConst(expr, registerSize);
                            yield isQubit
                                    ? new SemanticType.Qubit(OptionalInt.empty())
                                    : new SemanticType.Bit(OptionalInt.empty());
                        }
                        case IndexElement.Range(var range, _) -> {
                            var sliceSize = checkRangeAndComputeSliceSize(range, OptionalInt.of(registerSize));
                            var resultSize = sliceSize.isPresent() ? sliceSize : OptionalInt.empty();
                            yield isQubit
                                    ? new SemanticType.Qubit(resultSize)
                                    : new SemanticType.Bit(resultSize);
                        }
                    };
                }
            }
        }

        private SemanticType indexArray(SemanticType.Array array, IndexOperator indexOp) {
            if (indexOp instanceof IndexOperator.Set) {
                throw new QasmSemanticException("Set indexing is not supported on arrays", indexOp.span());
            }
            var items = ((IndexOperator.Items) indexOp).items();
            if (items.size() > array.rank()) {
                throw new QasmSemanticException(
                        "Too many indices for array of rank " + array.rank() + ": got " + items.size(),
                        indexOp.span()
                );
            }

            var hasDims = !array.dimensions().isEmpty();
            var newDims = new ArrayList<Integer>();
            var newDimsKnown = hasDims;
            var newRank = array.rank();

            for (var i = 0; i < items.size(); i++) {
                var item = items.get(i);
                var knownDim = hasDims ? OptionalInt.of(array.dimensions().get(i)) : OptionalInt.empty();
                switch (item) {
                    case IndexElement.Expr(var expr, _) -> {
                        var idxType = checkExpr(expr);
                        if (!isIntegerType(idxType)) {
                            throw new QasmSemanticException(
                                    "Array index must have integer type, found " + describeType(idxType),
                                    expr.span()
                            );
                        }
                        if (knownDim.isPresent()) {
                            checkIndexBoundsIfConst(expr, knownDim.getAsInt());
                        }
                        newRank--;
                    }
                    case IndexElement.Range(var range, _) -> {
                        var sliceSize = checkRangeAndComputeSliceSize(range, knownDim);
                        if (sliceSize.isPresent()) {
                            newDims.add(sliceSize.getAsInt());
                        } else {
                            newDimsKnown = false;
                        }
                    }
                }
            }

            if (newRank == 0) {
                return array.elementType();
            }
            if (hasDims && newDimsKnown) {
                for (var i = items.size(); i < array.dimensions().size(); i++) {
                    newDims.add(array.dimensions().get(i));
                }
                return new SemanticType.Array(array.elementType(), newDims, newRank, array.readonly());
            }
            return new SemanticType.Array(array.elementType(), List.of(), newRank, array.readonly());
        }

        private OptionalInt checkRangeAndComputeSliceSize(RangeExpression range, OptionalInt knownDim) {
            checkRangeBounds(range, false);
            var startConst = range.start().flatMap(this::constIntOf);
            var stepConst = range.step().flatMap(this::constIntOf);
            var endConst = range.end().flatMap(this::constIntOf);

            if ((range.start().isPresent() && startConst.isEmpty())
                    || (range.step().isPresent() && stepConst.isEmpty())
                    || (range.end().isPresent() && endConst.isEmpty())
                    || knownDim.isEmpty()) {
                return OptionalInt.empty();
            }

            var dim = knownDim.getAsInt();
            var step = stepConst.orElse(BigInteger.ONE).intValueExact();
            var startRaw = startConst.map(BigInteger::intValueExact)
                    .orElse(step > 0 ? 0 : dim - 1);
            var endRaw = endConst.map(BigInteger::intValueExact)
                    .orElse(step > 0 ? dim - 1 : 0);

            var start = normalizeIndex(startRaw, dim);
            var end = normalizeIndex(endRaw, dim);
            if (start < 0 || start >= dim || end < 0 || end >= dim) {
                throw new QasmSemanticException(
                        "Range bounds [" + startRaw + ":" + endRaw + "] out of bounds for size " + dim,
                        range.span()
                );
            }
            if (step > 0) {
                return OptionalInt.of(end >= start ? (end - start) / step + 1 : 0);
            }
            return OptionalInt.of(start >= end ? (start - end) / (-step) + 1 : 0);
        }

        private void checkRangeBounds(RangeExpression range, boolean requireStartAndEnd) {
            if (requireStartAndEnd && (range.start().isEmpty() || range.end().isEmpty())) {
                throw new QasmSemanticException("Range in 'for' loop must specify start and end bounds", range.span());
            }
            for (var opt : List.of(range.start(), range.step(), range.end())) {
                if (opt.isPresent()) {
                    var expr = opt.get();
                    var type = checkExpr(expr);
                    if (!isIntegerType(type)) {
                        throw new QasmSemanticException(
                                "Range bound must have integer type, found " + describeType(type),
                                expr.span()
                        );
                    }
                }
            }
            if (range.step().isPresent()) {
                var stepExpr = range.step().get();
                var stepVal = constIntOf(stepExpr);
                if (stepVal.isPresent() && stepVal.get().signum() == 0) {
                    throw new QasmSemanticException("Range step cannot be zero", stepExpr.span());
                }
            }
        }

        private void checkIndexBoundsIfConst(Expression expr, int size) {
            var constVal = constIntOf(expr);
            if (constVal.isEmpty()) {
                return;
            }
            var raw = constVal.get().longValueExact();
            if (raw < -size || raw >= size) {
                throw new QasmSemanticException(
                        "Index " + raw + " out of bounds for size " + size,
                        expr.span()
                );
            }
        }

        private static int normalizeIndex(int raw, int size) {
            return raw < 0 ? raw + size : raw;
        }

        private void checkCondition(Expression condition) {
            var condType = checkExpr(condition);
            var valid = switch (condType) {
                case SemanticType.Bool _, SemanticType.Int _, SemanticType.Uint _, SemanticType.Bit _ -> true;
                default -> false;
            };
            if (!valid) {
                throw new QasmSemanticException(
                        "Condition must have bool, bit or integer type, found " + describeType(condType),
                        condition.span()
                );
            }
        }

        private void validateArrayLiteral(Expression.ArrayLiteral literal, SemanticType targetType) {
            if (!(targetType instanceof SemanticType.Array arr)) {
                throw new QasmSemanticException(
                        "Array literal cannot initialize non-array type " + describeType(targetType),
                        literal.span()
                );
            }
            var expectedSize = arr.dimensions().getFirst();
            if (literal.elements().size() != expectedSize) {
                throw new QasmSemanticException(
                        "Array literal expects " + expectedSize + " element(s), found " + literal.elements().size(),
                        literal.span()
                );
            }
            if (arr.rank() == 1) {
                for (var element : literal.elements()) {
                    if (element instanceof Expression.ArrayLiteral) {
                        throw new QasmSemanticException("Unexpected nested array literal", element.span());
                    }
                    var elType = checkExpr(element);
                    if (!isAssignable(arr.elementType(), elType)) {
                        throw new QasmSemanticException(
                                "Array element of type " + describeType(elType)
                                        + " is not assignable to " + describeType(arr.elementType()),
                                element.span()
                        );
                    }
                }
            } else {
                var subType = new SemanticType.Array(
                        arr.elementType(),
                        arr.dimensions().subList(1, arr.dimensions().size()),
                        arr.rank() - 1,
                        arr.readonly()
                );
                for (var element : literal.elements()) {
                    if (!(element instanceof Expression.ArrayLiteral nested)) {
                        throw new QasmSemanticException(
                                "Expected nested array literal of rank " + (arr.rank() - 1),
                                element.span()
                        );
                    }
                    validateArrayLiteral(nested, subType);
                }
            }
            expressionTypes.put(literal, targetType);
        }

        private SemanticType computeUnaryType(UnaryOperation op, SemanticType operandType, SourceSpan span) {
            return switch (op) {
                case PLUS -> {
                    if (!isNumericOrAngleOrComplex(operandType)) {
                        throw new QasmSemanticException(
                                "Unary '+' requires numeric, angle or complex operand, found " + describeType(operandType),
                                span
                        );
                    }
                    yield operandType;
                }
                case NEGATE -> switch (operandType) {
                    case SemanticType.Uint(var w) -> new SemanticType.Int(w);
                    case SemanticType.Int _, SemanticType.Float _, SemanticType.Angle _, SemanticType.Complex _ -> operandType;
                    default -> throw new QasmSemanticException(
                            "Unary '-' requires numeric, angle or complex operand, found " + describeType(operandType),
                            span
                    );
                };
                case LOGICAL_NOT -> switch (operandType) {
                    case SemanticType.Bool _, SemanticType.Bit _, SemanticType.Int _, SemanticType.Uint _ ->
                            new SemanticType.Bool();
                    default -> throw new QasmSemanticException(
                            "Logical '!' requires bool, bit or integer operand, found " + describeType(operandType),
                            span
                    );
                };
                case BIT_NOT -> switch (operandType) {
                    case SemanticType.Int _, SemanticType.Uint _, SemanticType.Bit _, SemanticType.Angle _ -> operandType;
                    default -> throw new QasmSemanticException(
                            "Bitwise '~' requires integer, bit or angle operand, found " + describeType(operandType),
                            span
                    );
                };
            };
        }

        private SemanticType computeBinaryType(
                BinaryOperation op,
                SemanticType left,
                SemanticType right,
                SourceSpan span
        ) {
            if (left instanceof SemanticType.Void || right instanceof SemanticType.Void
                    || left instanceof SemanticType.Qubit || right instanceof SemanticType.Qubit
                    || left instanceof SemanticType.Array || right instanceof SemanticType.Array) {
                throw new QasmSemanticException(
                        "Invalid operand types for " + op + ": " + describeType(left) + " and " + describeType(right),
                        span
                );
            }

            return switch (op) {
                case ADD, SUB, MUL, DIV, POW -> {
                    if (!isArithmeticOperand(left) || !isArithmeticOperand(right)) {
                        throw new QasmSemanticException(
                                "Arithmetic operator " + op + " requires numeric operands, found "
                                        + describeType(left) + " and " + describeType(right),
                                span
                        );
                    }
                    yield promoteArithmetic(left, right);
                }
                case MOD -> {
                    if (!isRealNumeric(left) || !isRealNumeric(right)) {
                        throw new QasmSemanticException(
                                "Modulo operator requires real or integer operands, found "
                                        + describeType(left) + " and " + describeType(right),
                                span
                        );
                    }
                    yield promoteRealNumeric(left, right);
                }
                case SHL, SHR -> {
                    if (!(left instanceof SemanticType.Bit) && !isIntegerType(left)) {
                        throw new QasmSemanticException(
                                "Bitshift target must be bit or integer, found " + describeType(left),
                                span
                        );
                    }
                    if (!isIntegerType(right)) {
                        throw new QasmSemanticException(
                                "Bitshift amount must be integer, found " + describeType(right),
                                span
                        );
                    }
                    yield left;
                }
                case BIT_AND, BIT_XOR, BIT_OR -> computeBitwiseType(left, right, span);
                case LT, LE, GT, GE -> {
                    if (!isOrderedComparable(left) || !isOrderedComparable(right)) {
                        throw new QasmSemanticException(
                                "Comparison requires ordered scalar operands, found "
                                        + describeType(left) + " and " + describeType(right),
                                span
                        );
                    }
                    yield new SemanticType.Bool();
                }
                case EQ, NEQ -> {
                    if (left instanceof SemanticType.Bit(var s1)
                            && right instanceof SemanticType.Bit(var s2)
                            && s1.isPresent() && s2.isPresent()
                            && !s1.equals(s2)) {
                        throw new QasmSemanticException(
                                "Cannot compare bit registers of different sizes: "
                                        + s1.getAsInt() + " vs " + s2.getAsInt(),
                                span
                        );
                    }
                    yield new SemanticType.Bool();
                }
                case LOGICAL_AND, LOGICAL_OR -> {
                    if (!isLogicalOperand(left) || !isLogicalOperand(right)) {
                        throw new QasmSemanticException(
                                "Logical operator requires bool, scalar bit or integer operands, found "
                                        + describeType(left) + " and " + describeType(right),
                                span
                        );
                    }
                    yield new SemanticType.Bool();
                }
            };
        }

        private SemanticType computeBitwiseType(SemanticType left, SemanticType right, SourceSpan span) {
            if (left instanceof SemanticType.Bool && right instanceof SemanticType.Bool) {
                return new SemanticType.Bool();
            }
            if (left instanceof SemanticType.Bit(var s1) && right instanceof SemanticType.Bit(var s2)) {
                if (s1.isPresent() && s2.isPresent() && !s1.equals(s2)) {
                    throw new QasmSemanticException(
                            "Bitwise operation on mismatched bit sizes: " + s1.getAsInt() + " vs " + s2.getAsInt(),
                            span
                    );
                }
                return new SemanticType.Bit(s1.isPresent() ? s1 : s2);
            }
            if ((left instanceof SemanticType.Bit || isIntegerType(left))
                    && (right instanceof SemanticType.Bit || isIntegerType(right))) {
                if (left instanceof SemanticType.Int || right instanceof SemanticType.Int) {
                    return new SemanticType.Int(OptionalInt.empty());
                }
                return new SemanticType.Uint(OptionalInt.empty());
            }
            throw new QasmSemanticException(
                    "Invalid operand types for bitwise operator: " + describeType(left) + " and " + describeType(right),
                    span
            );
        }

        private void checkCastAllowed(SemanticType target, SemanticType source, SourceSpan span) {
            if (target instanceof SemanticType.Void || source instanceof SemanticType.Void
                    || target instanceof SemanticType.Qubit || source instanceof SemanticType.Qubit
                    || target instanceof SemanticType.Array || source instanceof SemanticType.Array) {
                throw new QasmSemanticException(
                        "Cannot cast from " + describeType(source) + " to " + describeType(target),
                        span
                );
            }
        }

        private SemanticType resolveType(Type astType) {
            return switch (astType) {
                case ScalarType.Bit(var size, var span) ->
                        new SemanticType.Bit(evalOptionalPositiveInt(size, "bit register size", span));
                case ScalarType.Int(var size, var span) ->
                        new SemanticType.Int(evalOptionalPositiveInt(size, "int width", span));
                case ScalarType.Uint(var size, var span) ->
                        new SemanticType.Uint(evalOptionalPositiveInt(size, "uint width", span));
                case ScalarType.Float(var size, var span) ->
                        new SemanticType.Float(evalOptionalPositiveInt(size, "float width", span));
                case ScalarType.Angle(var size, var span) ->
                        new SemanticType.Angle(evalOptionalPositiveInt(size, "angle width", span));
                case ScalarType.Bool _ -> new SemanticType.Bool();
                case ScalarType.Complex(var baseType, _) -> {
                    if (baseType.isEmpty()) {
                        yield new SemanticType.Complex(OptionalInt.empty());
                    }
                    var inner = resolveType(baseType.get());
                    if (!(inner instanceof SemanticType.Float(var width))) {
                        throw new QasmSemanticException(
                                "Complex base type must be float, found " + describeType(inner),
                                baseType.get().span()
                        );
                    }
                    yield new SemanticType.Complex(width);
                }
                case QubitType(var size, var span) ->
                        new SemanticType.Qubit(evalOptionalPositiveInt(size, "qubit register size", span));
                case ArrayType(var elemAst, var dimExprs, var span) -> {
                    if (dimExprs.isEmpty() || dimExprs.size() > MAX_ARRAY_RANK) {
                        throw new QasmSemanticException(
                                "Array rank must be between 1 and " + MAX_ARRAY_RANK,
                                span
                        );
                    }
                    var elemType = resolveType(elemAst);
                    var dims = new ArrayList<Integer>(dimExprs.size());
                    for (var dimExpr : dimExprs) {
                        dims.add(evalPositiveConstInt(dimExpr, "array dimension", dimExpr.span()));
                    }
                    yield new SemanticType.Array(elemType, dims, dims.size(), false);
                }
                case ArrayReferenceType(var mutability, var elemAst, var dimsAst, var span) -> {
                    var readonly = mutability == ArrayMutability.READONLY;
                    var elemType = resolveType(elemAst);
                    yield switch (dimsAst) {
                        case ArrayRefDimensions.Explicit(var dimExprs, _) -> {
                            if (dimExprs.isEmpty() || dimExprs.size() > MAX_ARRAY_RANK) {
                                throw new QasmSemanticException(
                                        "Array rank must be between 1 and " + MAX_ARRAY_RANK,
                                        span
                                );
                            }
                            var dims = new ArrayList<Integer>(dimExprs.size());
                            for (var dimExpr : dimExprs) {
                                dims.add(evalPositiveConstInt(dimExpr, "array dimension", dimExpr.span()));
                            }
                            yield new SemanticType.Array(elemType, dims, dims.size(), readonly);
                        }
                        case ArrayRefDimensions.Dim(var countExpr, _) -> {
                            var rank = evalPositiveConstInt(countExpr, "array dimension count", countExpr.span());
                            if (rank > MAX_ARRAY_RANK) {
                                throw new QasmSemanticException(
                                        "Array rank must be between 1 and " + MAX_ARRAY_RANK,
                                        countExpr.span()
                                );
                            }
                            yield new SemanticType.Array(elemType, List.of(), rank, readonly);
                        }
                    };
                }
                case ScalarType.Duration _, ScalarType.Stretch _ -> throw new QasmSemanticException(
                        "Timing types and literals are not supported",
                        astType.span()
                );
            };
        }

        private OptionalInt evalOptionalPositiveInt(Optional<Expression> exprOpt, String context, SourceSpan span) {
            if (exprOpt.isEmpty()) {
                return OptionalInt.empty();
            }
            return OptionalInt.of(evalPositiveConstInt(exprOpt.get(), context, span));
        }

        private int evalPositiveConstInt(Expression expr, String context, SourceSpan span) {
            var type = checkExpr(expr);
            if (!isIntegerType(type)) {
                throw new QasmSemanticException(
                        "Expected integer constant for " + context + ", found " + describeType(type),
                        expr.span()
                );
            }
            var val = constIntOf(expr)
                    .orElseThrow(() -> new QasmSemanticException(
                            "Expected compile-time integer constant for " + context,
                            expr.span()
                    ));
            if (val.signum() <= 0 || val.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
                throw new QasmSemanticException(
                        "Constant for " + context + " must be a positive 32-bit integer, got " + val,
                        span
                );
            }
            return val.intValueExact();
        }

        private Optional<ConstValue> constValueOf(Expression expr) {
            return Optional.ofNullable(constValues.get(expr));
        }

        private Optional<BigInteger> constIntOf(Expression expr) {
            return constValueOf(expr).flatMap(c -> switch (c) {
                case ConstValue.IntVal(var v) -> Optional.of(v);
                default -> Optional.empty();
            });
        }

        private Symbol requireSymbol(Object astNode, SourceSpan span) {
            var sym = resolvedSymbols.get(astNode);
            if (sym == null) {
                throw new IllegalStateException("Missing resolved symbol for AST node at " + span);
            }
            return sym;
        }

        private SemanticType typeOfSymbol(Symbol symbol, SourceSpan span) {
            if (symbol instanceof GateParamSymbol) {
                return new SemanticType.Angle(OptionalInt.empty());
            }
            if (symbol instanceof GateQubitSymbol) {
                return new SemanticType.Qubit(OptionalInt.empty());
            }
            if (symbol instanceof VariableSymbol v && v.span().equals(SymbolTable.BUILTIN_SPAN)) {
                return new SemanticType.Float(OptionalInt.empty());
            }
            var type = symbolTypes.get(symbol);
            if (type == null) {
                throw new QasmSemanticException("Type of symbol '" + symbol.name() + "' is not resolved", span);
            }
            return type;
        }

        private SemanticType typeOfValueSymbol(Symbol symbol, SourceSpan span) {
            if (symbol instanceof GateSymbol || symbol instanceof FunctionSymbol) {
                throw new QasmSemanticException("'" + symbol.name() + "' cannot be used as a value", span);
            }
            return typeOfSymbol(symbol, span);
        }
    }

    private static boolean isAssignable(SemanticType target, SemanticType source) {
        if (target instanceof SemanticType.Void || source instanceof SemanticType.Void) {
            return false;
        }
        return switch (target) {
            case SemanticType.Qubit(var ts) -> source instanceof SemanticType.Qubit(var ss) && ts.equals(ss);
            case SemanticType.Array(var te, var tdims, var trank, var tReadonly) -> {
                if (!(source instanceof SemanticType.Array(var se, var sdims, var srank, var sReadonly))) {
                    yield false;
                }
                if (!tReadonly && sReadonly) {
                    yield false;
                }
                if (!te.equals(se) || trank != srank) {
                    yield false;
                }
                yield tdims.isEmpty() || tdims.equals(sdims);
            }
            case SemanticType.Bit(var ts) -> switch (source) {
                case SemanticType.Bit(var ss) -> ts.isEmpty() == ss.isEmpty() && ts.equals(ss);
                case SemanticType.Bool _ -> ts.isEmpty();
                case SemanticType.Int _, SemanticType.Uint _ -> true;
                default -> false;
            };
            case SemanticType.Bool _ -> switch (source) {
                case SemanticType.Bool _, SemanticType.Int _, SemanticType.Uint _ -> true;
                case SemanticType.Bit(var ss) -> ss.isEmpty() || ss.equals(OptionalInt.of(1));
                default -> false;
            };
            case SemanticType.Int _, SemanticType.Uint _ ->
                    source instanceof SemanticType.Int
                            || source instanceof SemanticType.Uint
                            || source instanceof SemanticType.Bool
                            || source instanceof SemanticType.Bit;
            case SemanticType.Angle _ -> isNumericOrAngle(source);
            case SemanticType.Float _ -> isNumericOrAngle(source);
            case SemanticType.Complex _ -> isNumericOrAngleOrComplex(source);
            case SemanticType.Void _ -> false;
        };
    }

    private static boolean isRangeSlice(Expression expr) {
        return expr instanceof Expression.Index(_, IndexOperator.Items(var items, _), _)
                && items.size() == 1
                && items.getFirst() instanceof IndexElement.Range;
    }

    private static boolean isRegisterSized(Expression expr, SemanticType type) {
        return switch (type) {
            case SemanticType.Qubit(var s) -> s.isPresent() || isRangeSlice(expr);
            case SemanticType.Bit(var s) -> s.isPresent() || isRangeSlice(expr);
            default -> false;
        };
    }

    private static boolean isIntegerType(SemanticType type) {
        return type instanceof SemanticType.Int || type instanceof SemanticType.Uint;
    }

    private static boolean isRealNumeric(SemanticType type) {
        return type instanceof SemanticType.Int
                || type instanceof SemanticType.Uint
                || type instanceof SemanticType.Float;
    }

    private static boolean isNumericOrAngle(SemanticType type) {
        return isRealNumeric(type) || type instanceof SemanticType.Angle;
    }

    private static boolean isNumericOrAngleOrComplex(SemanticType type) {
        return isNumericOrAngle(type) || type instanceof SemanticType.Complex;
    }

    private static boolean isArithmeticOperand(SemanticType type) {
        return isNumericOrAngleOrComplex(type);
    }

    private static boolean isOrderedComparable(SemanticType type) {
        return isNumericOrAngle(type)
                || type instanceof SemanticType.Bool
                || type instanceof SemanticType.Bit;
    }

    private static boolean isLogicalOperand(SemanticType type) {
        return type instanceof SemanticType.Bool
                || isIntegerType(type)
                || (type instanceof SemanticType.Bit(var size) && size.isEmpty());
    }

    private static SemanticType promoteRealNumeric(SemanticType a, SemanticType b) {
        if (a instanceof SemanticType.Float || b instanceof SemanticType.Float) {
            return new SemanticType.Float(OptionalInt.empty());
        }
        if (a instanceof SemanticType.Int || b instanceof SemanticType.Int) {
            return new SemanticType.Int(OptionalInt.empty());
        }
        return new SemanticType.Uint(OptionalInt.empty());
    }

    private static SemanticType promoteArithmetic(SemanticType a, SemanticType b) {
        if (a instanceof SemanticType.Complex || b instanceof SemanticType.Complex) {
            return new SemanticType.Complex(OptionalInt.empty());
        }
        if (a instanceof SemanticType.Float || b instanceof SemanticType.Float) {
            return new SemanticType.Float(OptionalInt.empty());
        }
        if (a instanceof SemanticType.Angle || b instanceof SemanticType.Angle) {
            return new SemanticType.Angle(OptionalInt.empty());
        }
        if (a instanceof SemanticType.Int || b instanceof SemanticType.Int) {
            return new SemanticType.Int(OptionalInt.empty());
        }
        if (a instanceof SemanticType.Uint || b instanceof SemanticType.Uint) {
            return new SemanticType.Uint(OptionalInt.empty());
        }
        return new SemanticType.Int(OptionalInt.empty());
    }

    private static BinaryOperation compoundToBinary(AssignmentOperator op) {
        return switch (op) {
            case ADD_ASSIGN -> BinaryOperation.ADD;
            case SUB_ASSIGN -> BinaryOperation.SUB;
            case MUL_ASSIGN -> BinaryOperation.MUL;
            case DIV_ASSIGN -> BinaryOperation.DIV;
            case MOD_ASSIGN -> BinaryOperation.MOD;
            case BIT_AND_ASSIGN -> BinaryOperation.BIT_AND;
            case BIT_OR_ASSIGN -> BinaryOperation.BIT_OR;
            case BIT_XOR_ASSIGN -> BinaryOperation.BIT_XOR;
            case SHL_ASSIGN -> BinaryOperation.SHL;
            case SHR_ASSIGN -> BinaryOperation.SHR;
            case POW_ASSIGN -> BinaryOperation.POW;
            case ASSIGN -> throw new IllegalArgumentException("ASSIGN is not a compound operator");
        };
    }

    private static String describeType(SemanticType type) {
        return switch (type) {
            case SemanticType.Bool _ -> "bool";
            case SemanticType.Bit(var s) -> s.isPresent() ? "bit[" + s.getAsInt() + "]" : "bit";
            case SemanticType.Int(var w) -> w.isPresent() ? "int[" + w.getAsInt() + "]" : "int";
            case SemanticType.Uint(var w) -> w.isPresent() ? "uint[" + w.getAsInt() + "]" : "uint";
            case SemanticType.Float(var w) -> w.isPresent() ? "float[" + w.getAsInt() + "]" : "float";
            case SemanticType.Angle(var w) -> w.isPresent() ? "angle[" + w.getAsInt() + "]" : "angle";
            case SemanticType.Complex(var w) -> w.isPresent() ? "complex[float[" + w.getAsInt() + "]]" : "complex";
            case SemanticType.Qubit(var s) -> s.isPresent() ? "qubit[" + s.getAsInt() + "]" : "qubit";
            case SemanticType.Array(var elem, var dims, var rank, var ro) -> (ro ? "readonly " : "")
                    + "array[" + describeType(elem) + ", " + (dims.isEmpty() ? "#dim=" + rank : dims.toString()) + "]";
            case SemanticType.Void _ -> "void";
        };
    }
}
