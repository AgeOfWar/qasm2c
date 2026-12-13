package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmTokenKind.TimeUnit;
import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

public interface QasmAst {
    record Program(Optional<String> version, List<Statement> statements, SourceSpan span) {
    }

    record Annotation(String keyword, Optional<String> content, SourceSpan span) {
    }

    sealed interface Statement
            permits Block, AnnotatedStatement, Pragma, Include, DefcalGrammar,
                    QuantumDeclaration, ClassicalDeclaration, ConstDeclaration, IoDeclaration, AliasDeclaration,
                    GateDeclaration, DefDeclaration, ExternDeclaration, CalStatement, DefcalStatement,
                    GateCall, GphaseCall, Reset, Barrier, Delay, Nop,
                    BoxStatement, IfStatement, ForStatement, WhileStatement, SwitchStatement,
                    BreakStatement, ContinueStatement, EndStatement, ReturnStatement,
                    Assignment, ExpressionStatement {
        SourceSpan span();
    }

    record Block(List<Statement> statements, SourceSpan span) implements Statement {
    }

    record AnnotatedStatement(List<Annotation> annotations, Statement statement, SourceSpan span) implements Statement {
    }

    record Pragma(String content, SourceSpan span) implements Statement {
    }

    record Include(String path, SourceSpan span) implements Statement {
    }

    record DefcalGrammar(String name, SourceSpan span) implements Statement {
    }

    record QuantumDeclaration(QubitType type, String name, SourceSpan span) implements Statement {
    }

    record ClassicalDeclaration(Type type, String name, Optional<Expression> initializer, SourceSpan span) implements Statement {
    }

    record ConstDeclaration(ScalarType type, String name, Expression initializer, SourceSpan span) implements Statement {
    }

    record IoDeclaration(IoDirection direction, Type type, String name, SourceSpan span) implements Statement {
    }

    record AliasDeclaration(String name, List<Expression> values, SourceSpan span) implements Statement {
    }

    record GateDeclaration(String name, List<String> params, List<String> qubits, Block body, SourceSpan span) implements Statement {
    }

    record DefDeclaration(String name, List<Parameter> parameters, Optional<ScalarType> returnType, Block body, SourceSpan span) implements Statement {
    }

    record ExternDeclaration(String name, List<Type> parameters, Optional<ScalarType> returnType, SourceSpan span) implements Statement {
    }

    record CalStatement(Optional<String> body, SourceSpan span) implements Statement {
    }

    record DefcalStatement(
            DefcalTarget target,
            List<DefcalArgument> arguments,
            List<DefcalOperand> operands,
            Optional<ScalarType> returnType,
            Optional<String> body,
            SourceSpan span
    ) implements Statement {
    }

    record GateCall(
            List<GateModifier> modifiers,
            String name,
            List<Expression> arguments,
            Optional<Expression> duration,
            List<GateOperand> operands,
            SourceSpan span
    ) implements Statement {
    }

    record GphaseCall(
            List<GateModifier> modifiers,
            List<Expression> arguments,
            Optional<Expression> duration,
            List<GateOperand> operands,
            SourceSpan span
    ) implements Statement {
    }

    record Reset(GateOperand operand, SourceSpan span) implements Statement {
    }

    record Barrier(List<GateOperand> operands, SourceSpan span) implements Statement {
    }

    record Delay(Expression duration, List<GateOperand> operands, SourceSpan span) implements Statement {
    }

    record Nop(List<GateOperand> operands, SourceSpan span) implements Statement {
    }

    record BoxStatement(Optional<Expression> duration, Block body, SourceSpan span) implements Statement {
    }

    record IfStatement(Expression condition, Statement thenBranch, Optional<Statement> elseBranch, SourceSpan span) implements Statement {
    }

    record ForStatement(ScalarType variableType, String variableName, ForIterable iterable, Statement body, SourceSpan span) implements Statement {
    }

    record WhileStatement(Expression condition, Statement body, SourceSpan span) implements Statement {
    }

    record SwitchStatement(Expression target, List<SwitchCase> cases, SourceSpan span) implements Statement {
    }

    record BreakStatement(SourceSpan span) implements Statement {
    }

    record ContinueStatement(SourceSpan span) implements Statement {
    }

    record EndStatement(SourceSpan span) implements Statement {
    }

