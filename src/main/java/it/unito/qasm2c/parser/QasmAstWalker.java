package it.unito.qasm2c.parser;

import it.unito.qasm2c.parser.QasmAst.*;

import java.util.Objects;

public interface QasmAstWalker {
    default void walk(Program program) {
        Objects.requireNonNull(program, "program must not be null");
        visit(program);
    }

    default void walk(Statement statement) {
        Objects.requireNonNull(statement, "statement must not be null");
        switch (statement) {
            case Block block -> visit(block);
            case AnnotatedStatement annotated -> visit(annotated);
            case Pragma pragma -> visit(pragma);
            case Include include -> visit(include);
            case DefcalGrammar defcalGrammar -> visit(defcalGrammar);
            case QuantumDeclaration quantumDeclaration -> visit(quantumDeclaration);
            case ClassicalDeclaration classicalDeclaration -> visit(classicalDeclaration);
            case ConstDeclaration constDeclaration -> visit(constDeclaration);
            case IoDeclaration ioDeclaration -> visit(ioDeclaration);
            case AliasDeclaration aliasDeclaration -> visit(aliasDeclaration);
            case GateDeclaration gateDeclaration -> visit(gateDeclaration);
            case DefDeclaration defDeclaration -> visit(defDeclaration);
            case ExternDeclaration externDeclaration -> visit(externDeclaration);
            case CalStatement calStatement -> visit(calStatement);
            case DefcalStatement defcalStatement -> visit(defcalStatement);
            case GateCall gateCall -> visit(gateCall);
            case GphaseCall gphaseCall -> visit(gphaseCall);
            case Reset reset -> visit(reset);
            case Barrier barrier -> visit(barrier);
            case Delay delay -> visit(delay);
            case Nop nop -> visit(nop);
            case BoxStatement boxStatement -> visit(boxStatement);
            case IfStatement ifStatement -> visit(ifStatement);
            case ForStatement forStatement -> visit(forStatement);
            case WhileStatement whileStatement -> visit(whileStatement);
            case SwitchStatement switchStatement -> visit(switchStatement);
            case BreakStatement breakStatement -> visit(breakStatement);
            case ContinueStatement continueStatement -> visit(continueStatement);
            case EndStatement endStatement -> visit(endStatement);
            case ReturnStatement returnStatement -> visit(returnStatement);
            case Assignment assignment -> visit(assignment);
            case ExpressionStatement expressionStatement -> visit(expressionStatement);
        }
    }

    default void walk(Expression expression) {
        Objects.requireNonNull(expression, "expression must not be null");
        switch (expression) {
            case Expression.IntLiteral intLiteral -> visit(intLiteral);
            case Expression.FloatLiteral floatLiteral -> visit(floatLiteral);
            case Expression.ImaginaryLiteral imaginaryLiteral -> visit(imaginaryLiteral);
            case Expression.BooleanLiteral booleanLiteral -> visit(booleanLiteral);
            case Expression.BitstringLiteral bitstringLiteral -> visit(bitstringLiteral);
            case Expression.TimingLiteral timingLiteral -> visit(timingLiteral);
            case Expression.HardwareQubit hardwareQubit -> visit(hardwareQubit);
            case Expression.Identifier identifier -> visit(identifier);
            case Expression.Unary unary -> visit(unary);
            case Expression.Binary binary -> visit(binary);
            case Expression.Index index -> visit(index);
            case Expression.FunctionCall functionCall -> visit(functionCall);
            case Expression.Cast cast -> visit(cast);
            case Expression.DurationOf durationOf -> visit(durationOf);
            case Expression.ArrayLiteral arrayLiteral -> visit(arrayLiteral);
            case Expression.Measure measure -> visit(measure);
            case Expression.QuantumCall quantumCall -> visit(quantumCall);
        }
    }

    default void walk(Type type) {
        Objects.requireNonNull(type, "type must not be null");
        switch (type) {
            case ScalarType.Bit bit -> visit(bit);
            case ScalarType.Int intType -> visit(intType);
            case ScalarType.Uint uint -> visit(uint);
            case ScalarType.Float floatType -> visit(floatType);
            case ScalarType.Angle angle -> visit(angle);
            case ScalarType.Bool bool -> visit(bool);
            case ScalarType.Duration duration -> visit(duration);
            case ScalarType.Stretch stretch -> visit(stretch);
            case ScalarType.Complex complex -> visit(complex);
            case QubitType qubitType -> visit(qubitType);
            case ArrayType arrayType -> visit(arrayType);
            case ArrayReferenceType arrayReferenceType -> visit(arrayReferenceType);
        }
    }

