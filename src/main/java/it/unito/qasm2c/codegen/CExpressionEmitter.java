package it.unito.qasm2c.codegen;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import it.unito.qasm2c.ir.QasmIr;

final class CExpressionEmitter {
    private static final BigInteger INT32_MIN_SAFE = BigInteger.valueOf(-Integer.MAX_VALUE);
    private static final BigInteger INT32_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

    private final CCodeWriter writer;
    private final CNameTable names;
    private final CPauliQuantumEmitter quantum;
    private final CIncludes includes;
    private boolean usedPi;
    private boolean usedTau;
    private boolean usedEuler;

    CExpressionEmitter(CCodeWriter writer, CNameTable names, CPauliQuantumEmitter quantum, CIncludes includes) {
        this.writer = writer;
        this.names = names;
        this.quantum = quantum;
        this.includes = includes;
    }

    boolean usesPi() {
        return usedPi;
    }

    boolean usesTau() {
        return usedTau;
    }

    boolean usesEuler() {
        return usedEuler;
    }

    void emit(QasmIr.Expression expression) {
        switch (expression) {
            case QasmIr.Expression.IntLiteral intLiteral -> emit(intLiteral);
            case QasmIr.Expression.FloatLiteral floatLiteral -> emit(floatLiteral);
            case QasmIr.Expression.ComplexLiteral complexLiteral -> emit(complexLiteral);
            case QasmIr.Expression.BooleanLiteral booleanLiteral -> emit(booleanLiteral);
            case QasmIr.Expression.BitstringLiteral bitstringLiteral -> emit(bitstringLiteral);
            case QasmIr.Expression.ArrayLiteral arrayLiteral -> emit(arrayLiteral);
            case QasmIr.Expression.VariableReference variableReference -> emit(variableReference);
            case QasmIr.Expression.Unary unary -> emit(unary);
            case QasmIr.Expression.Binary binary -> emit(binary);
            case QasmIr.Expression.Cast cast -> emit(cast);
            case QasmIr.Expression.Index index -> emit(index);
            case QasmIr.Expression.FunctionCall functionCall -> emit(functionCall);
            case QasmIr.Expression.Measure measure -> emit(measure);
        }
    }

    void emitInitializer(QasmIr.Expression expression) {
        switch (expression) {
            case QasmIr.Expression.BitstringLiteral bitstringLiteral -> writeBitstringElements(bitstringLiteral);
            case QasmIr.Expression.ArrayLiteral arrayLiteral -> writeArrayElements(arrayLiteral);
            default -> emit(expression);
        }
    }

    static String formatIntLiteral(BigInteger value, QasmIr.ScalarType type, CIncludes includes) {
        return formatIntLiteral(value, type, includes, false);
    }

    private static String formatIntLiteral(
            BigInteger value,
            QasmIr.ScalarType type,
            CIncludes includes,
            boolean forceLongLong
    ) {
        if (type == QasmIr.ScalarType.UINT) {
            return value + "ULL";
        }
        if (value.equals(BigInteger.valueOf(Long.MIN_VALUE))) {
            includes.require(CIncludes.StandardHeader.STDINT);
            return "INT64_MIN";
        }
        var suffix = (forceLongLong
                || value.compareTo(INT32_MIN_SAFE) < 0
                || value.compareTo(INT32_MAX) > 0) ? "LL" : "";
        if (value.signum() < 0) {
            return "(" + value + suffix + ")";
        }
        return value + suffix;
    }

    static List<QasmIr.Expression> extractSingleIndices(
            List<QasmIr.IndexOperator> operators,
            String errorMessage
    ) {
        var result = new ArrayList<QasmIr.Expression>();
        for (var operator : operators) {
            if (!(operator instanceof QasmIr.IndexOperator.Items(var items))) {
                throw new QasmCodegenException(errorMessage);
            }
            for (var item : items) {
                if (!(item instanceof QasmIr.IndexElement.Single(var expression))) {
                    throw new QasmCodegenException(errorMessage);
                }
                result.add(expression);
            }
        }
        return result;
    }

    private void emit(QasmIr.Expression.IntLiteral intLiteral) {
        writer.write(formatIntLiteral(intLiteral.value(), intLiteral.type(), includes));
    }

    private void emit(QasmIr.Expression.FloatLiteral floatLiteral) {
        writer.write(formatDouble(floatLiteral.value()));
    }

    private void emit(QasmIr.Expression.ComplexLiteral complexLiteral) {
        includes.require(CIncludes.StandardHeader.COMPLEX);
        var real = formatDouble(complexLiteral.real());
        var imaginary = complexLiteral.imaginary();
        if (imaginary < 0) {
            writer.write("(" + real + " - " + formatDouble(-imaginary) + " * I)");
        } else {
            writer.write("(" + real + " + " + formatDouble(imaginary) + " * I)");
        }
    }

