package it.unito.qasm2c.semantic;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.parser.QasmParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncludeMergerTest {
    private final QasmLexer lexer = new QasmLexer();
    private final QasmParser parser = new QasmParser();
    private final IncludeMerger merger = new IncludeMerger();

    private QasmAst.Program parse(String source, String sourceName) {
        return parser.parse(lexer.tokenize(source, sourceName));
    }

    @Test
    void programWithoutIncludesReturnsEqualProgram() {
        var program = parse("OPENQASM 3.0;\nqubit[2] q;\n", "main.qasm");
        assertEquals(program, merger.merge(program, Map.of()));
    }

    @Test
    void mergesNestedAndDiamondIncludesInOrderPreservingSourceSpans() {
        var common = parse("gate g0 a { U(0, 0, 0) a; }\n", "common.inc");
        var incA = parse("include \"common.inc\";\ngate ga a { g0 a; }\n", "a.inc");
        var incB = parse("include \"common.inc\";\ngate gb a { g0 a; }\n", "b.inc");
        var main = parse(
                "OPENQASM 3.0;\nqubit[1] q;\ninclude \"a.inc\";\ninclude \"b.inc\";\nga q[0];\n",
                "main.qasm"
        );

        var includes = Map.of(
                "main.qasm", main,
                "a.inc", incA,
                "b.inc", incB,
                "common.inc", common
        );
        var merged = merger.merge(main, includes);

        assertEquals(main.version(), merged.version());
        assertEquals(main.span(), merged.span());
        assertFalse(merged.statements().stream().anyMatch(s -> s instanceof QasmAst.Include));

        assertEquals(6, merged.statements().size());
        var qubitDecl = (QasmAst.QuantumDeclaration) merged.statements().get(0);
        var g0FromA = (QasmAst.GateDeclaration) merged.statements().get(1);
        var ga = (QasmAst.GateDeclaration) merged.statements().get(2);
        var g0FromB = (QasmAst.GateDeclaration) merged.statements().get(3);
        var gb = (QasmAst.GateDeclaration) merged.statements().get(4);
        var call = (QasmAst.GateCall) merged.statements().get(5);

        assertEquals("q", qubitDecl.name());
        assertEquals("main.qasm", qubitDecl.span().source());
        assertEquals(List.of("g0", "ga", "g0", "gb"), List.of(g0FromA.name(), ga.name(), g0FromB.name(), gb.name()));
        assertEquals("common.inc", g0FromA.span().source());
        assertEquals("a.inc", ga.span().source());
        assertEquals("common.inc", g0FromB.span().source());
        assertEquals("b.inc", gb.span().source());
        assertEquals("ga", call.name());
        assertEquals("main.qasm", call.span().source());
    }

    @Test
    void integratesWithIncludeResolverForBaseDirAndStdlib(@TempDir Path tempDir) throws IOException {
        Files.writeString(
                tempDir.resolve("custom.inc"),
                "gate bell a, b { h a; cx a, b; }\n",
                StandardCharsets.UTF_8
        );
        var mainPath = tempDir.resolve("main.qasm");
        var mainSource = """
                OPENQASM 3.0;
                include "stdgates.inc";
                include "custom.inc";
                qubit[2] q;
                bell q[0], q[1];
                """;
        Files.writeString(mainPath, mainSource, StandardCharsets.UTF_8);

        var program = parse(mainSource, "main.qasm");
        var resolver = new IncludeResolver(lexer, parser, tempDir);
        var includes = resolver.resolve(program, "main.qasm");
        var merged = merger.merge(program, includes);

        assertFalse(merged.statements().stream().anyMatch(s -> s instanceof QasmAst.Include));
        assertTrue(merged.statements().stream()
                .anyMatch(s -> s instanceof QasmAst.GateDeclaration g && g.name().equals("h") && g.span().source().equals("stdgates.inc")));
        assertTrue(merged.statements().stream()
                .anyMatch(s -> s instanceof QasmAst.GateDeclaration g && g.name().equals("bell") && g.span().source().equals("custom.inc")));
        assertTrue(merged.statements().stream()
                .anyMatch(s -> s instanceof QasmAst.GateCall call && call.name().equals("bell") && call.span().source().equals("main.qasm")));
    }

    @Test
    void rejectsMissingAndCyclicIncludes() {
        var withMissing = parse("OPENQASM 3.0;\ninclude \"missing.inc\";\n", "main.qasm");
        assertThrows(IllegalArgumentException.class, () -> merger.merge(withMissing, Map.of()));

        var a = parse("include \"b.inc\";\n", "a.inc");
        var b = parse("include \"a.inc\";\n", "b.inc");
        var main = parse("OPENQASM 3.0;\ninclude \"a.inc\";\n", "main.qasm");
        assertThrows(
                IllegalStateException.class,
                () -> merger.merge(main, Map.of("main.qasm", main, "a.inc", a, "b.inc", b))
        );
    }
}
