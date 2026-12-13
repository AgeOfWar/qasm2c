package it.unito.qasm2c;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.lexer.QasmLexerException;
import it.unito.qasm2c.parser.QasmParser;
import it.unito.qasm2c.parser.QasmParserException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

public class Main {
    private enum Mode {
        TRANSPILE,
        LEX,
        PARSE
    }

    public static void main(String[] args) {
        var exitCode = run(args, System.in, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        var mode = Mode.TRANSPILE;
        var inputPath = Optional.<Path>empty();
        var inputSpecified = false;
        var showHelp = false;

        for (var arg : args) {
            switch (arg) {
                case "-h", "--help" -> showHelp = true;
                case "--lex" -> {
                    if (mode == Mode.PARSE) {
                        err.println("Error: cannot combine --lex and --parse");
                        printUsage(err);
                        return 1;
                    }
                    mode = Mode.LEX;
                }
                case "--parse" -> {
                    if (mode == Mode.LEX) {
                        err.println("Error: cannot combine --lex and --parse");
                        printUsage(err);
                        return 1;
                    }
                    mode = Mode.PARSE;
                }
                case "-" -> {
                    if (inputSpecified) {
                        err.println("Error: multiple input files specified");
                        printUsage(err);
                        return 1;
                    }
                    inputSpecified = true;
                }
                default -> {
                    if (arg.startsWith("-")) {
                        err.println("Error: unknown option '" + arg + "'");
                        printUsage(err);
                        return 1;
                    }
                    if (inputSpecified) {
                        err.println("Error: multiple input files specified");
                        printUsage(err);
                        return 1;
                    }
                    inputPath = Optional.of(Path.of(arg));
                    inputSpecified = true;
                }
            }
        }

        if (showHelp) {
            printUsage(out);
            return 0;
        }

        if (mode == Mode.TRANSPILE) {
            err.println("Error: transpiler is not implemented yet. Use --lex or --parse.");
            printUsage(err);
            return 1;
        }

        try {
            if (inputPath.isPresent()) {
                var path = inputPath.get();
                try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    process(mode, reader, path.toString(), out);
                }
            } else {
                var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                process(mode, reader, "<stdin>", out);
            }
            return 0;
        } catch (QasmLexerException e) {
            err.println("Lexer error: " + e.getMessage());
            return 1;
        } catch (QasmParserException e) {
            err.println("Parser error: " + e.getMessage());
            return 1;
        } catch (IOException e) {
            err.println("I/O error: " + e.getMessage());
            return 1;
        } catch (UncheckedIOException e) {
            var message = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
            err.println("I/O error: " + message);
            return 1;
        }
    }

    private static void process(Mode mode, BufferedReader reader, String source, PrintStream out) {
        var lexer = new QasmLexer();
        switch (mode) {
            case LEX -> lexer.tokenize(reader, source).forEach(out::println);
            case PARSE -> out.println(new QasmParser().parse(lexer.tokenize(reader, source)));
            case TRANSPILE -> throw new IllegalStateException("Transpiler is not implemented yet");
        }
    }

    private static void printUsage(PrintStream stream) {
        stream.println("Usage: qasm2c [--lex | --parse] [file]");
        stream.println("  --lex       Print lexer token stream");
        stream.println("  --parse     Print parsed AST");
        stream.println("  -h, --help  Show this help message");
        stream.println("  [file]      Input OpenQASM 3.0 file (reads from stdin if omitted or '-')");
    }
}