    record ReturnStatement(Optional<Expression> value, SourceSpan span) implements Statement {
    }

    record Assignment(IndexedIdentifier target, AssignmentOperator operator, Expression value, SourceSpan span) implements Statement {
    }

    record ExpressionStatement(Expression expression, SourceSpan span) implements Statement {
    }

    sealed interface Type permits ScalarType, QubitType, ArrayType, ArrayReferenceType {
        SourceSpan span();
    }

    sealed interface ScalarType extends Type
            permits ScalarType.Bit, ScalarType.Int, ScalarType.Uint, ScalarType.Float, ScalarType.Angle,
                    ScalarType.Bool, ScalarType.Duration, ScalarType.Stretch, ScalarType.Complex {
        record Bit(Optional<Expression> size, SourceSpan span) implements ScalarType {
        }

        record Int(Optional<Expression> size, SourceSpan span) implements ScalarType {
        }

        record Uint(Optional<Expression> size, SourceSpan span) implements ScalarType {
        }

        record Float(Optional<Expression> size, SourceSpan span) implements ScalarType {
        }

        record Angle(Optional<Expression> size, SourceSpan span) implements ScalarType {
        }

        record Bool(SourceSpan span) implements ScalarType {
        }

        record Duration(SourceSpan span) implements ScalarType {
        }

        record Stretch(SourceSpan span) implements ScalarType {
        }

        record Complex(Optional<ScalarType> baseType, SourceSpan span) implements ScalarType {
        }
    }

    record QubitType(Optional<Expression> size, SourceSpan span) implements Type {
    }

    record ArrayType(ScalarType elementType, List<Expression> dimensions, SourceSpan span) implements Type {
    }

    enum ArrayMutability {
        READONLY,
        MUTABLE
    }

    sealed interface ArrayRefDimensions permits ArrayRefDimensions.Explicit, ArrayRefDimensions.Dim {
        SourceSpan span();

        record Explicit(List<Expression> dimensions, SourceSpan span) implements ArrayRefDimensions {
        }

        record Dim(Expression count, SourceSpan span) implements ArrayRefDimensions {
        }
    }

    record ArrayReferenceType(
            ArrayMutability mutability,
            ScalarType elementType,
            ArrayRefDimensions dimensions,
            SourceSpan span
    ) implements Type {
    }

    enum IoDirection {
        INPUT,
        OUTPUT
    }

    record Parameter(Type type, String name, SourceSpan span) {
    }

    sealed interface GateModifier
            permits GateModifier.Inv, GateModifier.Pow, GateModifier.Ctrl, GateModifier.Negctrl {
        SourceSpan span();

        record Inv(SourceSpan span) implements GateModifier {
        }

        record Pow(Expression exponent, SourceSpan span) implements GateModifier {
        }

        record Ctrl(Optional<Expression> count, SourceSpan span) implements GateModifier {
        }

        record Negctrl(Optional<Expression> count, SourceSpan span) implements GateModifier {
        }
    }

    record RangeExpression(Optional<Expression> start, Optional<Expression> step, Optional<Expression> end, SourceSpan span) {
    }

    sealed interface IndexElement permits IndexElement.Expr, IndexElement.Range {
        SourceSpan span();

        record Expr(Expression expression, SourceSpan span) implements IndexElement {
        }

        record Range(RangeExpression range, SourceSpan span) implements IndexElement {
        }
    }

    sealed interface IndexOperator permits IndexOperator.Set, IndexOperator.Items {
        SourceSpan span();

        record Set(List<Expression> elements, SourceSpan span) implements IndexOperator {
        }

        record Items(List<IndexElement> items, SourceSpan span) implements IndexOperator {
        }
    }

    record IndexedIdentifier(String name, List<IndexOperator> indices, SourceSpan span) {
    }

    sealed interface GateOperand permits GateOperand.Indexed, GateOperand.HardwareQubit {
        SourceSpan span();

        record Indexed(IndexedIdentifier identifier, SourceSpan span) implements GateOperand {
        }

        record HardwareQubit(String value, SourceSpan span) implements GateOperand {
        }
    }

    sealed interface ForIterable permits ForIterable.Set, ForIterable.Range, ForIterable.Expr {
        SourceSpan span();

        record Set(List<Expression> elements, SourceSpan span) implements ForIterable {
        }

