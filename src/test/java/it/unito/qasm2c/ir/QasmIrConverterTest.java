package it.unito.qasm2c.ir;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmParser;
import it.unito.qasm2c.semantic.IncludeMerger;
import it.unito.qasm2c.semantic.IncludeResolver;
import it.unito.qasm2c.semantic.QasmSemanticAnalyzer;
import it.unito.qasm2c.source.SourceSpan;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QasmIrConverterTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();
    private final IncludeResolver includeResolver = new IncludeResolver(lexer, parser);
    private final IncludeMerger includeMerger = new IncludeMerger();
    private final QasmSemanticAnalyzer semanticAnalyzer = new QasmSemanticAnalyzer();
    private final QasmIrConverter converter = new QasmIrConverter();

    private QasmIr.Program convert(String source) {
        var parsed = parser.parse(lexer.tokenize(source));
        var merged = includeMerger.merge(parsed, includeResolver.resolve(parsed, SourceSpan.DEFAULT_SOURCE));
        return converter.convert(semanticAnalyzer.analyze(merged));
    }

    @Test
    void convertsQubitAllocationsIoAndAllTypes() {
        var program = convert("""
                OPENQASM 3.0;
                input angle[64] theta;
                input int[32] count;
                output bit[3] result;
                qubit single;
                qubit[2] pair;
                qubit[4] reg;
                bool flag = true;
                bit b = 1;
                uint[8] u = 5;
                float[64] f = 1.5;
                complex[float[64]] z = 2.0 + 3.0im;
                array[int[32], 2, 2] matrix = {{1, 2}, {3, 4}};
                def inspect(
                    readonly array[int[32], 2, 2] ro_explicit,
                    mutable array[int[32], #dim=1] rw_dyn,
                    qubit[2] target
                ) {
                    return;
                }
                """);

        assertEquals(3, program.qubitAllocations().size());
        assertEquals(0, program.qubitAllocations().get(0).baseIndex());
        assertEquals(1, program.qubitAllocations().get(0).size());
        assertInstanceOf(QasmIr.Qubit.class, program.qubitAllocations().get(0).variable().type());
        assertEquals(1, program.qubitAllocations().get(1).baseIndex());
        assertEquals(new QasmIr.QubitRegister(2), program.qubitAllocations().get(1).variable().type());
        assertEquals(3, program.qubitAllocations().get(2).baseIndex());
        assertEquals(new QasmIr.QubitRegister(4), program.qubitAllocations().get(2).variable().type());

        assertEquals(2, program.inputs().size());
        assertEquals(QasmIr.ScalarType.FLOAT, program.inputs().get(0).type());
        assertEquals(QasmIr.ScalarType.INT, program.inputs().get(1).type());
        assertEquals(1, program.outputs().size());
        assertEquals(new QasmIr.BitRegister(3), program.outputs().get(0).type());

        var flagDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(0));
        assertEquals(QasmIr.ScalarType.BOOL, flagDecl.variable().type());
        var bitDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(1));
        assertEquals(QasmIr.ScalarType.BIT, bitDecl.variable().type());
        var uintDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(2));
        assertEquals(QasmIr.ScalarType.UINT, uintDecl.variable().type());
        var floatDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(3));
        assertEquals(QasmIr.ScalarType.FLOAT, floatDecl.variable().type());
        var complexDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(4));
        assertEquals(QasmIr.ScalarType.COMPLEX, complexDecl.variable().type());
        var complexAdd = assertInstanceOf(QasmIr.Expression.Binary.class, complexDecl.initializer().orElseThrow());
        assertEquals(new QasmIr.Expression.ComplexLiteral(0.0, 3.0), complexAdd.right());

        var matrixDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(5));
        assertEquals(new QasmIr.Array(QasmIr.ScalarType.INT, List.of(2, 2)), matrixDecl.variable().type());
        assertInstanceOf(QasmIr.Expression.ArrayLiteral.class, matrixDecl.initializer().orElseThrow());

        assertEquals(1, program.functions().size());
        var fn = program.functions().getFirst();
        assertEquals(new QasmIr.Void(), fn.returnType());
        assertEquals(new QasmIr.ArrayReference(QasmIr.ScalarType.INT, List.of(2, 2), 2, true), fn.parameters().get(0).type());
        assertEquals(new QasmIr.ArrayReference(QasmIr.ScalarType.INT, List.of(), 1, false), fn.parameters().get(1).type());
        assertEquals(new QasmIr.QubitRegister(2), fn.parameters().get(2).type());
    }

    @Test
    void preservesShadowingIdentityAndOuterInitializerReference() {
        var program = convert("""
                OPENQASM 3.0;
                int[32] x = 1;
                {
                    int[32] x = x + 1;
                    x = x + 2;
                }
                int[32] y = x;
                """);

        assertEquals(4, program.statements().size());
        var outerDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(0));
        var innerDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(1));
        var innerAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(2));
        var yDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(3));

        assertNotSame(outerDecl.variable(), innerDecl.variable());
        assertEquals("x", outerDecl.variable().name());
        assertEquals("x", innerDecl.variable().name());

        var add = assertInstanceOf(QasmIr.Expression.Binary.class, innerDecl.initializer().orElseThrow());
        var initRead = assertInstanceOf(QasmIr.Expression.VariableReference.class, add.left());
        assertSame(outerDecl.variable(), initRead.variable());

        assertSame(innerDecl.variable(), innerAssign.target().variable());
        var yRead = assertInstanceOf(QasmIr.Expression.VariableReference.class, yDecl.initializer().orElseThrow());
        assertSame(outerDecl.variable(), yRead.variable());
    }

    @Test
    void foldsBuiltinConstantsStripsUnaryPlusAndResolvesAliases() {
        var program = convert("""
                OPENQASM 3.0;
                const float[64] a = +pi;
                const float[64] b = τ + euler;
                qubit[4] q;
                bit[4] c;
                let qpair = q[0:1];
                let nested = qpair[0];
                let cpair = c[2:3];
                gate id1 t { U(0, 0, 0) t; }
                id1 qpair[1];
                id1 nested;
                cpair[1] = 1;
                """);

        var aDecl = assertInstanceOf(QasmIr.Statement.ConstantDeclaration.class, program.statements().get(0));
        assertEquals(new QasmIr.Expression.FloatLiteral(Math.PI), aDecl.initializer());

        var bDecl = assertInstanceOf(QasmIr.Statement.ConstantDeclaration.class, program.statements().get(1));
        var bSum = assertInstanceOf(QasmIr.Expression.Binary.class, bDecl.initializer());
        assertEquals(new QasmIr.Expression.FloatLiteral(2.0 * Math.PI), bSum.left());
        assertEquals(new QasmIr.Expression.FloatLiteral(Math.E), bSum.right());

        var qVar = program.qubitAllocations().getFirst().variable();
        var cDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(2));
        assertEquals(6, program.statements().size());

        var callQpair1 = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(3));
        var qpair1Outer = assertInstanceOf(QasmIr.Expression.Index.class, callQpair1.operands().getFirst());
        var qpair1Inner = assertInstanceOf(QasmIr.Expression.Index.class, qpair1Outer.target());
        assertSame(qVar, assertInstanceOf(QasmIr.Expression.VariableReference.class, qpair1Inner.target()).variable());
        assertEquals(new QasmIr.QubitRegister(2), qpair1Inner.type());
        assertEquals(new QasmIr.Qubit(), qpair1Outer.type());
        assertSingleIndexOperator(1, qpair1Outer.index());

        var callNested = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(4));
        var nestedOuter = assertInstanceOf(QasmIr.Expression.Index.class, callNested.operands().getFirst());
        var nestedInner = assertInstanceOf(QasmIr.Expression.Index.class, nestedOuter.target());
        assertSame(qVar, assertInstanceOf(QasmIr.Expression.VariableReference.class, nestedInner.target()).variable());
        assertSingleIndexOperator(0, nestedOuter.index());

        var bitAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(5));
        assertSame(cDecl.variable(), bitAssign.target().variable());
        assertEquals(2, bitAssign.target().indices().size());
        assertInstanceOf(QasmIr.IndexElement.Range.class,
                assertInstanceOf(QasmIr.IndexOperator.Items.class, bitAssign.target().indices().get(0)).items().getFirst());
        assertSingleIndexOperator(1, bitAssign.target().indices().get(1));
    }

    @Test
    void rejectsAliasConcatenation() {
        assertThrows(UnsupportedOperationException.class, () -> convert("""
                OPENQASM 3.0;
                qubit[4] q;
                let both = q[0] ++ q[3];
                """));
    }

    private static void assertSingleIndexOperator(int expectedIndex, QasmIr.IndexOperator operator) {
        var items = assertInstanceOf(QasmIr.IndexOperator.Items.class, operator);
        assertEquals(1, items.items().size());
        var single = assertInstanceOf(QasmIr.IndexElement.Single.class, items.items().getFirst());
        assertEquals(
                new QasmIr.Expression.IntLiteral(BigInteger.valueOf(expectedIndex), QasmIr.ScalarType.INT),
                single.expression()
        );
    }

    @Test
    void desugarsCompoundAssignmentsAndHoistsComplexIndices() {
        var program = convert("""
                OPENQASM 3.0;
                int[32] count = 0;
                count += 1;
                count **= 2;
                array[int[32], 4] a = {0, 0, 0, 0};
                def next_idx() -> int[32] {
                    return 1;
                }
                int[32] i = 0;
                a[i] += 3;
                a[next_idx()] += 5;
                """);

        var countDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(0));
        var addAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(1));
        assertSame(countDecl.variable(), addAssign.target().variable());
        var addRhs = assertInstanceOf(QasmIr.Expression.Binary.class, addAssign.value());
        assertEquals(QasmIr.BinaryOperation.ADD, addRhs.operator());
        assertSame(countDecl.variable(), assertInstanceOf(QasmIr.Expression.VariableReference.class, addRhs.left()).variable());

        var powAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(2));
        assertEquals(QasmIr.BinaryOperation.POW, assertInstanceOf(QasmIr.Expression.Binary.class, powAssign.value()).operator());

        var simpleIndexed = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(5));
        assertEquals(1, simpleIndexed.target().indices().size());
        var simpleRhs = assertInstanceOf(QasmIr.Expression.Binary.class, simpleIndexed.value());
        assertEquals(QasmIr.ScalarType.INT, simpleRhs.type());
        assertInstanceOf(QasmIr.Expression.Index.class, simpleRhs.left());

        var tempIdxDecl = assertInstanceOf(QasmIr.Statement.VariableDeclaration.class, program.statements().get(6));
        assertInstanceOf(QasmIr.Expression.FunctionCall.class, tempIdxDecl.initializer().orElseThrow());
        var hoistedAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(7));
        var hoistedTargetItems = assertInstanceOf(QasmIr.IndexOperator.Items.class, hoistedAssign.target().indices().getFirst());
        var hoistedTargetExpr = assertInstanceOf(QasmIr.IndexElement.Single.class, hoistedTargetItems.items().getFirst()).expression();
        assertSame(tempIdxDecl.variable(), assertInstanceOf(QasmIr.Expression.VariableReference.class, hoistedTargetExpr).variable());

        var hoistedRhs = assertInstanceOf(QasmIr.Expression.Binary.class, hoistedAssign.value());
        var hoistedRead = assertInstanceOf(QasmIr.Expression.Index.class, hoistedRhs.left());
        var hoistedReadItems = assertInstanceOf(QasmIr.IndexOperator.Items.class, hoistedRead.index());
        var hoistedReadExpr = assertInstanceOf(QasmIr.IndexElement.Single.class, hoistedReadItems.items().getFirst()).expression();
        assertSame(tempIdxDecl.variable(), assertInstanceOf(QasmIr.Expression.VariableReference.class, hoistedReadExpr).variable());
    }

    @Test
    void convertsGatesModifiersMeasureResetBarrierAndDiscardsNonSemanticNodes() {
        var program = convert("""
                OPENQASM 3.0;
                #pragma target sim
                qubit[4] q;
                bit[4] c;
                gate my_gate(theta) a, b {
                    U(theta, 0, pi) a;
                    ctrl @ gphase(theta / 2) b;
                }
                @custom_annotation info
                inv @ pow(2) @ ctrl(1) @ negctrl @ my_gate(pi / 4) q[0], q[1], q[2], q[3];
                gphase(pi);
                barrier q;
                nop q[0];
                c = measure q;
                reset q[0];
                """);

        assertEquals(1, program.gates().size());
        var myGate = program.gates().getFirst();
        assertEquals("my_gate", myGate.name());
        assertEquals(1, myGate.parameterCount());
        assertEquals(2, myGate.qubitCount());
        assertEquals(2, myGate.body().size());

        var uCall = assertInstanceOf(QasmIr.Statement.GateCall.class, myGate.body().get(0));
        assertEquals(QasmIr.BuiltinGate.U, uCall.gate());
        assertEquals(3, uCall.arguments().size());
        assertSame(myGate.parameters().getFirst(), assertInstanceOf(QasmIr.Expression.VariableReference.class, uCall.arguments().getFirst()).variable());
        assertSame(myGate.qubits().get(0), assertInstanceOf(QasmIr.Expression.VariableReference.class, uCall.operands().getFirst()).variable());

        var gphaseInGate = assertInstanceOf(QasmIr.Statement.GateCall.class, myGate.body().get(1));
        assertEquals(QasmIr.BuiltinGate.GLOBAL_PHASE, gphaseInGate.gate());
        assertEquals(List.of(new QasmIr.GateModifier.Control(1)), gphaseInGate.modifiers());

        assertEquals(6, program.statements().size());
        var call = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(1));
        assertSame(myGate, call.gate());
        assertEquals(4, call.modifiers().size());
        assertInstanceOf(QasmIr.GateModifier.Inverse.class, call.modifiers().get(0));
        assertInstanceOf(QasmIr.GateModifier.Power.class, call.modifiers().get(1));
        assertEquals(new QasmIr.GateModifier.Control(1), call.modifiers().get(2));
        assertEquals(new QasmIr.GateModifier.NegativeControl(1), call.modifiers().get(3));

        var topGphase = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(2));
        assertEquals(QasmIr.BuiltinGate.GLOBAL_PHASE, topGphase.gate());
        assertTrue(topGphase.operands().isEmpty());

        assertInstanceOf(QasmIr.Statement.Barrier.class, program.statements().get(3));
        var measureAssign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(4));
        var measureExpr = assertInstanceOf(QasmIr.Expression.Measure.class, measureAssign.value());
        assertEquals(new QasmIr.BitRegister(4), measureExpr.type());
        assertInstanceOf(QasmIr.Statement.Reset.class, program.statements().get(5));
    }

    @Test
    void convertsControlFlowAndLowersAllForLoopFormsToWhile() {
        var program = convert("""
                OPENQASM 3.0;
                int[32] mode = 1;
                switch (mode) {
                    case 0 {
                        mode = 10;
                    }
                    case 1, 2 {
                        mode = 20;
                    }
                    default {
                        mode = 30;
                    }
                }
                for int[32] i in [0:2:6] {
                    if (i == 2) {
                        continue;
                    }
                    while (mode > 0) {
                        mode = mode - 1;
                        continue;
                    }
                    break;
                }
                for uint[8] u in [4:-1:1] {
                    mode = int[32](u);
                }
                for int[32] v in {10, 20, 30} {
                    mode = v;
                }
                bit[3] bits = "101";
                for bit b in bits {
                    if (b == 1) {
                        end;
                    }
                }
                def sum_arr(readonly array[int[32], #dim=1] arr) -> int[32] {
                    int[32] total = 0;
                    for int[32] x in arr {
                        total = total + x;
                    }
                    return total;
                }
                """);

        var switchStmt = assertInstanceOf(QasmIr.Statement.Switch.class, program.statements().get(1));
        assertEquals(2, switchStmt.cases().size());
        assertEquals(List.of(BigInteger.ZERO), switchStmt.cases().get(0).values());
        assertEquals(List.of(BigInteger.ONE, BigInteger.TWO), switchStmt.cases().get(1).values());
        assertEquals(1, switchStmt.defaultBranch().size());

        var rangeWhile = program.statements().stream()
                .filter(QasmIr.Statement.While.class::isInstance)
                .map(QasmIr.Statement.While.class::cast)
                .findFirst()
                .orElseThrow();
        var outerIf = assertInstanceOf(QasmIr.Statement.If.class, rangeWhile.body().get(1));
        assertEquals(2, outerIf.thenBranch().size());
        assertInstanceOf(QasmIr.Statement.Assignment.class, outerIf.thenBranch().get(0));
        assertInstanceOf(QasmIr.Statement.Continue.class, outerIf.thenBranch().get(1));

        var innerWhile = assertInstanceOf(QasmIr.Statement.While.class, rangeWhile.body().get(2));
        assertEquals(2, innerWhile.body().size());
        assertInstanceOf(QasmIr.Statement.Assignment.class, innerWhile.body().get(0));
        assertInstanceOf(QasmIr.Statement.Continue.class, innerWhile.body().get(1));

        assertInstanceOf(QasmIr.Statement.Break.class, rangeWhile.body().get(3));

        var fn = program.functions().getFirst();
        var arrWhile = assertInstanceOf(QasmIr.Statement.While.class, fn.body().get(2));
        var arrCond = assertInstanceOf(QasmIr.Expression.Binary.class, arrWhile.condition());
        var castLen = assertInstanceOf(QasmIr.Expression.Cast.class, arrCond.right());
        var sizeofCall = assertInstanceOf(QasmIr.Expression.FunctionCall.class, castLen.operand());
        assertEquals(QasmIr.BuiltinFunction.SIZEOF, sizeofCall.function());
    }

    @Test
    void convertsSubroutinesQuantumCallsAndDissertationListing1() {
        var program = convert("""
                OPENQASM 3.0;
                include "stdgates.inc";
                input angle[64] theta;
                qubit[2] q;
                h q[0];
                cx q[0], q[1];
                rz(theta) q[1];
                cx q[0], q[1];
                h q[0];
                """);

        assertEquals(1, program.qubitAllocations().size());
        assertEquals(2, program.qubitAllocations().getFirst().size());
        assertEquals(1, program.inputs().size());
        assertEquals("theta", program.inputs().getFirst().name());
        assertEquals(QasmIr.ScalarType.FLOAT, program.inputs().getFirst().type());
        assertEquals(5, program.statements().size());

        var rzCall = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(2));
        assertEquals("rz", rzCall.gate().name());
        assertSame(
                program.inputs().getFirst(),
                assertInstanceOf(QasmIr.Expression.VariableReference.class, rzCall.arguments().getFirst()).variable()
        );
        assertEquals(Optional.empty(), program.functions().isEmpty() ? Optional.empty() : Optional.of(program.functions()));
    }

    @Test
    void convertsQuantumCallToFunctionAndGate() {
        var program = convert("""
                OPENQASM 3.0;
                qubit[2] q;
                bit b;
                gate my_x a {
                    U(pi, 0, pi) a;
                }
                def parity(int[32] bias, qubit[2] reg) -> bit {
                    bit r0 = measure reg[0];
                    bit r1 = measure reg[1];
                    return r0 ^ r1;
                }
                b = parity(0, q);
                my_x q[0];
                """);

        var assign = assertInstanceOf(QasmIr.Statement.Assignment.class, program.statements().get(1));
        var fnCall = assertInstanceOf(QasmIr.Expression.FunctionCall.class, assign.value());
        assertSame(program.functions().getFirst(), fnCall.function());
        assertEquals(QasmIr.ScalarType.BIT, program.functions().getFirst().returnType());
        assertEquals(2, fnCall.arguments().size());
        assertEquals(QasmIr.ScalarType.BIT, fnCall.type());

        var gateCall = assertInstanceOf(QasmIr.Statement.GateCall.class, program.statements().get(2));
        assertSame(program.gates().getFirst(), gateCall.gate());
    }
}
