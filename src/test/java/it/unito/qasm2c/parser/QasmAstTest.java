package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmTokenKind.TimeUnit;
import it.unito.qasm2c.parser.QasmAst.*;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QasmAstTest {
    private static final SourceSpan SPAN = new SourceSpan(1, 1, 0, 1);

    @Test
    void supportsExhaustiveSwitchesAcrossAstSealedHierarchies() {
        var qubitDecl = new QuantumDeclaration(new QubitType(Optional.of(new Expression.IntLiteral(BigInteger.TWO, SPAN)), SPAN), "q", SPAN);
        var bitDecl = new ClassicalDeclaration(new ScalarType.Bit(Optional.empty(), SPAN), "c", Optional.empty(), SPAN);
        var constDecl = new ConstDeclaration(new ScalarType.Float(Optional.of(new Expression.IntLiteral(BigInteger.valueOf(64), SPAN)), SPAN), "theta", new Expression.Identifier("pi", SPAN), SPAN);
        var ioDecl = new IoDeclaration(IoDirection.INPUT, new ArrayType(new ScalarType.Int(Optional.of(new Expression.IntLiteral(BigInteger.valueOf(32), SPAN)), SPAN), List.of(new Expression.IntLiteral(BigInteger.TWO, SPAN)), SPAN), "arr", SPAN);
        var gateCall = new GateCall(
                List.of(new GateModifier.Ctrl(Optional.empty(), SPAN)),
                "x",
                List.of(),
                Optional.of(new Expression.TimingLiteral(10.0, TimeUnit.NS, SPAN)),
                List.of(new GateOperand.HardwareQubit("$0", SPAN), new GateOperand.Indexed(new IndexedIdentifier("q", List.of(), SPAN), SPAN)),
                SPAN
        );
        var block = new Block(List.of(gateCall, new BreakStatement(SPAN)), SPAN);
        var program = new Program(Optional.of("3.0"), List.of(qubitDecl, bitDecl, constDecl, ioDecl, block), SPAN);

        assertEquals(Optional.of("3.0"), program.version());

        var labels = program.statements().stream()
                .map(stmt -> switch (stmt) {
                    case Block _ -> "block";
                    case AnnotatedStatement _ -> "annotated";
                    case Pragma _ -> "pragma";
                    case Include _ -> "include";
                    case DefcalGrammar _ -> "defcalgrammar";
                    case QuantumDeclaration _ -> "qubit";
                    case ClassicalDeclaration _ -> "classical";
                    case ConstDeclaration _ -> "const";
                    case IoDeclaration _ -> "io";
                    case AliasDeclaration _ -> "let";
                    case GateDeclaration _ -> "gate";
                    case DefDeclaration _ -> "def";
                    case ExternDeclaration _ -> "extern";
                    case CalStatement _ -> "cal";
                    case DefcalStatement _ -> "defcal";
                    case GateCall _ -> "gateCall";
                    case GphaseCall _ -> "gphase";
                    case Reset _ -> "reset";
                    case Barrier _ -> "barrier";
                    case Delay _ -> "delay";
                    case Nop _ -> "nop";
                    case BoxStatement _ -> "box";
                    case IfStatement _ -> "if";
                    case ForStatement _ -> "for";
                    case WhileStatement _ -> "while";
                    case SwitchStatement _ -> "switch";
                    case BreakStatement _ -> "break";
                    case ContinueStatement _ -> "continue";
                    case EndStatement _ -> "end";
                    case ReturnStatement _ -> "return";
                    case Assignment _ -> "assign";
                    case ExpressionStatement _ -> "expr";
                })
                .toList();

        assertEquals(List.of("qubit", "classical", "const", "io", "block"), labels);
    }

    @Test
    void typesExpressionsAndModifiersMatchExhaustively() {
        var types = List.<Type>of(
                new ScalarType.Bool(SPAN),
                new ScalarType.Complex(Optional.of(new ScalarType.Float(Optional.empty(), SPAN)), SPAN),
                new QubitType(Optional.empty(), SPAN),
                new ArrayType(new ScalarType.Int(Optional.empty(), SPAN), List.of(new Expression.IntLiteral(BigInteger.TWO, SPAN)), SPAN),
                new ArrayReferenceType(ArrayMutability.READONLY, new ScalarType.Uint(Optional.empty(), SPAN), new ArrayRefDimensions.Dim(new Expression.IntLiteral(BigInteger.ONE, SPAN), SPAN), SPAN)
        );
        for (var type : types) {
            var kind = switch (type) {
                case ScalarType.Bit _ -> "bit";
                case ScalarType.Int _ -> "int";
                case ScalarType.Uint _ -> "uint";
                case ScalarType.Float _ -> "float";
                case ScalarType.Angle _ -> "angle";
                case ScalarType.Bool _ -> "bool";
                case ScalarType.Duration _ -> "duration";
                case ScalarType.Stretch _ -> "stretch";
                case ScalarType.Complex _ -> "complex";
                case QubitType _ -> "qubit";
                case ArrayType _ -> "array";
                case ArrayReferenceType _ -> "arrayRef";
            };
            assertTrue(!kind.isEmpty());
        }

        var expressions = List.<Expression>of(
                new Expression.IntLiteral(BigInteger.TEN, SPAN),
                new Expression.FloatLiteral(1.5, SPAN),
                new Expression.ImaginaryLiteral(2.0, SPAN),
                new Expression.BooleanLiteral(true, SPAN),
                new Expression.BitstringLiteral("01", SPAN),
                new Expression.TimingLiteral(5.0, TimeUnit.US, SPAN),
                new Expression.HardwareQubit("$1", SPAN),
                new Expression.Identifier("theta", SPAN),
                new Expression.Unary(UnaryOperation.BIT_NOT, new Expression.Identifier("a", SPAN), SPAN),
                new Expression.Binary(BinaryOperation.POW, new Expression.Identifier("a", SPAN), new Expression.IntLiteral(BigInteger.TWO, SPAN), SPAN),
                new Expression.Index(new Expression.Identifier("q", SPAN), new IndexOperator.Items(List.of(new IndexElement.Expr(new Expression.IntLiteral(BigInteger.ZERO, SPAN), SPAN)), SPAN), SPAN),
                new Expression.FunctionCall("sin", List.of(new Expression.Identifier("x", SPAN)), SPAN),
                new Expression.Cast(new ScalarType.Float(Optional.empty(), SPAN), new Expression.IntLiteral(BigInteger.ONE, SPAN), SPAN),
                new Expression.DurationOf(new Block(List.of(), SPAN), SPAN),
                new Expression.ArrayLiteral(List.of(), SPAN),
                new Expression.Measure(new GateOperand.HardwareQubit("$0", SPAN), SPAN),
                new Expression.QuantumCall("x", List.of(), List.of(new GateOperand.HardwareQubit("$0", SPAN)), SPAN)
        );
        for (var expr : expressions) {
            var kind = switch (expr) {
                case Expression.IntLiteral _ -> "int";
                case Expression.FloatLiteral _ -> "float";
                case Expression.ImaginaryLiteral _ -> "imag";
                case Expression.BooleanLiteral _ -> "bool";
                case Expression.BitstringLiteral _ -> "bits";
                case Expression.TimingLiteral _ -> "timing";
                case Expression.HardwareQubit _ -> "hw";
                case Expression.Identifier _ -> "id";
                case Expression.Unary _ -> "unary";
                case Expression.Binary _ -> "binary";
                case Expression.Index _ -> "index";
                case Expression.FunctionCall _ -> "call";
                case Expression.Cast _ -> "cast";
                case Expression.DurationOf _ -> "durationof";
                case Expression.ArrayLiteral _ -> "arrayLit";
                case Expression.Measure _ -> "measure";
                case Expression.QuantumCall _ -> "qcall";
            };
            assertTrue(!kind.isEmpty());
        }

        var modifier = new GateModifier.Pow(new Expression.FloatLiteral(0.5, SPAN), SPAN);
        assertInstanceOf(GateModifier.Pow.class, modifier);
    }

    @Test
    void parsedStatementListsAreUnmodifiable() {
        var parser = new QasmParser();
        var lexer = new it.unito.qasm2c.lexer.QasmLexer();
        var program = parser.parse(lexer.tokenize("OPENQASM 3.0;\nqubit[2] q;\nh q[0];"));

        assertThrows(UnsupportedOperationException.class, () -> program.statements().clear());
        var gateCall = assertInstanceOf(GateCall.class, program.statements().get(1));
        assertThrows(UnsupportedOperationException.class, () -> gateCall.operands().clear());
    }
}