        record Range(RangeExpression range, SourceSpan span) implements ForIterable {
        }

        record Expr(Expression expression, SourceSpan span) implements ForIterable {
        }
    }

    sealed interface SwitchCase permits SwitchCase.Case, SwitchCase.Default {
        SourceSpan span();

        record Case(List<Expression> values, Block body, SourceSpan span) implements SwitchCase {
        }

        record Default(Block body, SourceSpan span) implements SwitchCase {
        }
    }

    sealed interface DefcalTarget
            permits DefcalTarget.Measure, DefcalTarget.Reset, DefcalTarget.Delay, DefcalTarget.Gate {
        SourceSpan span();

        record Measure(SourceSpan span) implements DefcalTarget {
        }

        record Reset(SourceSpan span) implements DefcalTarget {
        }

        record Delay(SourceSpan span) implements DefcalTarget {
        }

        record Gate(String name, SourceSpan span) implements DefcalTarget {
        }
    }

    sealed interface DefcalArgument permits DefcalArgument.Expr, DefcalArgument.Param {
        SourceSpan span();

        record Expr(Expression expression, SourceSpan span) implements DefcalArgument {
        }

        record Param(Parameter parameter, SourceSpan span) implements DefcalArgument {
        }
    }

    sealed interface DefcalOperand permits DefcalOperand.HardwareQubit, DefcalOperand.Identifier {
        SourceSpan span();

        record HardwareQubit(String value, SourceSpan span) implements DefcalOperand {
        }

        record Identifier(String name, SourceSpan span) implements DefcalOperand {
        }
    }

    sealed interface Expression
            permits Expression.IntLiteral, Expression.FloatLiteral, Expression.ImaginaryLiteral,
                    Expression.BooleanLiteral, Expression.BitstringLiteral, Expression.TimingLiteral,
                    Expression.HardwareQubit, Expression.Identifier, Expression.Unary, Expression.Binary,
                    Expression.Index, Expression.FunctionCall, Expression.Cast, Expression.DurationOf,
                    Expression.ArrayLiteral, Expression.Measure, Expression.QuantumCall {
        SourceSpan span();

        record IntLiteral(BigInteger value, SourceSpan span) implements Expression {
        }

        record FloatLiteral(double value, SourceSpan span) implements Expression {
        }

        record ImaginaryLiteral(double value, SourceSpan span) implements Expression {
        }

        record BooleanLiteral(boolean value, SourceSpan span) implements Expression {
        }

        record BitstringLiteral(String value, SourceSpan span) implements Expression {
        }

        record TimingLiteral(double value, TimeUnit unit, SourceSpan span) implements Expression {
        }

        record HardwareQubit(String value, SourceSpan span) implements Expression {
        }

        record Identifier(String name, SourceSpan span) implements Expression {
        }

        record Unary(UnaryOperation operator, Expression operand, SourceSpan span) implements Expression {
        }

        record Binary(BinaryOperation operator, Expression left, Expression right, SourceSpan span) implements Expression {
        }

        record Index(Expression target, IndexOperator index, SourceSpan span) implements Expression {
        }

        record FunctionCall(String name, List<Expression> arguments, SourceSpan span) implements Expression {
        }

        record Cast(Type targetType, Expression operand, SourceSpan span) implements Expression {
        }

        record DurationOf(Block body, SourceSpan span) implements Expression {
        }

        record ArrayLiteral(List<Expression> elements, SourceSpan span) implements Expression {
        }

        record Measure(GateOperand operand, SourceSpan span) implements Expression {
        }

        record QuantumCall(String name, List<Expression> arguments, List<GateOperand> operands, SourceSpan span) implements Expression {
        }
    }

    enum UnaryOperation {
        BIT_NOT,
        LOGICAL_NOT,
        NEGATE,
        PLUS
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

    enum AssignmentOperator {
        ASSIGN,
        ADD_ASSIGN,
        SUB_ASSIGN,
        MUL_ASSIGN,
        DIV_ASSIGN,
        MOD_ASSIGN,
        BIT_AND_ASSIGN,
        BIT_OR_ASSIGN,
        BIT_XOR_ASSIGN,
        SHL_ASSIGN,
        SHR_ASSIGN,
        POW_ASSIGN
    }
}
