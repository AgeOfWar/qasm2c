package it.unito.qasm2c.semantic;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import it.unito.qasm2c.lexer.QasmLexer;
import it.unito.qasm2c.parser.QasmAst;
import it.unito.qasm2c.parser.QasmParser;

public class IncludeResolver {
    private final QasmLexer lexer;
    private final QasmParser parser;
    private final IncludeLoader includeLoader;

    public IncludeResolver(QasmLexer lexer, QasmParser parser, IncludeLoader includeLoader) {
        this.lexer = lexer;
        this.parser = parser;
        this.includeLoader = includeLoader;
    }

    public IncludeResolver(QasmLexer lexer, QasmParser parser, Path baseDir) {
        this(lexer, parser, new DefaultIncludeLoader(baseDir));
    }

    public IncludeResolver(QasmLexer lexer, QasmParser parser) {
        this(lexer, parser, new DefaultIncludeLoader());
    }

    public Map<String, QasmAst.Program> resolve(QasmAst.Program program, String sourcePath) {
        var includes = new HashMap<String, QasmAst.Program>();
        includes.put(sourcePath, null);
        resolve(program, includes);
        includes.remove(sourcePath);
        return includes;
    }

    private void resolve(QasmAst.Program program, Map<String, QasmAst.Program> includes) {
        for (var statement : program.statements()) {
            if (!(statement instanceof QasmAst.Include include)) continue;
            var path = include.path();

            if (includes.containsKey(path)) {
                if (includes.get(path) == null) throw new IllegalStateException("Circular include detected: " + path);
                continue;
            }

            includes.put(path, null);

            var includedProgram = loadAndParse(path);
            resolve(includedProgram, includes);
            
            includes.put(path, includedProgram);
        }
    }

    private QasmAst.Program loadAndParse(String path) {
        try (var reader = includeLoader.load(path)) {
            var tokens = lexer.tokenize(reader, path);
            return parser.parse(tokens);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public interface IncludeLoader {
        Reader load(String path);
    }

    public static class FileSystemIncludeLoader implements IncludeLoader {
        private final Path baseDir;

        public FileSystemIncludeLoader(Path baseDir) {
            this.baseDir = baseDir;
        }

        public FileSystemIncludeLoader() {
            this(Path.of("."));
        }

        @Override
        public Reader load(String path) {
            try {
                var resolvedPath = baseDir.resolve(path).normalize();
                return Files.newBufferedReader(resolvedPath, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to load include file: " + path, e);
            }
        }
    }

    public static class StdlibIncludeLoader implements IncludeLoader {
        @Override
        public Reader load(String path) {
            var inputStream = getClass().getResourceAsStream("/stdlib/" + path);
            if (inputStream == null) throw new IllegalArgumentException("Standard library include not found: " + path);
            return new InputStreamReader(inputStream, StandardCharsets.UTF_8);
        }
    }

    public static class DefaultIncludeLoader implements IncludeLoader {
        private final FileSystemIncludeLoader fileSystemLoader;
        private final StdlibIncludeLoader stdlibLoader = new StdlibIncludeLoader();

        public DefaultIncludeLoader(Path baseDir) {
            this.fileSystemLoader = new FileSystemIncludeLoader(baseDir);
        }

        public DefaultIncludeLoader() {
            this(Path.of("."));
        }

        @Override
        public Reader load(String path) {
            try {
                return fileSystemLoader.load(path);
            } catch (UncheckedIOException e) {
                try {
                    return stdlibLoader.load(path);
                } catch (IllegalArgumentException _) {
                    throw e;
                }
            }
        }
    }
}