    default void walk(ArrayRefDimensions dimensions) {
        Objects.requireNonNull(dimensions, "dimensions must not be null");
        switch (dimensions) {
            case ArrayRefDimensions.Explicit explicit -> visit(explicit);
            case ArrayRefDimensions.Dim dim -> visit(dim);
        }
    }

    default void walk(GateModifier modifier) {
        Objects.requireNonNull(modifier, "modifier must not be null");
        switch (modifier) {
            case GateModifier.Inv inv -> visit(inv);
            case GateModifier.Pow pow -> visit(pow);
            case GateModifier.Ctrl ctrl -> visit(ctrl);
            case GateModifier.Negctrl negctrl -> visit(negctrl);
        }
    }

    default void walk(GateOperand operand) {
        Objects.requireNonNull(operand, "operand must not be null");
        switch (operand) {
            case GateOperand.Indexed indexed -> visit(indexed);
            case GateOperand.HardwareQubit hardwareQubit -> visit(hardwareQubit);
        }
    }

    default void walk(IndexOperator indexOperator) {
        Objects.requireNonNull(indexOperator, "indexOperator must not be null");
        switch (indexOperator) {
            case IndexOperator.Set set -> visit(set);
            case IndexOperator.Items items -> visit(items);
        }
    }

    default void walk(IndexElement element) {
        Objects.requireNonNull(element, "element must not be null");
        switch (element) {
            case IndexElement.Expr expr -> visit(expr);
            case IndexElement.Range range -> visit(range);
        }
    }

    default void walk(ForIterable iterable) {
        Objects.requireNonNull(iterable, "iterable must not be null");
        switch (iterable) {
            case ForIterable.Set set -> visit(set);
            case ForIterable.Range range -> visit(range);
            case ForIterable.Expr expr -> visit(expr);
        }
    }

    default void walk(SwitchCase switchCase) {
        Objects.requireNonNull(switchCase, "switchCase must not be null");
        switch (switchCase) {
            case SwitchCase.Case caseItem -> visit(caseItem);
            case SwitchCase.Default defaultItem -> visit(defaultItem);
        }
    }

    default void walk(DefcalTarget target) {
        Objects.requireNonNull(target, "target must not be null");
        switch (target) {
            case DefcalTarget.Measure measure -> visit(measure);
            case DefcalTarget.Reset reset -> visit(reset);
            case DefcalTarget.Delay delay -> visit(delay);
            case DefcalTarget.Gate gate -> visit(gate);
        }
    }

    default void walk(DefcalArgument argument) {
        Objects.requireNonNull(argument, "argument must not be null");
        switch (argument) {
            case DefcalArgument.Expr expr -> visit(expr);
            case DefcalArgument.Param param -> visit(param);
        }
    }

    default void walk(DefcalOperand operand) {
        Objects.requireNonNull(operand, "operand must not be null");
        switch (operand) {
            case DefcalOperand.HardwareQubit hardwareQubit -> visit(hardwareQubit);
            case DefcalOperand.Identifier identifier -> visit(identifier);
        }
    }

    default void visit(Program program) {
        for (var statement : program.statements()) {
            walk(statement);
        }
    }

    default void visit(Annotation annotation) {
    }

    default void visit(Block block) {
        for (var statement : block.statements()) {
            walk(statement);
        }
    }

    default void visit(AnnotatedStatement annotatedStatement) {
        for (var annotation : annotatedStatement.annotations()) {
            visit(annotation);
        }
        walk(annotatedStatement.statement());
    }

    default void visit(Pragma pragma) {
    }

    default void visit(Include include) {
    }

    default void visit(DefcalGrammar defcalGrammar) {
    }

    default void visit(QuantumDeclaration quantumDeclaration) {
        walk(quantumDeclaration.type());
    }

    default void visit(ClassicalDeclaration classicalDeclaration) {
        walk(classicalDeclaration.type());
        classicalDeclaration.initializer().ifPresent(this::walk);
    }

    default void visit(ConstDeclaration constDeclaration) {
        walk(constDeclaration.type());
        walk(constDeclaration.initializer());
    }

    default void visit(IoDeclaration ioDeclaration) {
        walk(ioDeclaration.type());
    }

    default void visit(AliasDeclaration aliasDeclaration) {
        for (var value : aliasDeclaration.values()) {
            walk(value);
        }
    }

