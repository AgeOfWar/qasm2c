package it.unito.qasm2c;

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
    void noArgsFailsBecauseTranspilerIsNotImplemented() {
        var result = invoke("");
        assertEquals(1, result.exitCode());
        assertEquals("", result.stdout());
        assertTrue(result.stderr().contains("transpiler is not implemented"));
    }

    @Test
    void fileWithoutModeFlagFailsBecauseTranspilerIsNotImplemented(@TempDir Path tempDir) throws IOException {
        var file = tempDir.resolve("test.qasm");
        Files.writeString(file, "OPENQASM 3.0;", StandardCharsets.UTF_8);

        var result = invoke("", file.toString());
        assertEquals(1, result.exitCode());
        assertEquals("", result.stdout());
        assertTrue(result.stderr().contains("transpiler is not implemented"));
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
        }
    }

    @Test
    void invalidInvocationsAndErrorsReturnNonZero(@TempDir Path tempDir) {
        var conflict = invoke("", "--lex", "--parse");
        assertEquals(1, conflict.exitCode());
        assertTrue(conflict.stderr().contains("cannot combine"));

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
    }
}