    private void emit(QasmIr.Expression.BooleanLiteral booleanLiteral) {
        includes.require(CIncludes.StandardHeader.STDBOOL);
        writer.write(booleanLiteral.value() ? "true" : "false");
    }

    private void emit(QasmIr.Expression.BitstringLiteral bitstringLiteral) {
        includes.require(CIncludes.StandardHeader.STDBOOL);
        writer.write("(bool[])");
        writeBitstringElements(bitstringLiteral);
    }

    private void emit(QasmIr.Expression.ArrayLiteral arrayLiteral) {
        throw new QasmCodegenException("Array literal outside initializer is not supported");
    }

    private void writeBitstringElements(QasmIr.Expression.BitstringLiteral bitstringLiteral) {
        includes.require(CIncludes.StandardHeader.STDBOOL);
        var bits = bitstringLiteral.value();
        writer.write("{");
        for (var i = 0; i < bits.length(); i++) {
            if (i > 0) {
                writer.write(", ");
            }
            writer.write(bits.charAt(i) == '1' ? "true" : "false");
        }
        writer.write("}");
    }

    private void writeArrayElements(QasmIr.Expression.ArrayLiteral arrayLiteral) {
        var elements = arrayLiteral.elements();
        writer.write("{");
        for (var i = 0; i < elements.size(); i++) {
            if (i > 0) {
                writer.write(", ");
            }
            emitInitializer(elements.get(i));
        }
        writer.write("}");
    }

    private void emit(QasmIr.Expression.VariableReference variableReference) {
        writer.write(names.nameOf(variableReference.variable()));
    }

    private void emit(QasmIr.Expression.Unary unary) {
        var operand = unary.operand();
        var operator = switch (unary.operator()) {
            case BIT_NOT -> {
                if (operand.type() instanceof QasmIr.BitRegister) {
                    throw new QasmCodegenException("Bitwise NOT on bit register is not supported");
                }
                yield operand.type() == QasmIr.ScalarType.BIT ? "!" : "~";
            }
            case LOGICAL_NOT -> "!";
            case NEGATE -> "-";
        };
        var needsParens = operand instanceof QasmIr.Expression.Binary
                || operand instanceof QasmIr.Expression.Unary
                || operand instanceof QasmIr.Expression.Cast;
        writer.write(operator);
        if (needsParens) {
            writer.write("(");
        }
        emit(operand);
        if (needsParens) {
            writer.write(")");
        }
    }

    private String formatDouble(double value) {
        if (Double.isNaN(value)) {
            includes.require(CIncludes.StandardHeader.MATH);
            return "NAN";
        }
        if (Double.isInfinite(value)) {
            includes.require(CIncludes.StandardHeader.MATH);
            return value > 0 ? "INFINITY" : "(-INFINITY)";
        }
        if (value == Math.PI) {
            usedPi = true;
            return "PI";
        }
        if (value == 2.0 * Math.PI) {
            usedTau = true;
            return "TAU";
        }
        if (value == Math.E) {
            usedEuler = true;
            return "EULER";
        }
        return Double.toString(value);
    }

    private void emit(QasmIr.Expression.Binary binary) {
        var operator = binary.operator();
        var left = binary.left();
        var right = binary.right();

        if (operator == QasmIr.BinaryOperation.POW) {
            emitPower(binary);
            return;
        }
        if (operator == QasmIr.BinaryOperation.MOD && binary.type() == QasmIr.ScalarType.FLOAT) {
            includes.require(CIncludes.StandardHeader.MATH);
            writer.write("fmod(");
            emit(left);
            writer.write(", ");
            emit(right);
            writer.write(")");
            return;
        }

        var leftIsBitRegister = left.type() instanceof QasmIr.BitRegister;
        var rightIsBitRegister = right.type() instanceof QasmIr.BitRegister;
        if (leftIsBitRegister || rightIsBitRegister) {
            if (operator == QasmIr.BinaryOperation.EQ || operator == QasmIr.BinaryOperation.NEQ) {
                if (left.type() instanceof QasmIr.BitRegister(var size) && rightIsBitRegister) {
                    includes.require(CIncludes.StandardHeader.STRING);
                    includes.require(CIncludes.StandardHeader.STDBOOL);
                    var comparison = operator == QasmIr.BinaryOperation.EQ ? " == 0" : " != 0";
                    writer.write("memcmp(");
                    emit(left);
                    writer.write(", ");
                    emit(right);
                    writer.write(", " + size + " * sizeof(bool))" + comparison);
                    return;
                }
                throw new QasmCodegenException("Comparison between bit register and scalar is not supported");
            }
            throw new QasmCodegenException("Binary operator " + operator + " on bit register is not supported");
        }

        var parentPrecedence = binaryPrecedence(binary);
        if (left instanceof QasmIr.Expression.IntLiteral(var leftValue, var leftType)
                && leftType == QasmIr.ScalarType.INT
                && (operator == QasmIr.BinaryOperation.SHL
                        || operator == QasmIr.BinaryOperation.SHR
                        || (right instanceof QasmIr.Expression.IntLiteral(_, var rightType)
                                && rightType == QasmIr.ScalarType.INT))) {
            writer.write(formatIntLiteral(leftValue, leftType, includes, true));
        } else {
            emitBinaryOperand(left, parentPrecedence, false);
        }
        writer.write(" " + binaryOperatorSymbol(operator) + " ");
        emitBinaryOperand(right, parentPrecedence, true);
    }