    default void visit(GateDeclaration gateDeclaration) {
        walk(gateDeclaration.body());
    }

    default void visit(DefDeclaration defDeclaration) {
        for (var parameter : defDeclaration.parameters()) {
            visit(parameter);
        }
        defDeclaration.returnType().ifPresent(this::walk);
        walk(defDeclaration.body());
    }

    default void visit(ExternDeclaration externDeclaration) {
        for (var parameterType : externDeclaration.parameters()) {
            walk(parameterType);
        }
        externDeclaration.returnType().ifPresent(this::walk);
    }

    default void visit(CalStatement calStatement) {
    }

    default void visit(DefcalStatement defcalStatement) {
        walk(defcalStatement.target());
        for (var argument : defcalStatement.arguments()) {
            walk(argument);
        }
        for (var operand : defcalStatement.operands()) {
            walk(operand);
        }
        defcalStatement.returnType().ifPresent(this::walk);
    }

    default void visit(GateCall gateCall) {
        for (var modifier : gateCall.modifiers()) {
            walk(modifier);
        }
        for (var argument : gateCall.arguments()) {
            walk(argument);
        }
        gateCall.duration().ifPresent(this::walk);
        for (var operand : gateCall.operands()) {
            walk(operand);
        }
    }

    default void visit(GphaseCall gphaseCall) {
        for (var modifier : gphaseCall.modifiers()) {
            walk(modifier);
        }
        for (var argument : gphaseCall.arguments()) {
            walk(argument);
        }
        gphaseCall.duration().ifPresent(this::walk);
        for (var operand : gphaseCall.operands()) {
            walk(operand);
        }
    }

    default void visit(Reset reset) {
        walk(reset.operand());
    }

    default void visit(Barrier barrier) {
        for (var operand : barrier.operands()) {
            walk(operand);
        }
    }

    default void visit(Delay delay) {
        walk(delay.duration());
        for (var operand : delay.operands()) {
            walk(operand);
        }
    }

    default void visit(Nop nop) {
        for (var operand : nop.operands()) {
            walk(operand);
        }
    }

    default void visit(BoxStatement boxStatement) {
        boxStatement.duration().ifPresent(this::walk);
        walk(boxStatement.body());
    }

    default void visit(IfStatement ifStatement) {
        walk(ifStatement.condition());
        walk(ifStatement.thenBranch());
        ifStatement.elseBranch().ifPresent(this::walk);
    }

    default void visit(ForStatement forStatement) {
        walk(forStatement.variableType());
        walk(forStatement.iterable());
        walk(forStatement.body());
    }

    default void visit(WhileStatement whileStatement) {
        walk(whileStatement.condition());
        walk(whileStatement.body());
    }

    default void visit(SwitchStatement switchStatement) {
        walk(switchStatement.target());
        for (var switchCase : switchStatement.cases()) {
            walk(switchCase);
        }
    }

    default void visit(BreakStatement breakStatement) {
    }

    default void visit(ContinueStatement continueStatement) {
    }

    default void visit(EndStatement endStatement) {
    }

    default void visit(ReturnStatement returnStatement) {
        returnStatement.value().ifPresent(this::walk);
    }

    default void visit(Assignment assignment) {
        visit(assignment.target());
        walk(assignment.value());
    }

    default void visit(ExpressionStatement expressionStatement) {
        walk(expressionStatement.expression());
    }

    default void visit(Parameter parameter) {
        walk(parameter.type());
    }

    default void visit(ScalarType.Bit bit) {
        bit.size().ifPresent(this::walk);
    }

    default void visit(ScalarType.Int intType) {
        intType.size().ifPresent(this::walk);
    }

    default void visit(ScalarType.Uint uint) {
        uint.size().ifPresent(this::walk);
    }

    default void visit(ScalarType.Float floatType) {
        floatType.size().ifPresent(this::walk);
    }

    default void visit(ScalarType.Angle angle) {
        angle.size().ifPresent(this::walk);
    }

    default void visit(ScalarType.Bool bool) {
    }

    default void visit(ScalarType.Duration duration) {
    }

    default void visit(ScalarType.Stretch stretch) {
    }

    default void visit(ScalarType.Complex complex) {
        complex.baseType().ifPresent(this::walk);
    }

    default void visit(QubitType qubitType) {
        qubitType.size().ifPresent(this::walk);
    }

    default void visit(ArrayType arrayType) {
        walk(arrayType.elementType());
        for (var dimension : arrayType.dimensions()) {
            walk(dimension);
        }
    }

