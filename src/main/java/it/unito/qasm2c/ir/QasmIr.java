package it.unito.qasm2c.ir;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public interface QasmIr {
    sealed interface Type permits ElementType, Array, ArrayReference, Qubit, QubitRegister, Void {
    }

    sealed interface ElementType extends Type permits ScalarType, BitRegister {
    }

    enum ScalarType implements ElementType {
        BOOL,
        BIT,
        INT,
        UINT,
        FLOAT,
        COMPLEX
    }

    record BitRegister(int size) implements ElementType {
        public BitRegister {
            if (size <= 0) throw new IllegalArgumentException("size must be positive");
        }
    }

    record Qubit() implements Type {
    }

    record QubitRegister(int size) implements Type {
        public QubitRegister {
            if (size <= 0) throw new IllegalArgumentException("size must be positive");
        }
    }

    record Array(ElementType elementType, List<Integer> dimensions) implements Type {
        public Array {
            Objects.requireNonNull(elementType, "elementType must not be null");
            dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions must not be null"));
            if (dimensions.isEmpty()) throw new IllegalArgumentException("dimensions must not be empty");
            for (var dimension : dimensions) {
                if (dimension == null || dimension <= 0) {
                    throw new IllegalArgumentException("array dimensions must be positive");
                }
            }
        }
    }

    record ArrayReference(
            ElementType elementType,
            List<Integer> dimensions,
            int rank,
            boolean readonly
    ) implements Type {
        public ArrayReference {
            Objects.requireNonNull(elementType, "elementType must not be null");
            dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions must not be null"));
            if (rank <= 0) {
                throw new IllegalArgumentException("array reference rank must be positive");
            }
            if (!dimensions.isEmpty()) {
                if (dimensions.size() != rank) {
                    throw new IllegalArgumentException("array reference dimensions size must match rank");
                }
                for (var dimension : dimensions) {
                    if (dimension == null || dimension <= 0) {
                        throw new IllegalArgumentException("array reference dimensions must be positive");
                    }
                }
            }
        }
    }

    record Void() implements Type {
    }

    record Variable(String name, Type type) {
        public Variable {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(type, "type must not be null");
            if (type instanceof Void) {
                throw new IllegalArgumentException("variable cannot have Void type");
            }
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    record QubitAllocation(Variable variable, int baseIndex) {
        public QubitAllocation {
            Objects.requireNonNull(variable, "variable must not be null");
            if (!(variable.type() instanceof Qubit) && !(variable.type() instanceof QubitRegister)) {
                throw new IllegalArgumentException("qubit allocation variable must have Qubit or QubitRegister type");
            }
            if (baseIndex < 0) {
                throw new IllegalArgumentException("baseIndex must be non-negative");
            }
        }

        public int size() {
            return switch (variable.type()) {
                case Qubit _ -> 1;
                case QubitRegister(var registerSize) -> registerSize;
                default -> throw new IllegalStateException("Unexpected qubit variable type: " + variable.type());
            };
        }
    }

    sealed interface Function permits BuiltinFunction, FunctionDeclaration {
        String name();
    }

    record FunctionDeclaration(
            String name,
            List<Variable> parameters,
            Optional<ElementType> returnType,
            List<Statement> body
    ) implements Function {
        public FunctionDeclaration {
            Objects.requireNonNull(name, "name must not be null");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters must not be null"));
            for (var parameter : parameters) {
                Objects.requireNonNull(parameter, "function parameter must not be null");
            }
            Objects.requireNonNull(returnType, "returnType must not be null");
            body = List.copyOf(Objects.requireNonNull(body, "body must not be null"));
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    enum BuiltinFunction implements Function {
        SIN,
        COS,
        TAN,
        ARCSIN,
        ARCCOS,
        ARCTAN,
        EXP,
        LOG,
        SQRT,
        CEILING,
        FLOOR,
        MOD,
        POPCOUNT,
        ROTL,
        ROTR,
        SIZEOF,
        REAL,
        IMAG
    }

    sealed interface Gate permits BuiltinGate, GateDeclaration {
        String name();

        int parameterCount();

        int qubitCount();
    }

    enum BuiltinGate implements Gate {
        U(3, 1),
        GLOBAL_PHASE(1, 0);

        private final int parameterCount;
        private final int qubitCount;

        BuiltinGate(int parameterCount, int qubitCount) {
            this.parameterCount = parameterCount;
            this.qubitCount = qubitCount;
        }

        @Override
        public int parameterCount() {
            return parameterCount;
        }

        @Override
        public int qubitCount() {
            return qubitCount;
        }
    }

    record GateDeclaration(
            String name,
            List<Variable> parameters,
            List<Variable> qubits,
            List<Statement> body
    ) implements Gate {
        public GateDeclaration {
            Objects.requireNonNull(name, "name must not be null");
            parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters must not be null"));
            for (var parameter : parameters) {
                Objects.requireNonNull(parameter, "gate parameter must not be null");
                if (parameter.type() != ScalarType.FLOAT) throw new IllegalArgumentException("gate parameter must have FLOAT type");
            }
            qubits = List.copyOf(Objects.requireNonNull(qubits, "qubits must not be null"));
            for (var qubit : qubits) {
                Objects.requireNonNull(qubit, "gate qubit must not be null");
                if (!(qubit.type() instanceof Qubit)) throw new IllegalArgumentException("gate qubit parameter must have Qubit type");
            }
            body = List.copyOf(Objects.requireNonNull(body, "body must not be null"));
        }

        @Override
        public int parameterCount() {
            return parameters.size();
        }

        @Override
        public int qubitCount() {
            return qubits.size();
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    sealed interface GateModifier
            permits GateModifier.Inverse, GateModifier.Power, GateModifier.Control, GateModifier.NegativeControl {
        record Inverse() implements GateModifier {
        }

        record Power(Expression exponent) implements GateModifier {
            public Power {
                Objects.requireNonNull(exponent, "exponent must not be null");
            }
        }

        record Control(int count) implements GateModifier {
            public Control {
                if (count <= 0) throw new IllegalArgumentException("control count must be positive");
            }
        }

        record NegativeControl(int count) implements GateModifier {
            public NegativeControl {
                if (count <= 0) throw new IllegalArgumentException("negative control count must be positive");
            }
        }
    }

    enum UnaryOperation {
        BIT_NOT,
        LOGICAL_NOT,
        NEGATE
    }

    enum BinaryOperation {
        POW,
        MUL,
        DIV,
        MOD,
        ADD,
        SUB,
        SHL,
        SHR,
        LT,
        LE,
        GT,
        GE,
        EQ,
        NEQ,
        BIT_AND,
        BIT_XOR,
        BIT_OR,
        LOGICAL_AND,
        LOGICAL_OR
    }

    record RangeExpression(
            Optional<Expression> start,
            Optional<Expression> step,
            Optional<Expression> end
    ) {
        public RangeExpression {
            Objects.requireNonNull(start, "start must not be null");
            Objects.requireNonNull(step, "step must not be null");
            Objects.requireNonNull(end, "end must not be null");
        }
    }

    sealed interface IndexElement permits IndexElement.Single, IndexElement.Range {
        record Single(Expression expression) implements IndexElement {
            public Single {
                Objects.requireNonNull(expression, "expression must not be null");
            }
        }

        record Range(RangeExpression range) implements IndexElement {
            public Range {
                Objects.requireNonNull(range, "range must not be null");
            }
        }
    }

    sealed interface IndexOperator permits IndexOperator.Set, IndexOperator.Items {
        record Set(List<Expression> elements) implements IndexOperator {
            public Set {
                elements = List.copyOf(Objects.requireNonNull(elements, "elements must not be null"));
                if (elements.isEmpty()) throw new IllegalArgumentException("index set elements must not be empty");
            }
        }

        record Items(List<IndexElement> items) implements IndexOperator {
            public Items {
                items = List.copyOf(Objects.requireNonNull(items, "items must not be null"));
                if (items.isEmpty()) throw new IllegalArgumentException("index items must not be empty");
            }
        }
    }

    record IndexedVariable(Variable variable, List<IndexOperator> indices) {
        public IndexedVariable {
            Objects.requireNonNull(variable, "variable must not be null");
            indices = List.copyOf(Objects.requireNonNull(indices, "indices must not be null"));
        }
    }

    record SwitchCase(List<BigInteger> values, List<Statement> body) {
        public SwitchCase {
            values = List.copyOf(Objects.requireNonNull(values, "values must not be null"));
            if (values.isEmpty()) {
                throw new IllegalArgumentException("switch case values must not be empty");
            }
            for (var value : values) {
                Objects.requireNonNull(value, "switch case value must not be null");
            }
            body = List.copyOf(Objects.requireNonNull(body, "body must not be null"));
        }
    }

    sealed interface Expression
            permits Expression.IntLiteral, Expression.FloatLiteral, Expression.ComplexLiteral,
                    Expression.BooleanLiteral, Expression.BitstringLiteral, Expression.ArrayLiteral,
                    Expression.VariableReference, Expression.Unary, Expression.Binary,
                    Expression.Cast, Expression.Index, Expression.FunctionCall, Expression.Measure {
        Type type();

        record IntLiteral(BigInteger value, ScalarType type) implements Expression {
            public IntLiteral {
                Objects.requireNonNull(value, "value must not be null");
                Objects.requireNonNull(type, "type must not be null");
                if (type != ScalarType.INT && type != ScalarType.UINT) {
                    throw new IllegalArgumentException("IntLiteral type must be INT or UINT");
                }
            }
        }

        record FloatLiteral(double value) implements Expression {
            @Override
            public Type type() {
                return ScalarType.FLOAT;
            }
        }

        record ComplexLiteral(double real, double imaginary) implements Expression {
            @Override
            public Type type() {
                return ScalarType.COMPLEX;
            }
        }

        record BooleanLiteral(boolean value) implements Expression {
            @Override
            public Type type() {
                return ScalarType.BOOL;
            }
        }

        record BitstringLiteral(String value) implements Expression {
            public BitstringLiteral {
                Objects.requireNonNull(value, "value must not be null");
                if (value.isEmpty()) throw new IllegalArgumentException("bitstring literal must not be empty");
            }

            @Override
            public Type type() {
                return new BitRegister(value.length());
            }
        }

        record ArrayLiteral(List<Expression> elements, Array type) implements Expression {
            public ArrayLiteral {
                elements = List.copyOf(Objects.requireNonNull(elements, "elements must not be null"));
                Objects.requireNonNull(type, "type must not be null");
            }
        }

        record VariableReference(Variable variable) implements Expression {
            public VariableReference {
                Objects.requireNonNull(variable, "variable must not be null");
            }

            @Override
            public Type type() {
                return variable.type();
            }
        }

        record Unary(UnaryOperation operator, Expression operand, Type type) implements Expression {
            public Unary {
                Objects.requireNonNull(operator, "operator must not be null");
                Objects.requireNonNull(operand, "operand must not be null");
                Objects.requireNonNull(type, "type must not be null");
            }
        }

        record Binary(BinaryOperation operator, Expression left, Expression right, Type type) implements Expression {
            public Binary {
                Objects.requireNonNull(operator, "operator must not be null");
                Objects.requireNonNull(left, "left must not be null");
                Objects.requireNonNull(right, "right must not be null");
                Objects.requireNonNull(type, "type must not be null");
            }
        }

        record Cast(Type targetType, Expression operand) implements Expression {
            public Cast {
                Objects.requireNonNull(targetType, "targetType must not be null");
                Objects.requireNonNull(operand, "operand must not be null");
            }

            @Override
            public Type type() {
                return targetType;
            }
        }

        record Index(Expression target, IndexOperator index, Type type) implements Expression {
            public Index {
                Objects.requireNonNull(target, "target must not be null");
                Objects.requireNonNull(index, "index must not be null");
                Objects.requireNonNull(type, "type must not be null");
            }
        }

        record FunctionCall(Function function, List<Expression> arguments, Type type) implements Expression {
            public FunctionCall {
                Objects.requireNonNull(function, "function must not be null");
                arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments must not be null"));
                Objects.requireNonNull(type, "type must not be null");
            }
        }

        record Measure(Expression target, Type type) implements Expression {
            public Measure {
                Objects.requireNonNull(target, "target must not be null");
                Objects.requireNonNull(type, "type must not be null");
                if (type != ScalarType.BIT && !(type instanceof BitRegister)) {
                    throw new IllegalArgumentException("Measure type must be BIT or BitRegister");
                }
            }
        }
    }

    sealed interface Statement
            permits Statement.VariableDeclaration, Statement.ConstantDeclaration, Statement.AliasDeclaration,
                    Statement.Assignment, Statement.ExpressionStatement,
                    Statement.GateCall, Statement.Reset,
                    Statement.Barrier,
                    Statement.If, Statement.While, Statement.Switch,
                    Statement.Break, Statement.Continue, Statement.End, Statement.Return {
        record VariableDeclaration(Variable variable, Optional<Expression> initializer) implements Statement {
            public VariableDeclaration {
                Objects.requireNonNull(variable, "variable must not be null");
                Objects.requireNonNull(initializer, "initializer must not be null");
            }
        }

        record ConstantDeclaration(Variable variable, Expression initializer) implements Statement {
            public ConstantDeclaration {
                Objects.requireNonNull(variable, "variable must not be null");
                Objects.requireNonNull(initializer, "initializer must not be null");
            }
        }

        record AliasDeclaration(Variable variable, List<Expression> values) implements Statement {
            public AliasDeclaration {
                Objects.requireNonNull(variable, "variable must not be null");
                values = List.copyOf(Objects.requireNonNull(values, "values must not be null"));
                if (values.isEmpty()) throw new IllegalArgumentException("alias values must not be empty");
            }
        }

        record Assignment(IndexedVariable target, Expression value) implements Statement {
            public Assignment {
                Objects.requireNonNull(target, "target must not be null");
                Objects.requireNonNull(value, "value must not be null");
            }
        }

        record ExpressionStatement(Expression expression) implements Statement {
            public ExpressionStatement {
                Objects.requireNonNull(expression, "expression must not be null");
            }
        }

        record GateCall(
                Gate gate,
                List<GateModifier> modifiers,
                List<Expression> arguments,
                List<Expression> operands
        ) implements Statement {
            public GateCall {
                Objects.requireNonNull(gate, "gate must not be null");
                modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers must not be null"));
                arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments must not be null"));
                operands = List.copyOf(Objects.requireNonNull(operands, "operands must not be null"));
                if (arguments.size() != gate.parameterCount()) {
                    throw new IllegalArgumentException(
                            "gate '" + gate.name() + "' expects " + gate.parameterCount()
                                    + " argument(s), got " + arguments.size()
                    );
                }
                var controlCount = 0;
                for (var modifier : modifiers) {
                    if (modifier instanceof GateModifier.Control(var count)) {
                        controlCount += count;
                    } else if (modifier instanceof GateModifier.NegativeControl(var count)) {
                        controlCount += count;
                    }
                }
                var expectedOperands = gate.qubitCount() + controlCount;
                if (operands.size() != expectedOperands) {
                    throw new IllegalArgumentException(
                            "gate '" + gate.name() + "' expects " + expectedOperands
                                    + " operand(s), got " + operands.size()
                    );
                }
            }
        }

        record Reset(Expression target) implements Statement {
            public Reset {
                Objects.requireNonNull(target, "target must not be null");
            }
        }

        record Barrier(List<Expression> targets) implements Statement {
            public Barrier {
                targets = List.copyOf(Objects.requireNonNull(targets, "targets must not be null"));
            }
        }

        record If(Expression condition, List<Statement> thenBranch, List<Statement> elseBranch) implements Statement {
            public If {
                Objects.requireNonNull(condition, "condition must not be null");
                thenBranch = List.copyOf(Objects.requireNonNull(thenBranch, "thenBranch must not be null"));
                elseBranch = List.copyOf(Objects.requireNonNull(elseBranch, "elseBranch must not be null"));
            }
        }

        record While(Expression condition, List<Statement> body) implements Statement {
            public While {
                Objects.requireNonNull(condition, "condition must not be null");
                body = List.copyOf(Objects.requireNonNull(body, "body must not be null"));
            }
        }

        record Switch(Expression target, List<SwitchCase> cases, List<Statement> defaultBranch) implements Statement {
            public Switch {
                Objects.requireNonNull(target, "target must not be null");
                cases = List.copyOf(Objects.requireNonNull(cases, "cases must not be null"));
                defaultBranch = List.copyOf(Objects.requireNonNull(defaultBranch, "defaultBranch must not be null"));
            }
        }

        record Break() implements Statement {
        }

        record Continue() implements Statement {
        }

        record End() implements Statement {
        }

        record Return(Optional<Expression> value) implements Statement {
            public Return {
                Objects.requireNonNull(value, "value must not be null");
            }
        }
    }

    record Program(
            List<QubitAllocation> qubitAllocations,
            List<Variable> inputs,
            List<Variable> outputs,
            List<GateDeclaration> gates,
            List<FunctionDeclaration> functions,
            List<Statement> statements
    ) {
        public Program {
            qubitAllocations = List.copyOf(Objects.requireNonNull(qubitAllocations, "qubitAllocations must not be null"));
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs must not be null"));
            outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs must not be null"));
            gates = List.copyOf(Objects.requireNonNull(gates, "gates must not be null"));
            functions = List.copyOf(Objects.requireNonNull(functions, "functions must not be null"));
            statements = List.copyOf(Objects.requireNonNull(statements, "statements must not be null"));
        }
    }
}