    private void emitPower(QasmIr.Expression.Binary binary) {
        var functionName = switch (binary.type()) {
            case QasmIr.ScalarType.COMPLEX -> {
                includes.require(CIncludes.StandardHeader.COMPLEX);
                yield "cpow";
            }
            case QasmIr.ScalarType.FLOAT -> {
                includes.require(CIncludes.StandardHeader.MATH);
                yield "pow";
            }
            case QasmIr.ScalarType.INT -> {
                includes.require(CIncludes.StandardHeader.MATH);
                includes.require(CIncludes.StandardHeader.STDINT);
                yield "(int64_t)pow";
            }
            case QasmIr.ScalarType.UINT -> {
                includes.require(CIncludes.StandardHeader.MATH);
                includes.require(CIncludes.StandardHeader.STDINT);
                yield "(uint64_t)pow";
            }
            default -> throw new QasmCodegenException("Unsupported power result type: " + binary.type());
        };
        writer.write(functionName + "(");
        emit(binary.left());
        writer.write(", ");
        emit(binary.right());
        writer.write(")");
    }

    private void emitBinaryOperand(QasmIr.Expression operand, int parentPrecedence, boolean isRight) {
        var needsParens = operand instanceof QasmIr.Expression.Binary child
                && (isRight
                        ? binaryPrecedence(child) <= parentPrecedence
                        : binaryPrecedence(child) < parentPrecedence);
        if (needsParens) {
            writer.write("(");
        }
        emit(operand);
        if (needsParens) {
            writer.write(")");
        }
    }

    private static int binaryPrecedence(QasmIr.Expression.Binary binary) {
        return switch (binary.operator()) {
            case POW -> 11;
            case MOD -> binary.type() == QasmIr.ScalarType.FLOAT ? 11 : 10;
            case MUL, DIV -> 10;
            case ADD, SUB -> 9;
            case SHL, SHR -> 8;
            case LT, LE, GT, GE -> 7;
            case EQ, NEQ -> 6;
            case BIT_AND -> 5;
            case BIT_XOR -> 4;
            case BIT_OR -> 3;
            case LOGICAL_AND -> 2;
            case LOGICAL_OR -> 1;
        };
    }

    private static String binaryOperatorSymbol(QasmIr.BinaryOperation operator) {
        return switch (operator) {
            case MUL -> "*";
            case DIV -> "/";
            case MOD -> "%";
            case ADD -> "+";
            case SUB -> "-";
            case SHL -> "<<";
            case SHR -> ">>";
            case LT -> "<";
            case LE -> "<=";
            case GT -> ">";
            case GE -> ">=";
            case EQ -> "==";
            case NEQ -> "!=";
            case BIT_AND -> "&";
            case BIT_XOR -> "^";
            case BIT_OR -> "|";
            case LOGICAL_AND -> "&&";
            case LOGICAL_OR -> "||";
            case POW -> throw new IllegalStateException("POW has no infix C99 operator");
        };
    }

    private void emit(QasmIr.Expression.Cast cast) {
        var targetType = cast.targetType();
        var operand = cast.operand();
        var sourceType = operand.type();

        if (targetType instanceof QasmIr.BitRegister || sourceType instanceof QasmIr.BitRegister) {
            if (targetType.equals(sourceType)) {
                emit(operand);
                return;
            }
            throw new QasmCodegenException("Cast between " + sourceType + " and " + targetType + " is not supported yet");
        }
        if (!(targetType instanceof QasmIr.ScalarType) || !(sourceType instanceof QasmIr.ScalarType)) {
            throw new QasmCodegenException("Unsupported cast from " + sourceType + " to " + targetType);
        }

        var targetCType = CTypes.toCType(targetType);
        if (!targetCType.equals(CTypes.toCType(sourceType))) {
            includes.requireForType(targetType);
            writer.write("(" + targetCType + ")");
        }
        var needsParens = operand instanceof QasmIr.Expression.Binary;
        if (needsParens) {
            writer.write("(");
        }
        emit(operand);
        if (needsParens) {
            writer.write(")");
        }
    }