    default void visit(ArrayReferenceType arrayReferenceType) {
        walk(arrayReferenceType.elementType());
        walk(arrayReferenceType.dimensions());
    }

    default void visit(ArrayRefDimensions.Explicit explicit) {
        for (var dimension : explicit.dimensions()) {
            walk(dimension);
        }
    }

    default void visit(ArrayRefDimensions.Dim dim) {
        walk(dim.count());
    }

    default void visit(GateModifier.Inv inv) {
    }

    default void visit(GateModifier.Pow pow) {
        walk(pow.exponent());
    }

    default void visit(GateModifier.Ctrl ctrl) {
        ctrl.count().ifPresent(this::walk);
    }

    default void visit(GateModifier.Negctrl negctrl) {
        negctrl.count().ifPresent(this::walk);
    }

    default void visit(RangeExpression rangeExpression) {
        rangeExpression.start().ifPresent(this::walk);
        rangeExpression.step().ifPresent(this::walk);
        rangeExpression.end().ifPresent(this::walk);
    }

    default void visit(IndexElement.Expr expr) {
        walk(expr.expression());
    }

    default void visit(IndexElement.Range range) {
        visit(range.range());
    }

    default void visit(IndexOperator.Set set) {
        for (var element : set.elements()) {
            walk(element);
        }
    }

    default void visit(IndexOperator.Items items) {
        for (var item : items.items()) {
            walk(item);
        }
    }

    default void visit(IndexedIdentifier indexedIdentifier) {
        for (var index : indexedIdentifier.indices()) {
            walk(index);
        }
    }

    default void visit(GateOperand.Indexed indexed) {
        visit(indexed.identifier());
    }

    default void visit(GateOperand.HardwareQubit hardwareQubit) {
    }

    default void visit(ForIterable.Set set) {
        for (var element : set.elements()) {
            walk(element);
        }
    }

    default void visit(ForIterable.Range range) {
        visit(range.range());
    }

    default void visit(ForIterable.Expr expr) {
        walk(expr.expression());
    }

    default void visit(SwitchCase.Case caseItem) {
        for (var value : caseItem.values()) {
            walk(value);
        }
        walk(caseItem.body());
    }

    default void visit(SwitchCase.Default defaultItem) {
        walk(defaultItem.body());
    }

    default void visit(DefcalTarget.Measure measure) {
    }

    default void visit(DefcalTarget.Reset reset) {
    }

    default void visit(DefcalTarget.Delay delay) {
    }

    default void visit(DefcalTarget.Gate gate) {
    }

    default void visit(DefcalArgument.Expr expr) {
        walk(expr.expression());
    }

    default void visit(DefcalArgument.Param param) {
        visit(param.parameter());
    }

    default void visit(DefcalOperand.HardwareQubit hardwareQubit) {
    }

    default void visit(DefcalOperand.Identifier identifier) {
    }

    default void visit(Expression.IntLiteral intLiteral) {
    }

    default void visit(Expression.FloatLiteral floatLiteral) {
    }

    default void visit(Expression.ImaginaryLiteral imaginaryLiteral) {
    }

    default void visit(Expression.BooleanLiteral booleanLiteral) {
    }

    default void visit(Expression.BitstringLiteral bitstringLiteral) {
    }

    default void visit(Expression.TimingLiteral timingLiteral) {
    }

    default void visit(Expression.HardwareQubit hardwareQubit) {
    }

    default void visit(Expression.Identifier identifier) {
    }

    default void visit(Expression.Unary unary) {
        walk(unary.operand());
    }

    default void visit(Expression.Binary binary) {
        walk(binary.left());
        walk(binary.right());
    }

    default void visit(Expression.Index index) {
        walk(index.target());
        walk(index.index());
    }

    default void visit(Expression.FunctionCall functionCall) {
        for (var argument : functionCall.arguments()) {
            walk(argument);
        }
    }

    default void visit(Expression.Cast cast) {
        walk(cast.targetType());
        walk(cast.operand());
    }

    default void visit(Expression.DurationOf durationOf) {
        walk(durationOf.body());
    }

    default void visit(Expression.ArrayLiteral arrayLiteral) {
        for (var element : arrayLiteral.elements()) {
            walk(element);
        }
    }

    default void visit(Expression.Measure measure) {
        walk(measure.operand());
    }

    default void visit(Expression.QuantumCall quantumCall) {
        for (var argument : quantumCall.arguments()) {
            walk(argument);
        }
        for (var operand : quantumCall.operands()) {
            walk(operand);
        }
    }
}
