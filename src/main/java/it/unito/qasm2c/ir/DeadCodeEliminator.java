package it.unito.qasm2c.ir;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class DeadCodeEliminator {
    public DeadCodeEliminator() {
    }

    public QasmIr.Program eliminate(QasmIr.Program program) {
        Objects.requireNonNull(program, "program must not be null");
        var collector = new ReachabilityCollector();
        collector.visitStatements(program.statements());

        var gates = program.gates().stream()
                .filter(collector.usedGates::contains)
                .toList();
        var functions = program.functions().stream()
                .filter(collector.usedFunctions::contains)
                .toList();

        return new QasmIr.Program(
                program.qubitAllocations(),
                program.inputs(),
                program.outputs(),
                gates,
                functions,
                program.statements()
        );
    }

    private static final class ReachabilityCollector {
        private final Set<QasmIr.GateDeclaration> usedGates = new HashSet<>();
        private final Set<QasmIr.FunctionDeclaration> usedFunctions = new HashSet<>();

        private void visitStatements(List<QasmIr.Statement> statements) {
            for (var statement : statements) {
                visitStatement(statement);
            }
        }

        private void visitStatement(QasmIr.Statement statement) {
            switch (statement) {
                case QasmIr.Statement.VariableDeclaration(_, var initializer) ->
                        initializer.ifPresent(this::visitExpression);
                case QasmIr.Statement.ConstantDeclaration(_, var initializer) ->
                        visitExpression(initializer);
                case QasmIr.Statement.Assignment(var target, var value) -> {
                    visitIndexedVariable(target);
                    visitExpression(value);
                }
                case QasmIr.Statement.ExpressionStatement(var expression) ->
                        visitExpression(expression);
                case QasmIr.Statement.GateCall(var gate, var modifiers, var arguments, var operands) -> {
                    for (var modifier : modifiers) {
                        if (modifier instanceof QasmIr.GateModifier.Power(var exponent)) {
                            visitExpression(exponent);
                        }
                    }
                    visitExpressions(arguments);
                    visitExpressions(operands);
                    if (gate instanceof QasmIr.GateDeclaration declaration && usedGates.add(declaration)) {
                        visitStatements(declaration.body());
                    }
                }
                case QasmIr.Statement.Reset(var target) -> visitExpression(target);
                case QasmIr.Statement.Barrier(var targets) -> visitExpressions(targets);
                case QasmIr.Statement.If(var condition, var thenBranch, var elseBranch) -> {
                    visitExpression(condition);
                    visitStatements(thenBranch);
                    visitStatements(elseBranch);
                }
                case QasmIr.Statement.While(var condition, var body) -> {
                    visitExpression(condition);
                    visitStatements(body);
                }
                case QasmIr.Statement.Switch(var target, var cases, var defaultBranch) -> {
                    visitExpression(target);
                    for (var switchCase : cases) {
                        visitStatements(switchCase.body());
                    }
                    visitStatements(defaultBranch);
                }
                case QasmIr.Statement.Break _, QasmIr.Statement.Continue _, QasmIr.Statement.End _ -> {
                }
                case QasmIr.Statement.Return(var value) -> value.ifPresent(this::visitExpression);
            }
        }

        private void visitExpressions(List<QasmIr.Expression> expressions) {
            for (var expression : expressions) {
                visitExpression(expression);
            }
        }

        private void visitExpression(QasmIr.Expression expression) {
            switch (expression) {
                case QasmIr.Expression.IntLiteral _,
                     QasmIr.Expression.FloatLiteral _,
                     QasmIr.Expression.ComplexLiteral _,
                     QasmIr.Expression.BooleanLiteral _,
                     QasmIr.Expression.BitstringLiteral _,
                     QasmIr.Expression.VariableReference _ -> {
                }
                case QasmIr.Expression.ArrayLiteral(var elements, _) -> visitExpressions(elements);
                case QasmIr.Expression.Unary(_, var operand, _) -> visitExpression(operand);
                case QasmIr.Expression.Binary(_, var left, var right, _) -> {
                    visitExpression(left);
                    visitExpression(right);
                }
                case QasmIr.Expression.Cast(_, var operand) -> visitExpression(operand);
                case QasmIr.Expression.Index(var target, var index, _) -> {
                    visitExpression(target);
                    visitIndexOperator(index);
                }
                case QasmIr.Expression.FunctionCall(var function, var arguments, _) -> {
                    visitExpressions(arguments);
                    if (function instanceof QasmIr.FunctionDeclaration declaration && usedFunctions.add(declaration)) {
                        visitStatements(declaration.body());
                    }
                }
                case QasmIr.Expression.Measure(var target, _) -> visitExpression(target);
            }
        }

        private void visitIndexedVariable(QasmIr.IndexedVariable target) {
            for (var index : target.indices()) {
                visitIndexOperator(index);
            }
        }

        private void visitIndexOperator(QasmIr.IndexOperator operator) {
            switch (operator) {
                case QasmIr.IndexOperator.Set(var elements) -> visitExpressions(elements);
                case QasmIr.IndexOperator.Items(var items) -> {
                    for (var item : items) {
                        switch (item) {
                            case QasmIr.IndexElement.Single(var expression) -> visitExpression(expression);
                            case QasmIr.IndexElement.Range(var range) -> {
                                range.start().ifPresent(this::visitExpression);
                                range.step().ifPresent(this::visitExpression);
                                range.end().ifPresent(this::visitExpression);
                            }
                        }
                    }
                }
            }
        }
    }
}