    private void emit(QasmIr.Expression.Index index) {
        var singleIndices = extractSingleIndices(List.of(index.index()), "Slice/set indexing is not supported");
        var target = index.target();
        var needsParens = target instanceof QasmIr.Expression.Unary
                || target instanceof QasmIr.Expression.Binary
                || target instanceof QasmIr.Expression.Cast;
        if (needsParens) {
            writer.write("(");
        }
        emit(target);
        if (needsParens) {
            writer.write(")");
        }
        for (var indexExpression : singleIndices) {
            writer.write("[");
            emit(indexExpression);
            writer.write("]");
        }
    }

    private void emit(QasmIr.Expression.FunctionCall functionCall) {
        var arguments = functionCall.arguments();
        switch (functionCall.function()) {
            case QasmIr.FunctionDeclaration declaration -> {
                writer.write(names.nameOf(declaration));
                writeArguments(arguments);
            }
            case QasmIr.BuiltinFunction builtin -> emitBuiltinCall(builtin, arguments, functionCall.type());
        }
    }

    private void emitBuiltinCall(
            QasmIr.BuiltinFunction builtin,
            List<QasmIr.Expression> arguments,
            QasmIr.Type returnType
    ) {
        switch (builtin) {
            case SIN, COS, TAN, ARCSIN, ARCCOS, ARCTAN, EXP, LOG, SQRT, CEILING, FLOOR, REAL, IMAG -> {
                if (builtin == QasmIr.BuiltinFunction.REAL || builtin == QasmIr.BuiltinFunction.IMAG) {
                    includes.require(CIncludes.StandardHeader.COMPLEX);
                } else {
                    includes.require(CIncludes.StandardHeader.MATH);
                }
                var cName = switch (builtin) {
                    case SIN -> "sin";
                    case COS -> "cos";
                    case TAN -> "tan";
                    case ARCSIN -> "asin";
                    case ARCCOS -> "acos";
                    case ARCTAN -> "atan";
                    case EXP -> "exp";
                    case LOG -> "log";
                    case SQRT -> "sqrt";
                    case CEILING -> "ceil";
                    case FLOOR -> "floor";
                    case REAL -> "creal";
                    case IMAG -> "cimag";
                    default -> throw new IllegalStateException("Unexpected builtin: " + builtin);
                };
                writer.write(cName);
                writeArguments(arguments);
            }
            case MOD -> {
                if (returnType == QasmIr.ScalarType.FLOAT) {
                    includes.require(CIncludes.StandardHeader.MATH);
                    writer.write("fmod");
                    writeArguments(arguments);
                } else {
                    writer.write("(");
                    emitBinaryOperand(arguments.get(0), 10, false);
                    writer.write(" % ");
                    emitBinaryOperand(arguments.get(1), 10, true);
                    writer.write(")");
                }
            }
            case SIZEOF -> emitSizeof(arguments);
            case POPCOUNT, ROTL, ROTR -> throw new QasmCodegenException(
                    "Builtin function '" + builtin.name().toLowerCase(Locale.ROOT) + "' is not supported"
            );
        }
    }

    private void emitSizeof(List<QasmIr.Expression> arguments) {
        var targetType = arguments.getFirst().type();
        if (!(targetType instanceof QasmIr.Array(_, var dimensions))) {
            throw new QasmCodegenException("sizeof on " + targetType + " is not supported");
        }
        if (arguments.size() == 1) {
            writer.write(dimensions.getFirst() + "ULL");
            return;
        }
        var dimensionExpr = arguments.get(1);
        if (dimensionExpr instanceof QasmIr.Expression.IntLiteral(var value, _)) {
            if (value.signum() < 0 || value.compareTo(BigInteger.valueOf(dimensions.size())) >= 0) {
                throw new QasmCodegenException(
                        "sizeof dimension " + value + " out of range for rank " + dimensions.size()
                );
            }
            writer.write(dimensions.get(value.intValueExact()) + "ULL");
            return;
        }
        includes.require(CIncludes.StandardHeader.STDINT);
        writer.write("((const uint64_t[]){");
        for (var i = 0; i < dimensions.size(); i++) {
            if (i > 0) {
                writer.write(", ");
            }
            writer.write(dimensions.get(i) + "ULL");
        }
        writer.write("})[");
        emit(dimensionExpr);
        writer.write("]");
    }

    private void writeArguments(List<QasmIr.Expression> arguments) {
        writer.write("(");
        for (var i = 0; i < arguments.size(); i++) {
            if (i > 0) {
                writer.write(", ");
            }
            emit(arguments.get(i));
        }
        writer.write(")");
    }

    private void emit(QasmIr.Expression.Measure measure) {
        quantum.emitMeasure(measure, this);
    }
}
