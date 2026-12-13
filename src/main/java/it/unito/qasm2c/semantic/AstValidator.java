package it.unito.qasm2c.semantic;

import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.parser.QasmAstWalker;
import it.unito.qasm2c.source.SourceSpan;

import java.util.Objects;

public final class AstValidator {
    public AstValidator() {
    }

    public void validate(Program program) {
        Objects.requireNonNull(program, "program must not be null");
        new ValidationWalker().walk(program);
    }

    private static final class ValidationWalker implements QasmAstWalker {
        private int scopeDepth = 0;
        private int loopDepth = 0;
        private boolean inGate = false;
        private boolean inDef = false;

        @Override
        public void visit(Program program) {
            if (program.version().isPresent()) {
                var version = program.version().get();
                if (!version.equals("3") && !version.startsWith("3.")) {
                    throw new QasmSemanticException("Unsupported OpenQASM version: " + version, program.span());
                }
            }
            QasmAstWalker.super.visit(program);
        }

        @Override
        public void walk(Statement statement) {
            Objects.requireNonNull(statement, "statement must not be null");
            if (statement instanceof Include include) {
                throw new QasmSemanticException("Unresolved include statement: " + include.path(), include.span());
            }
            if (statement instanceof CalStatement
                    || statement instanceof DefcalStatement
                    || statement instanceof DefcalGrammar) {
                throw new QasmSemanticException("Calibration statements are not supported", statement.span());
            }
            if (statement instanceof ExternDeclaration) {
                throw new QasmSemanticException("Extern declarations are not supported", statement.span());
            }
            if (statement instanceof BoxStatement) {
                throw new QasmSemanticException("Box statements are not supported", statement.span());
            }
            if (statement instanceof Delay) {
                throw new QasmSemanticException("Delay statements are not supported", statement.span());
            }
            if (inGate && !isAllowedInGate(statement)) {
                throw new QasmSemanticException("Statement is not allowed inside gate body", statement.span());
            }
            QasmAstWalker.super.walk(statement);
        }

        private static boolean isAllowedInGate(Statement statement) {
            return statement instanceof Block
                    || statement instanceof AnnotatedStatement
                    || statement instanceof GateCall
                    || statement instanceof GphaseCall
                    || statement instanceof Barrier;
        }

        @Override
        public void visit(Block block) {
            scopeDepth++;
            try {
                QasmAstWalker.super.visit(block);
            } finally {
                scopeDepth--;
            }
        }

        @Override
        public void visit(QuantumDeclaration decl) {
            requireGlobalScope("qubit declaration", decl.span());
            QasmAstWalker.super.visit(decl);
        }

        @Override
        public void visit(IoDeclaration decl) {
            requireGlobalScope("I/O declaration", decl.span());
            QasmAstWalker.super.visit(decl);
        }

        @Override
        public void visit(GateDeclaration decl) {
            requireGlobalScope("gate declaration", decl.span());
            var savedInGate = inGate;
            inGate = true;
            try {
                QasmAstWalker.super.visit(decl);
            } finally {
                inGate = savedInGate;
            }
        }

        @Override
        public void visit(DefDeclaration decl) {
            requireGlobalScope("subroutine declaration", decl.span());
            for (var param : decl.parameters()) {
                visit(param);
            }
            decl.returnType().ifPresent(this::walk);
            var savedInDef = inDef;
            inDef = true;
            try {
                walk(decl.body());
            } finally {
                inDef = savedInDef;
            }
        }

        @Override
        public void visit(GateCall gateCall) {
            if (gateCall.duration().isPresent()) {
                throw new QasmSemanticException(
                        "Gate duration designators are not supported",
                        gateCall.duration().get().span()
                );
            }
            QasmAstWalker.super.visit(gateCall);
        }

        @Override
        public void visit(GphaseCall gphaseCall) {
            if (gphaseCall.duration().isPresent()) {
                throw new QasmSemanticException(
                        "Gate duration designators are not supported",
                        gphaseCall.duration().get().span()
                );
            }
            QasmAstWalker.super.visit(gphaseCall);
        }

        @Override
        public void visit(IfStatement ifStatement) {
            walk(ifStatement.condition());
            walkScopedStatement(ifStatement.thenBranch());
            ifStatement.elseBranch().ifPresent(this::walkScopedStatement);
        }

        @Override
        public void visit(ForStatement forStatement) {
            walk(forStatement.variableType());
            walk(forStatement.iterable());
            scopeDepth++;
            loopDepth++;
            try {
                walk(forStatement.body());
            } finally {
                loopDepth--;
                scopeDepth--;
            }
        }

        @Override
        public void visit(WhileStatement whileStatement) {
            walk(whileStatement.condition());
            loopDepth++;
            try {
                walkScopedStatement(whileStatement.body());
            } finally {
                loopDepth--;
            }
        }

        @Override
        public void visit(BreakStatement breakStatement) {
            if (loopDepth == 0) {
                throw new QasmSemanticException("'break' is only allowed inside a loop", breakStatement.span());
            }
        }

        @Override
        public void visit(ContinueStatement continueStatement) {
            if (loopDepth == 0) {
                throw new QasmSemanticException("'continue' is only allowed inside a loop", continueStatement.span());
            }
        }

        @Override
        public void visit(ReturnStatement returnStatement) {
            if (!inDef) {
                throw new QasmSemanticException("'return' is only allowed inside a subroutine", returnStatement.span());
            }
            QasmAstWalker.super.visit(returnStatement);
        }

        @Override
        public void visit(GateOperand.Indexed indexed) {
            if (inGate && !indexed.identifier().indices().isEmpty()) {
                throw new QasmSemanticException(
                        "Cannot index formal gate qubit parameter '" + indexed.identifier().name() + "'",
                        indexed.identifier().span()
                );
            }
            QasmAstWalker.super.visit(indexed);
        }

        @Override
        public void visit(GateOperand.HardwareQubit hardwareQubit) {
            throw new QasmSemanticException("Hardware qubits are not supported", hardwareQubit.span());
        }

        @Override
        public void visit(ScalarType.Duration duration) {
            throw new QasmSemanticException("Timing types and literals are not supported", duration.span());
        }

        @Override
        public void visit(ScalarType.Stretch stretch) {
            throw new QasmSemanticException("Timing types and literals are not supported", stretch.span());
        }

        @Override
        public void visit(Expression.TimingLiteral timingLiteral) {
            throw new QasmSemanticException("Timing types and literals are not supported", timingLiteral.span());
        }

        @Override
        public void visit(Expression.DurationOf durationOf) {
            throw new QasmSemanticException("durationof expressions are not supported", durationOf.span());
        }

        @Override
        public void visit(Expression.HardwareQubit hardwareQubit) {
            throw new QasmSemanticException("Hardware qubits are not supported", hardwareQubit.span());
        }

        private void walkScopedStatement(Statement statement) {
            if (statement instanceof Block) {
                walk(statement);
                return;
            }
            scopeDepth++;
            try {
                walk(statement);
            } finally {
                scopeDepth--;
            }
        }

        private void requireGlobalScope(String construct, SourceSpan span) {
            if (scopeDepth != 0 || inGate || inDef) {
                throw new QasmSemanticException(construct + " is only allowed at global scope", span);
            }
        }
    }
}
