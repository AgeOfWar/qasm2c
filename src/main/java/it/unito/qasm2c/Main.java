package it.unito.qasm2c;

import it.unito.qasm2c.codegen.CCodeGenerator;
import it.unito.qasm2c.codegen.CCompiler;
import it.unito.qasm2c.codegen.QasmCodegenException;
import it.unito.qasm2c.ir.DeadCodeEliminator;
import it.unito.qasm2c.ir.QasmIrConverter;
import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.lexer.QasmLexerException;
import it.unito.qasm2c.parser.QasmParser;
import it.unito.qasm2c.parser.QasmParserException;
import it.unito.qasm2c.semantic.IncludeMerger;
import it.unito.qasm2c.semantic.IncludeResolver;
import it.unito.qasm2c.semantic.QasmSemanticAnalyzer;
import it.unito.qasm2c.semantic.QasmSemanticException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;

public class Main {
    private enum Mode {
        TRANSPILE,
        BUILD,
        LEX,
        PARSE
    }

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT)
            .contains("win");

    public static void main(String[] args) {
        var exitCode = run(args, System.in, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        var mode = Mode.TRANSPILE;
        var inputPath = Optional.<Path>empty();
        var outputPath = Optional.<Path>empty();
        var inputSpecified = false;
        var showHelp = false;

        for (var i = 0; i < args.length; i++) {
            var arg = args[i];
            switch (arg) {
                case "-h", "--help" -> showHelp = true;
                case "--lex" -> {
                    if (mode == Mode.PARSE || mode == Mode.BUILD) {
                        err.println("Error: cannot combine --lex with --parse or --build");
                        printUsage(err);
                        return 1;
                    }
                    mode = Mode.LEX;
                }
                case "--parse" -> {
                    if (mode == Mode.LEX || mode == Mode.BUILD) {
                        err.println("Error: cannot combine --parse with --lex or --build");
                        printUsage(err);
                        return 1;
                    }
                    mode = Mode.PARSE;
                }
                case "-b", "--build" -> {
                    if (mode == Mode.LEX || mode == Mode.PARSE) {
                        err.println("Error: cannot combine --build with --lex or --parse");
                        printUsage(err);
                        return 1;
                    }
                    mode = Mode.BUILD;
                }
                case "-o", "--output" -> {
                    if (i + 1 >= args.length) {
                        err.println("Error: missing output file after '" + arg + "'");
                        printUsage(err);
                        return 1;
                    }
                    if (outputPath.isPresent()) {
                        err.println("Error: multiple output files specified");
                        printUsage(err);
                        return 1;
                    }
                    outputPath = Optional.of(Path.of(args[++i]));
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

        try {
            if (inputPath.isPresent()) {
                var path = inputPath.get();
                var baseDir = path.toAbsolutePath().getParent();
                try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    process(mode, reader, path.toString(), baseDir, outputPath, out);
                }
            } else {
                var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                process(mode, reader, "<stdin>", null, outputPath, out);
            }
            return 0;
        } catch (QasmLexerException e) {
            err.println("Lexer error: " + e.getMessage());
            return 1;
        } catch (QasmParserException e) {
            err.println("Parser error: " + e.getMessage());
            return 1;
        } catch (QasmSemanticException e) {
            err.println("Semantic error: " + e.getMessage());
            return 1;
        } catch (QasmCodegenException | UnsupportedOperationException e) {
            err.println("Codegen error: " + e.getMessage());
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

    private static void process(
            Mode mode,
            BufferedReader reader,
            String source,
            Path baseDir,
            Optional<Path> outputPath,
            PrintStream out
    ) throws IOException {
        var lexer = new QasmLexer();
        var parser = new QasmParser();
        switch (mode) {
            case LEX -> lexer.tokenize(reader, source).forEach(out::println);
            case PARSE -> out.println(parser.parse(lexer.tokenize(reader, source)));
            case TRANSPILE, BUILD -> {
                var tokens = lexer.tokenize(reader, source);
                var ast = parser.parse(tokens);
                var resolver = baseDir != null
                        ? new IncludeResolver(lexer, parser, baseDir)
                        : new IncludeResolver(lexer, parser);
                var includes = resolver.resolve(ast, source);
                var merged = new IncludeMerger().merge(ast, includes);
                var analyzed = new QasmSemanticAnalyzer().analyze(merged);
                var ir = new DeadCodeEliminator().eliminate(new QasmIrConverter().convert(analyzed));
                var generator = new CCodeGenerator();

                if (mode == Mode.BUILD && outputPath.isPresent()) {
                    var target = outputPath.get().toAbsolutePath().normalize();
                    var parent = target.getParent();
                    Files.createDirectories(parent);
                    var baseName = stripOutputExtension(target.getFileName().toString());
                    var cFile = parent.resolve(baseName + ".c");
                    var exeFile = parent.resolve(WINDOWS ? baseName + ".exe" : baseName);
                    try (var writer = Files.newBufferedWriter(cFile, StandardCharsets.UTF_8)) {
                        generator.generate(ir, writer);
                    }
                    if (!ir.qubitAllocations().isEmpty()) {
                        CCodeGenerator.copyRuntime(parent);
                    }
                    new CCompiler().compile(parent, cFile, exeFile);
                } else if (mode == Mode.BUILD) {
                    var targetExe = resolveExecutablePath(source);
                    var buildDir = Files.createTempDirectory("qasm2c-build-");
                    try {
                        var cFile = buildDir.resolve("program.c");
                        try (var writer = Files.newBufferedWriter(cFile, StandardCharsets.UTF_8)) {
                            generator.generate(ir, writer);
                        }
                        if (!ir.qubitAllocations().isEmpty()) {
                            CCodeGenerator.copyRuntime(buildDir);
                        }
                        new CCompiler().compile(buildDir, cFile, targetExe);
                    } finally {
                        deleteRecursively(buildDir);
                    }
                } else if (outputPath.isPresent()) {
                    var target = outputPath.get().toAbsolutePath().normalize();
                    var parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    try (var writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
                        generator.generate(ir, writer);
                    }
                    if (!ir.qubitAllocations().isEmpty()) {
                        CCodeGenerator.copyRuntime(parent);
                    }
                } else {
                    var writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
                    generator.generate(ir, writer);
                    writer.flush();
                }
            }
        }
    }

    private static String stripOutputExtension(String fileName) {
        var lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".c")) {
            return fileName.substring(0, fileName.length() - 2);
        }
        if (lower.endsWith(".exe")) {
            return fileName.substring(0, fileName.length() - 4);
        }
        return fileName;
    }

    private static Path resolveExecutablePath(String source) {
        if ("<stdin>".equals(source)) {
            return Path.of(WINDOWS ? "a.exe" : "a.out").toAbsolutePath().normalize();
        }
        var input = Path.of(source).toAbsolutePath().normalize();
        var fileName = input.getFileName().toString();
        var dotIndex = fileName.lastIndexOf('.');
        var baseName = dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
        return input.resolveSibling(WINDOWS ? baseName + ".exe" : baseName);
    }

    private static void deleteRecursively(Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException _) {
                }
            });
        } catch (IOException _) {
        }
    }

    private static void printUsage(PrintStream stream) {
        stream.println("Usage: qasm2c [--lex | --parse | --build] [-o file] [file]");
        stream.println("  --lex               Print lexer token stream");
        stream.println("  --parse             Print parsed AST");
        stream.println("  -b, --build         Compile generated C code into an executable");
        stream.println("  -o, --output <file> Write generated C code (and runtime); with --build emits both C and executable");
        stream.println("  -h, --help          Show this help message");
        stream.println("  [file]              Input OpenQASM 3.0 file (reads from stdin if omitted or '-')");
    }
}
