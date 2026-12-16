package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.parser.QasmAstWalker;
import it.unito.qasm2c.semantic.Symbol.*;
import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class ConstEvaluator {
    private static final Map<String, Double> BUILTIN_CONSTANT_VALUES = Map.of(
            "pi", Math.PI,
            "\u03C0", Math.PI,
            "tau", 2.0 * Math.PI,
            "\u03C4", 2.0 * Math.PI,
            "euler", Math.E,
            "\u2107", Math.E
    );

    public ConstEvaluator() {
    }

    public ConstEvaluation evaluate(Program program, SymbolResolution symbols) {
        Objects.requireNonNull(program, "program must not be null");
        Objects.requireNonNull(symbols, "symbols must not be null");
        var walker = new EvalWalker(symbols.resolvedSymbols());
        walker.walk(program);
        return new ConstEvaluation(walker.expressionValues, walker.symbolValues);
    }

    private static final class EvalWalker implements QasmAstWalker {
        private final Map<Object, Symbol> resolvedSymbols;
        private final IdentityHashMap<Expression, ConstValue> expressionValues = new IdentityHashMap<>();
        private final IdentityHashMap<Symbol, ConstValue> symbolValues = new IdentityHashMap<>();

        private EvalWalker(Map<Object, Symbol> resolvedSymbols) {
            this.resolvedSymbols = resolvedSymbols;
        }

        @Override
        public void walk(Expression expression) {
            QasmAstWalker.super.walk(expression);
            tryEvalConst(expression);
        }

        @Override
        public void visit(ConstDeclaration decl) {
            walk(decl.type());
            var init = decl.initializer();
            walk(init);
            var sym = resolvedSymbols.get(decl);
            if (sym != null) {
                var val = expressionValues.get(init);
                if (val != null) {
                    var coerced = coerceConstToType(val, decl.type(), init.span());
                    symbolValues.put(sym, coerced);
                    expressionValues.put(init, coerced);
                }
            }
        }

        private Optional<BigInteger> tryEvalConstInt(Expression expr) {
            return tryEvalConst(expr).flatMap(c -> switch (c) {
                case ConstValue.IntVal(var v) -> Optional.of(v);
                default -> Optional.empty();
            });
        }

        private Optional<ConstValue> tryEvalConst(Expression expr) {
            var cached = expressionValues.get(expr);
            if (cached != null) {
                return Optional.of(cached);
            }
            var computed = evalConstUncached(expr);
            computed.ifPresent(v -> expressionValues.put(expr, v));
            return computed;
        }

        private Optional<ConstValue> evalConstUncached(Expression expr) {
            return switch (expr) {
                case Expression.IntLiteral(var value, _) -> Optional.of(new ConstValue.IntVal(value));
                case Expression.FloatLiteral(var value, _) -> Optional.of(new ConstValue.FloatVal(value));
                case Expression.ImaginaryLiteral(var value, _) -> Optional.of(new ConstValue.ComplexVal(0.0, value));
                case Expression.BooleanLiteral(var value, _) -> Optional.of(new ConstValue.BoolVal(value));
                case Expression.Identifier id -> {
                    var sym = resolvedSymbols.get(id);
                    if (sym instanceof VariableSymbol v && v.kind() == VariableKind.CONST) {
                        var builtin = BUILTIN_CONSTANT_VALUES.get(v.name());
                        if (builtin != null && v.span().equals(SymbolTable.BUILTIN_SPAN)) {
                            yield Optional.of(new ConstValue.FloatVal(builtin));
                        }
                        yield Optional.ofNullable(symbolValues.get(v));
                    }
                    yield Optional.empty();
                }
                case Expression.Unary(var op, var operand, var _) -> {
                    var inner = tryEvalConst(operand);
                    if (inner.isEmpty()) yield Optional.empty();
                    yield evalUnaryConst(op, inner.get());
                }
                case Expression.Binary(var op, var left, var right, var span) -> {
                    var lv = tryEvalConst(left);
                    var rv = tryEvalConst(right);
                    if (lv.isEmpty() || rv.isEmpty()) yield Optional.empty();
                    yield evalBinaryConst(op, lv.get(), rv.get(), span);
                }
                case Expression.Cast(var astType, var operand, var span) -> {
                    var inner = tryEvalConst(operand);
                    if (inner.isEmpty()) yield Optional.empty();
                    yield Optional.of(coerceConstToType(inner.get(), astType, span));
                }
                case Expression.FunctionCall fnCall -> evalBuiltinCallConst(fnCall);
                default -> Optional.empty();
            };
        }

        private Optional<ConstValue> evalUnaryConst(UnaryOperation op, ConstValue val) {
            return switch (op) {
                case PLUS -> Optional.of(val);
                case NEGATE -> switch (val) {
                    case ConstValue.IntVal(var v) -> Optional.of(new ConstValue.IntVal(v.negate()));
                    case ConstValue.FloatVal(var v) -> Optional.of(new ConstValue.FloatVal(-v));
                    case ConstValue.ComplexVal(var r, var i) -> Optional.of(new ConstValue.ComplexVal(-r, -i));
                    case ConstValue.BoolVal _ -> Optional.empty();
                };
                case BIT_NOT -> switch (val) {
                    case ConstValue.IntVal(var v) -> Optional.of(new ConstValue.IntVal(v.not()));
                    default -> Optional.empty();
                };
                case LOGICAL_NOT -> switch (val) {
                    case ConstValue.BoolVal(var b) -> Optional.of(new ConstValue.BoolVal(!b));
                    case ConstValue.IntVal(var v) -> Optional.of(new ConstValue.BoolVal(v.signum() == 0));
                    default -> Optional.empty();
                };
            };
        }

        private Optional<ConstValue> evalBinaryConst(
                BinaryOperation op,
                ConstValue left,
                ConstValue right,
                SourceSpan span
        ) {
            return switch (op) {
                case ADD, SUB, MUL, DIV, POW -> evalArithmeticConst(op, left, right, span);
                case MOD -> {
                    if (left instanceof ConstValue.IntVal(var a) && right instanceof ConstValue.IntVal(var b)) {
                        if (b.signum() == 0) {
                            throw new QasmSemanticException("Modulo by zero in constant expression", span);
                        }
                        yield Optional.of(new ConstValue.IntVal(a.remainder(b)));
                    }
                    var da = asFiniteDouble(left);
                    var db = asFiniteDouble(right);
                    if (da.isEmpty() || db.isEmpty()) yield Optional.empty();
                    if (db.get() == 0.0) {
                        throw new QasmSemanticException("Modulo by zero in constant expression", span);
                    }
                    yield Optional.of(finiteFloat(da.get() % db.get(), span));
                }
                case SHL, SHR -> {
                    if (!(left instanceof ConstValue.IntVal(var a)) || !(right instanceof ConstValue.IntVal(var b))) {
                        yield Optional.empty();
                    }
                    if (b.signum() < 0) {
                        throw new QasmSemanticException("Negative shift count in constant expression", span);
                    }
                    if (b.compareTo(BigInteger.valueOf(4096)) > 0) {
                        yield Optional.empty();
                    }
                    var shift = b.intValueExact();
                    yield Optional.of(new ConstValue.IntVal(op == BinaryOperation.SHL ? a.shiftLeft(shift) : a.shiftRight(shift)));
                }
                case BIT_AND, BIT_XOR, BIT_OR -> {
                    if (left instanceof ConstValue.BoolVal(var a) && right instanceof ConstValue.BoolVal(var b)) {
                        var res = switch (op) {
                            case BIT_AND -> a & b;
                            case BIT_XOR -> a ^ b;
                            case BIT_OR -> a | b;
                            default -> throw new IllegalStateException();
                        };
                        yield Optional.of(new ConstValue.BoolVal(res));
                    }
                    if (left instanceof ConstValue.IntVal(var a) && right instanceof ConstValue.IntVal(var b)) {
                        var res = switch (op) {
                            case BIT_AND -> a.and(b);
                            case BIT_XOR -> a.xor(b);
                            case BIT_OR -> a.or(b);
                            default -> throw new IllegalStateException();
                        };
                        yield Optional.of(new ConstValue.IntVal(res));
                    }
                    yield Optional.empty();
                }
                case LT, LE, GT, GE -> {
                    int cmp;
                    if (left instanceof ConstValue.IntVal(var a) && right instanceof ConstValue.IntVal(var b)) {
                        cmp = a.compareTo(b);
                    } else {
                        var da = asFiniteDouble(left);
                        var db = asFiniteDouble(right);
                        if (da.isEmpty() || db.isEmpty()) yield Optional.empty();
                        cmp = Double.compare(da.get(), db.get());
                    }
                    var res = switch (op) {
                        case LT -> cmp < 0;
                        case LE -> cmp <= 0;
                        case GT -> cmp > 0;
                        case GE -> cmp >= 0;
                        default -> throw new IllegalStateException();
                    };
                    yield Optional.of(new ConstValue.BoolVal(res));
                }
                case EQ, NEQ -> {
                    boolean eq;
                    if (left instanceof ConstValue.IntVal(var a) && right instanceof ConstValue.IntVal(var b)) {
                        eq = a.equals(b);
                    } else if (left instanceof ConstValue.BoolVal(var a) && right instanceof ConstValue.BoolVal(var b)) {
                        eq = a == b;
                    } else if (left instanceof ConstValue.ComplexVal || right instanceof ConstValue.ComplexVal) {
                        var ca = asComplex(left);
                        var cb = asComplex(right);
                        if (ca.isEmpty() || cb.isEmpty()) yield Optional.empty();
                        eq = ca.get().real() == cb.get().real() && ca.get().imag() == cb.get().imag();
                    } else {
                        var da = asFiniteDouble(left);
                        var db = asFiniteDouble(right);
                        if (da.isEmpty() || db.isEmpty()) yield Optional.empty();
                        eq = da.get().doubleValue() == db.get().doubleValue();
                    }
                    yield Optional.of(new ConstValue.BoolVal(op == BinaryOperation.EQ ? eq : !eq));
                }
                case LOGICAL_AND, LOGICAL_OR -> {
                    var ba = asBool(left);
                    var bb = asBool(right);
                    if (ba.isEmpty() || bb.isEmpty()) yield Optional.empty();
                    var res = op == BinaryOperation.LOGICAL_AND ? (ba.get() && bb.get()) : (ba.get() || bb.get());
                    yield Optional.of(new ConstValue.BoolVal(res));
                }
            };
        }

        private Optional<ConstValue> evalArithmeticConst(
                BinaryOperation op,
                ConstValue left,
                ConstValue right,
                SourceSpan span
        ) {
            if (left instanceof ConstValue.ComplexVal || right instanceof ConstValue.ComplexVal) {
                var ca = asComplex(left);
                var cb = asComplex(right);
                if (ca.isEmpty() || cb.isEmpty()) return Optional.empty();
                var a = ca.get();
                var b = cb.get();
                return switch (op) {
                    case ADD -> Optional.of(finiteComplex(a.real() + b.real(), a.imag() + b.imag(), span));
                    case SUB -> Optional.of(finiteComplex(a.real() - b.real(), a.imag() - b.imag(), span));
                    case MUL -> Optional.of(finiteComplex(
                            a.real() * b.real() - a.imag() * b.imag(),
                            a.real() * b.imag() + a.imag() * b.real(),
                            span
                    ));
                    case DIV -> {
                        var denom = b.real() * b.real() + b.imag() * b.imag();
                        if (denom == 0.0) {
                            throw new QasmSemanticException("Division by zero in constant expression", span);
                        }
                        yield Optional.of(finiteComplex(
                                (a.real() * b.real() + a.imag() * b.imag()) / denom,
                                (a.imag() * b.real() - a.real() * b.imag()) / denom,
                                span
                        ));
                    }
                    default -> Optional.empty();
                };
            }

            if (left instanceof ConstValue.IntVal(var a) && right instanceof ConstValue.IntVal(var b)) {
                return switch (op) {
                    case ADD -> Optional.of(new ConstValue.IntVal(a.add(b)));
                    case SUB -> Optional.of(new ConstValue.IntVal(a.subtract(b)));
                    case MUL -> Optional.of(new ConstValue.IntVal(a.multiply(b)));
                    case DIV -> {
                        if (b.signum() == 0) {
                            throw new QasmSemanticException("Division by zero in constant expression", span);
                        }
                        yield Optional.of(new ConstValue.IntVal(a.divide(b)));
                    }
                    case POW -> {
                        if (b.signum() >= 0 && b.compareTo(BigInteger.valueOf(1024)) <= 0) {
                            yield Optional.of(new ConstValue.IntVal(a.pow(b.intValueExact())));
                        }
                        yield Optional.of(finiteFloat(Math.pow(a.doubleValue(), b.doubleValue()), span));
                    }
                    default -> Optional.empty();
                };
            }

            var da = asFiniteDouble(left);
            var db = asFiniteDouble(right);
            if (da.isEmpty() || db.isEmpty()) return Optional.empty();
            return switch (op) {
                case ADD -> Optional.of(finiteFloat(da.get() + db.get(), span));
                case SUB -> Optional.of(finiteFloat(da.get() - db.get(), span));
                case MUL -> Optional.of(finiteFloat(da.get() * db.get(), span));
                case DIV -> {
                    if (db.get() == 0.0) {
                        throw new QasmSemanticException("Division by zero in constant expression", span);
                    }
                    yield Optional.of(finiteFloat(da.get() / db.get(), span));
                }
                case POW -> Optional.of(finiteFloat(Math.pow(da.get(), db.get()), span));
                default -> Optional.empty();
            };
        }

        private Optional<ConstValue> evalBuiltinCallConst(Expression.FunctionCall fnCall) {
            var sym = resolvedSymbols.get(fnCall);
            if (!(sym instanceof FunctionSymbol.Builtin(var name, _))) {
                return Optional.empty();
            }
            if (name.equals("sizeof")) {
                return evalSizeofConst(fnCall);
            }
            if (name.equals("real") || name.equals("imag")) {
                if (fnCall.arguments().size() != 1) return Optional.empty();
                var argConst = tryEvalConst(fnCall.arguments().getFirst());
                if (argConst.isEmpty()) return Optional.empty();
                var complex = asComplex(argConst.get());
                if (complex.isEmpty()) return Optional.empty();
                return Optional.of(finiteFloat(name.equals("real") ? complex.get().real() : complex.get().imag(), fnCall.span()));
            }
            if (name.equals("popcount")) {
                if (fnCall.arguments().size() != 1) return Optional.empty();
                var argConst = tryEvalConstInt(fnCall.arguments().getFirst());
                if (argConst.isPresent() && argConst.get().signum() >= 0) {
                    return Optional.of(new ConstValue.IntVal(BigInteger.valueOf(argConst.get().bitCount())));
                }
                return Optional.empty();
            }
            if (name.equals("mod")) {
                if (fnCall.arguments().size() != 2) return Optional.empty();
                var lv = tryEvalConst(fnCall.arguments().get(0));
                var rv = tryEvalConst(fnCall.arguments().get(1));
                if (lv.isEmpty() || rv.isEmpty()) return Optional.empty();
                return evalBinaryConst(BinaryOperation.MOD, lv.get(), rv.get(), fnCall.span());
            }

            if (fnCall.arguments().size() != 1) return Optional.empty();
            var argConst = tryEvalConst(fnCall.arguments().getFirst()).flatMap(ConstEvaluator::asFiniteDouble);
            if (argConst.isEmpty()) return Optional.empty();
            var x = argConst.get();
            var result = switch (name) {
                case "sin" -> Math.sin(x);
                case "cos" -> Math.cos(x);
                case "tan" -> Math.tan(x);
                case "arcsin" -> Math.asin(x);
                case "arccos" -> Math.acos(x);
                case "arctan" -> Math.atan(x);
                case "exp" -> Math.exp(x);
                case "log" -> Math.log(x);
                case "sqrt" -> Math.sqrt(x);
                case "ceiling" -> Math.ceil(x);
                case "floor" -> Math.floor(x);
                default -> Double.NaN;
            };
            if (!Double.isFinite(result)) {
                return Optional.empty();
            }
            return Optional.of(new ConstValue.FloatVal(result));
        }

        private Optional<ConstValue> evalSizeofConst(Expression.FunctionCall fnCall) {
            if (fnCall.arguments().isEmpty() || fnCall.arguments().size() > 2) {
                return Optional.empty();
            }
            if (!(fnCall.arguments().getFirst() instanceof Expression.Identifier id)) {
                return Optional.empty();
            }
            if (!(resolvedSymbols.get(id) instanceof VariableSymbol v)) {
                return Optional.empty();
            }
            List<Expression> dims = switch (v.type()) {
                case ArrayType(_, var d, _) -> d;
                case ArrayReferenceType(_, _, ArrayRefDimensions.Explicit(var d, _), _) -> d;
                default -> List.of();
            };
            if (dims.isEmpty()) {
                return Optional.empty();
            }
            int dimIndex;
            if (fnCall.arguments().size() == 1) {
                dimIndex = 0;
            } else {
                var dimVal = tryEvalConstInt(fnCall.arguments().get(1));
                if (dimVal.isEmpty()
                        || dimVal.get().signum() < 0
                        || dimVal.get().compareTo(BigInteger.valueOf(dims.size())) >= 0) {
                    return Optional.empty();
                }
                dimIndex = dimVal.get().intValueExact();
            }
            return tryEvalConstInt(dims.get(dimIndex))
                    .filter(d -> d.signum() > 0 && d.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) <= 0)
                    .map(ConstValue.IntVal::new);
        }

        private ConstValue coerceConstToType(ConstValue value, Type targetType, SourceSpan span) {
            return switch (targetType) {
                case ScalarType.Bool _ -> switch (value) {
                    case ConstValue.BoolVal _ -> value;
                    case ConstValue.IntVal(var v) -> new ConstValue.BoolVal(v.signum() != 0);
                    case ConstValue.FloatVal(var v) -> new ConstValue.BoolVal(v != 0.0);
                    case ConstValue.ComplexVal(var r, var i) -> new ConstValue.BoolVal(r != 0.0 || i != 0.0);
                };
                case ScalarType.Int _, ScalarType.Uint _, ScalarType.Bit _ -> switch (value) {
                    case ConstValue.IntVal _ -> value;
                    case ConstValue.BoolVal(var b) -> new ConstValue.IntVal(b ? BigInteger.ONE : BigInteger.ZERO);
                    case ConstValue.FloatVal(var v) -> new ConstValue.IntVal(BigInteger.valueOf((long) v));
                    case ConstValue.ComplexVal(var r, _) -> new ConstValue.IntVal(BigInteger.valueOf((long) r));
                };
                case ScalarType.Float _, ScalarType.Angle _ -> switch (value) {
                    case ConstValue.FloatVal _ -> value;
                    case ConstValue.IntVal(var v) -> finiteFloat(v.doubleValue(), span);
                    case ConstValue.BoolVal(var b) -> new ConstValue.FloatVal(b ? 1.0 : 0.0);
                    case ConstValue.ComplexVal(var r, _) -> new ConstValue.FloatVal(r);
                };
                case ScalarType.Complex _ -> asComplex(value).orElseThrow();
                default -> value;
            };
        }
    }

    private static Optional<Double> asFiniteDouble(ConstValue value) {
        var d = switch (value) {
            case ConstValue.IntVal(var v) -> v.doubleValue();
            case ConstValue.FloatVal(var v) -> v;
            case ConstValue.BoolVal(var b) -> b ? 1.0 : 0.0;
            case ConstValue.ComplexVal _ -> Double.NaN;
        };
        return Double.isFinite(d) ? Optional.of(d) : Optional.empty();
    }

    private static Optional<ConstValue.ComplexVal> asComplex(ConstValue value) {
        return switch (value) {
            case ConstValue.ComplexVal c -> Optional.of(c);
            case ConstValue.FloatVal(var v) -> Optional.of(new ConstValue.ComplexVal(v, 0.0));
            case ConstValue.IntVal(var v) -> Optional.of(new ConstValue.ComplexVal(v.doubleValue(), 0.0));
            case ConstValue.BoolVal(var b) -> Optional.of(new ConstValue.ComplexVal(b ? 1.0 : 0.0, 0.0));
        };
    }

    private static Optional<Boolean> asBool(ConstValue value) {
        return switch (value) {
            case ConstValue.BoolVal(var b) -> Optional.of(b);
            case ConstValue.IntVal(var v) -> Optional.of(v.signum() != 0);
            default -> Optional.empty();
        };
    }

    private static ConstValue.FloatVal finiteFloat(double value, SourceSpan span) {
        if (!Double.isFinite(value)) {
            throw new QasmSemanticException("Non-finite floating-point constant", span);
        }
        return new ConstValue.FloatVal(value);
    }

    private static ConstValue.ComplexVal finiteComplex(double real, double imag, SourceSpan span) {
        if (!Double.isFinite(real) || !Double.isFinite(imag)) {
            throw new QasmSemanticException("Non-finite complex constant", span);
        }
        return new ConstValue.ComplexVal(real, imag);
    }
}
