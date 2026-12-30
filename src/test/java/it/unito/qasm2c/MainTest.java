package it.unito.qasm2c;

import it.unito.qasm2c.codegen.CCompiler;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {
    private record RunResult(int exitCode, String stdout, String stderr) {
    }

    private RunResult invoke(String stdin, String... args) {
        var in = new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8));
        var outBytes = new ByteArrayOutputStream();
        var errBytes = new ByteArrayOutputStream();
        var exitCode = Main.run(
                args,
                in,
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8)
        );
        return new RunResult(
                exitCode,
                outBytes.toString(StandardCharsets.UTF_8),
                errBytes.toString(StandardCharsets.UTF_8)
        );
    }

    @Test
    void transpilesBellFromStdin() {
        var source = """
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                output bit[2] c;
                h q[0];
                cx q[0], q[1];
                c = measure q;
                """;

        var result = invoke(source);
        assertEquals(0, result.exitCode());
        assertEquals("", result.stderr());
        assertTrue(result.stdout().contains("#include <stdbool.h>"));
        assertTrue(result.stdout().contains("#include <stddef.h>"));
        assertTrue(result.stdout().contains("#include \"pauli_runtime.h\""));
        assertFalse(result.stdout().contains("#include <stdio.h>"));
        assertFalse(result.stdout().contains("#include <stdint.h>"));
        assertFalse(result.stdout().contains("#include <stdlib.h>"));
        assertFalse(result.stdout().contains("#include <string.h>"));
        assertFalse(result.stdout().contains("#include <complex.h>"));
        assertFalse(result.stdout().contains("#include <math.h>"));
        assertTrue(result.stdout().contains("static void x(Qubit a) {"));
        assertTrue(result.stdout().contains("static void h(Qubit a) {"));
        assertTrue(result.stdout().contains("static void cx(Qubit a, Qubit b) {"));
        assertTrue(result.stdout().contains("U(PI, 0, PI, a);"));
        assertTrue(result.stdout().contains("gphase(-PI / 2);"));
        assertTrue(result.stdout().contains("ctrl_begin(a);"));
        assertTrue(result.stdout().contains("ctrl_end();"));
        assertTrue(result.stdout().contains("""
                static void circuit(void) {
                    const Qubit q[2] = {0, 1};
                    bool c[2] = {false};

                    h(q[0]);
                    cx(q[0], q[1]);
                    measure_register(q, c, 2);

                    output_bits("c", c, 2);
                }

                int main(int argc, char **argv) {
                    size_t shots = parse_args(&argc, argv, 0, "");

                    for (size_t shot = 0; shot < shots; ++shot) {
                        pauli_tape_init(2);
                        circuit();
                        pauli_tape_free();
                    }

                    print_output();
                    return 0;
                }"""));
        assertFalse(result.stdout().contains("GateContext"));
        assertFalse(result.stdout().contains("3.141592653589793"));
        assertFalse(result.stdout().contains("typedef struct"));
    }

    @Test
    void transpilesInverseAndNegativeControlModifiers() {
        var source = """
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                output bit[2] c;
                inv @ h q[0];
                negctrl @ x q[0], q[1];
                c = measure q;
                """;

        var result = invoke(source);
        assertEquals(0, result.exitCode());
        assertEquals("", result.stderr());
        assertTrue(result.stdout().contains("inv_begin();"));
        assertTrue(result.stdout().contains("inv_end();"));
        assertTrue(result.stdout().contains("negctrl_begin("));
        assertTrue(result.stdout().contains("ctrl_end();"));
    }

    @Test
    void emitsMathConstantMacrosForClassicalOnlyPrograms() {
        var source = """
                OPENQASM 3.0;
                output float[64] p;
                output float[64] t;
                output float[64] e;
                p = pi;
                t = tau;
                e = euler;
                """;

        var result = invoke(source);
        assertEquals(0, result.exitCode());
        assertEquals("", result.stderr());
        assertFalse(result.stdout().contains("pauli_runtime.h"));
        assertTrue(result.stdout().contains("#define PI 3.14159265358979323846"));
        assertTrue(result.stdout().contains("#define TAU 6.28318530717958647692"));
        assertTrue(result.stdout().contains("#define EULER 2.71828182845904523536"));
        assertTrue(result.stdout().contains("p = PI;"));
        assertTrue(result.stdout().contains("t = TAU;"));
        assertTrue(result.stdout().contains("e = EULER;"));
    }

    @Test
    void emitsOnlyRequiredStandardHeaders() {
        var minimal = invoke("""
                OPENQASM 3.0;
                output int[64] x;
                x = 1;
                """);
        assertEquals(0, minimal.exitCode(), minimal.stderr());
        assertEquals("", minimal.stderr());
        assertTrue(minimal.stdout().contains("#include <stdio.h>"));
        assertTrue(minimal.stdout().contains("#include <stdint.h>"));
        assertFalse(minimal.stdout().contains("#include <stdbool.h>"));
        assertFalse(minimal.stdout().contains("#include <stddef.h>"));
        assertFalse(minimal.stdout().contains("#include <stdlib.h>"));
        assertFalse(minimal.stdout().contains("#include <string.h>"));
        assertFalse(minimal.stdout().contains("#include <complex.h>"));
        assertFalse(minimal.stdout().contains("#include <math.h>"));

        var full = invoke("""
                OPENQASM 3.0;
                input float[64] theta;
                bit[2] a = "01";
                bit[2] b = "10";
                output bool same;
                output float[64] s;
                output complex[float[64]] z;
                same = a == b;
                s = sin(theta);
                z = 1.0 + 2.0im;
                end;
                """);
        assertEquals(0, full.exitCode(), full.stderr());
        assertEquals("", full.stderr());
        assertTrue(full.stdout().contains("#include <stdio.h>"));
        assertTrue(full.stdout().contains("#include <stdbool.h>"));
        assertTrue(full.stdout().contains("#include <stdlib.h>"));
        assertTrue(full.stdout().contains("#include <string.h>"));
        assertTrue(full.stdout().contains("#include <complex.h>"));
        assertTrue(full.stdout().contains("#include <math.h>"));
        assertFalse(full.stdout().contains("#include <stdint.h>"));
        assertFalse(full.stdout().contains("#include <stddef.h>"));
    }

    @Test
    void omitsSuperfluousLongLongSuffixesAndKeepsRequiredOnes() {
        var result = invoke("""
                OPENQASM 3.0;
                input int[64] n;
                output int[64] small;
                output int[64] big;
                output int[64] shifted;
                small = 42;
                big = 5000000000;
                shifted = 1 << n;
                """);
        assertEquals(0, result.exitCode(), result.stderr());
        assertEquals("", result.stderr());
        assertTrue(result.stdout().contains("small = 42;"));
        assertFalse(result.stdout().contains("42LL"));
        assertTrue(result.stdout().contains("big = 5000000000LL;"));
        assertTrue(result.stdout().contains("shifted = 1LL << n;"));
    }

    @Test
    void transpilesFileToOutputPath(@TempDir Path tempDir) throws IOException {
        var input = tempDir.resolve("bell.qasm");
        var output = tempDir.resolve("bell.c");
        Files.writeString(input, """
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                bit[2] c;
                h q[0];
                cx q[0], q[1];
                c = measure q;
                """, StandardCharsets.UTF_8);

        var result = invoke("", "-o", output.toString(), input.toString());
        assertEquals(0, result.exitCode());
        assertEquals("", result.stderr());
        assertEquals("", result.stdout());

        var generated = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(generated.contains("#include \"pauli_runtime.h\""));
        assertTrue(generated.contains("int main(int argc, char **argv) {"));

        for (var fileName : new String[]{
                "pauli_runtime.h",
                "pauli_common.h", "pauli_common.c",
                "pauli_tape.h", "pauli_tape.c",
                "pauli_gates.h", "pauli_gates.c",
                "pauli_state.h", "pauli_state.c",
                "pauli_propagation.h", "pauli_propagation.c",
                "pauli_measure.h", "pauli_measure.c",
                "pauli_shots.h", "pauli_shots.c"
        }) {
            assertTrue(Files.isRegularFile(tempDir.resolve(fileName)), "Missing runtime file: " + fileName);
        }
    }

    @Test
    void doesNotCopyRuntimeForClassicalOnlyFileOutput(@TempDir Path tempDir) throws IOException {
        var input = tempDir.resolve("classic.qasm");
        var output = tempDir.resolve("classic.c");
        Files.writeString(input, """
                OPENQASM 3.0;
                output int[64] x;
                x = 42;
                """, StandardCharsets.UTF_8);

        var result = invoke("", "-o", output.toString(), input.toString());
        assertEquals(0, result.exitCode());
        assertEquals("", result.stderr());
        assertTrue(Files.isRegularFile(output));
        assertFalse(Files.exists(tempDir.resolve("pauli_runtime.h")));
    }

    @Test
    void lexOptionPrintsTokensFromStdinAndFile(@TempDir Path tempDir) throws IOException {
        var source = "OPENQASM 3.0;";
        var stdinResult = invoke(source, "--lex");
        assertEquals(0, stdinResult.exitCode());
        assertEquals("", stdinResult.stderr());
        assertTrue(stdinResult.stdout().contains("OpenQasm"));
        assertTrue(stdinResult.stdout().contains("VersionSpecifier[value=3.0]"));
        assertTrue(stdinResult.stdout().contains("Semicolon"));
        assertTrue(stdinResult.stdout().contains("Eof"));
        assertTrue(stdinResult.stdout().contains("source=<stdin>"));

        var file = tempDir.resolve("lex.qasm");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        var fileResult = invoke("", "--lex", file.toString());
        assertEquals(0, fileResult.exitCode());
        assertEquals("", fileResult.stderr());
        assertTrue(fileResult.stdout().contains("OpenQasm"));
        assertTrue(fileResult.stdout().contains("source=" + file));
    }

    @Test
    void parseOptionPrintsAstFromStdinAndFile(@TempDir Path tempDir) throws IOException {
        var source = "OPENQASM 3.0;\nqubit[1] q;";
        var stdinResult = invoke(source, "--parse");
        assertEquals(0, stdinResult.exitCode());
        assertEquals("", stdinResult.stderr());
        assertTrue(stdinResult.stdout().contains("Program[version=Optional[3.0]"));
        assertTrue(stdinResult.stdout().contains("QuantumDeclaration[type=QubitType["));
        assertTrue(stdinResult.stdout().contains("name=q,"));
        assertTrue(stdinResult.stdout().contains("source=<stdin>"));

        var file = tempDir.resolve("parse.qasm");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        var fileResult = invoke("", "--parse", file.toString());
        assertEquals(0, fileResult.exitCode());
        assertEquals("", fileResult.stderr());
        assertTrue(fileResult.stdout().contains("Program[version=Optional[3.0]"));
        assertTrue(fileResult.stdout().contains("source=" + file));
    }

    @Test
    void helpOptionsPrintUsageToStdout() {
        for (var flag : new String[]{"-h", "--help"}) {
            var result = invoke("", flag);
            assertEquals(0, result.exitCode());
            assertEquals("", result.stderr());
            assertTrue(result.stdout().contains("--lex"));
            assertTrue(result.stdout().contains("--parse"));
            assertTrue(result.stdout().contains("--build"));
            assertTrue(result.stdout().contains("--output"));
            assertFalse(result.stdout().contains("--no-embed-runtime"));
        }
    }

    @Test
    void buildsExecutableFromFile(@TempDir Path tempDir) throws IOException, InterruptedException {
        Assumptions.assumeTrue(CCompiler.isAvailable(), "No C compiler available");

        var input = tempDir.resolve("bell.qasm");
        var isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        var executable = tempDir.resolve(isWindows ? "bell.exe" : "bell");
        Files.writeString(input, """
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                output bit[2] c;
                h q[0];
                cx q[0], q[1];
                c = measure q;
                """, StandardCharsets.UTF_8);

        var result = invoke("", "--build", input.toString());
        assertEquals(0, result.exitCode(), result.stderr());
        assertEquals("", result.stderr());
        assertTrue(Files.isRegularFile(executable));
        assertFalse(Files.exists(tempDir.resolve("pauli_runtime.h")));
        assertFalse(Files.exists(tempDir.resolve("bell.c")));

        var process = new ProcessBuilder(executable.toString(), "--shots=20")
                .redirectErrorStream(true)
                .start();
        var stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), stdout);
        assertTrue(stdout.contains("Shots: 20"), stdout);
        assertTrue(stdout.contains("[c]"), stdout);

        var maxWeightEq = new ProcessBuilder(executable.toString(), "--max-weight=1", "--shots=20")
                .redirectErrorStream(true)
                .start();
        var maxWeightEqOut = new String(maxWeightEq.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, maxWeightEq.waitFor(), maxWeightEqOut);
        assertTrue(maxWeightEqOut.contains("Shots: 20"), maxWeightEqOut);

        var maxWeightSpace = new ProcessBuilder(executable.toString(), "--max-weight", "0")
                .redirectErrorStream(true)
                .start();
        var maxWeightSpaceOut = new String(maxWeightSpace.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, maxWeightSpace.waitFor(), maxWeightSpaceOut);

        for (var invalidArg : new String[]{"--max-weight=-1", "--max-weight=abc"}) {
            var invalid = new ProcessBuilder(executable.toString(), invalidArg)
                    .redirectErrorStream(true)
                    .start();
            var invalidOut = new String(invalid.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(invalid.waitFor() != 0, "Expected nonzero exit for " + invalidArg + ": " + invalidOut);
        }
    }

    @Test
    void buildsExecutableAndEmitsCWithBuildAndOutput(@TempDir Path tempDir) throws IOException, InterruptedException {
        Assumptions.assumeTrue(CCompiler.isAvailable(), "No C compiler available");

        var input = tempDir.resolve("bell.qasm");
        var outDir = tempDir.resolve("out");
        var cOutput = outDir.resolve("bell.c");
        var isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        var executable = outDir.resolve(isWindows ? "bell.exe" : "bell");
        Files.writeString(input, """
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit[2] q;
                output bit[2] c;
                h q[0];
                cx q[0], q[1];
                c = measure q;
                """, StandardCharsets.UTF_8);

        var result = invoke("", "--build", "-o", cOutput.toString(), input.toString());
        assertEquals(0, result.exitCode(), result.stderr());
        assertEquals("", result.stderr());
        assertTrue(Files.isRegularFile(cOutput));
        assertTrue(Files.isRegularFile(outDir.resolve("pauli_runtime.h")));
        assertTrue(Files.isRegularFile(executable));
        assertFalse(Files.exists(outDir.resolve("build.bat")));
        try (var files = Files.list(outDir)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".obj")));
        }

        var process = new ProcessBuilder(executable.toString(), "--shots=20")
                .redirectErrorStream(true)
                .start();
        var stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), stdout);
        assertTrue(stdout.contains("Shots: 20"), stdout);
        assertTrue(stdout.contains("[c]"), stdout);
    }

    @Test
    void invalidInvocationsAndErrorsReturnNonZero(@TempDir Path tempDir) {
        var conflict = invoke("", "--lex", "--parse");
        assertEquals(1, conflict.exitCode());
        assertTrue(conflict.stderr().contains("cannot combine"));

        var buildConflictLex = invoke("", "--build", "--lex");
        assertEquals(1, buildConflictLex.exitCode());
        assertTrue(buildConflictLex.stderr().contains("cannot combine"));

        var buildConflictParse = invoke("", "--parse", "--build");
        assertEquals(1, buildConflictParse.exitCode());
        assertTrue(buildConflictParse.stderr().contains("cannot combine"));

        var missingOut = invoke("", "-o");
        assertEquals(1, missingOut.exitCode());
        assertTrue(missingOut.stderr().contains("missing output file"));

        var unknown = invoke("", "--invalid");
        assertEquals(1, unknown.exitCode());
        assertTrue(unknown.stderr().contains("unknown option"));

        var missing = invoke("", "--lex", tempDir.resolve("missing.qasm").toString());
        assertEquals(1, missing.exitCode());
        assertTrue(missing.stderr().contains("I/O error:"));

        var lexError = invoke("OPENQASM 3.0; ?", "--lex");
        assertEquals(1, lexError.exitCode());
        assertTrue(lexError.stderr().contains("Lexer error:"));

        var parseError = invoke("qubit[1] q", "--parse");
        assertEquals(1, parseError.exitCode());
        assertTrue(parseError.stderr().contains("Parser error:"));

        var semanticError = invoke("OPENQASM 3.0;\nunknown_var = 1;");
        assertEquals(1, semanticError.exitCode());
        assertTrue(semanticError.stderr().contains("Semantic error:"));

        var codegenError = invoke("""
                OPENQASM 3.0;
                include "stdgates.inc";
                qubit q;
                s q;
                """);
        assertEquals(1, codegenError.exitCode());
        assertTrue(codegenError.stderr().contains("Codegen error:"));
    }
}
