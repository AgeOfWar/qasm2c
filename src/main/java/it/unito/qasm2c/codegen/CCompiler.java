package it.unito.qasm2c.codegen;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public final class CCompiler {
    private enum CompilerKind {
        POSIX,
        MSVC,
        MSVC_VCVARS
    }

    private record Toolchain(CompilerKind kind, Path executable) {
    }

    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT)
            .contains("win");

    public CCompiler() {
    }

    public static boolean isAvailable() {
        return detectToolchain().isPresent();
    }

    public void compile(Path sourceDir, Path cFile, Path outputExecutable) throws IOException {
        Objects.requireNonNull(sourceDir, "sourceDir must not be null");
        Objects.requireNonNull(cFile, "cFile must not be null");
        Objects.requireNonNull(outputExecutable, "outputExecutable must not be null");

        var toolchain = detectToolchain().orElseThrow(() -> new QasmCodegenException(
                "No C compiler found (gcc/clang/cc/cl or Visual Studio vcvars64.bat)"
        ));

        var absSourceDir = sourceDir.toAbsolutePath().normalize();
        var absCFile = cFile.toAbsolutePath().normalize();
        var absOutput = outputExecutable.toAbsolutePath().normalize();
        var parent = absOutput.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        var sources = collectSources(absSourceDir, absCFile);
        switch (toolchain.kind()) {
            case POSIX -> runProcess(buildPosixCommand(toolchain.executable(), absSourceDir, sources, absOutput), absSourceDir);
            case MSVC, MSVC_VCVARS -> {
                var scratchDir = Files.createTempDirectory("qasm2c-obj-");
                try {
                    if (toolchain.kind() == CompilerKind.MSVC) {
                        runProcess(buildMsvcCommand(toolchain.executable(), absSourceDir, scratchDir, sources, absOutput), scratchDir);
                    } else {
                        var batchFile = scratchDir.resolve("build.bat");
                        var lines = new ArrayList<String>();
                        lines.add("@echo off");
                        lines.add("call \"" + toolchain.executable() + "\" >nul");
                        lines.add("if errorlevel 1 exit /b %errorlevel%");
                        var command = new StringBuilder();
                        command.append("cl /nologo /O2 /std:c11 /D_CRT_SECURE_NO_WARNINGS /I\"")
                                .append(absSourceDir)
                                .append("\"");
                        for (var source : sources) {
                            command.append(" \"").append(source).append("\"");
                        }
                        command.append(" /Fo\"").append(scratchDir).append("/\"");
                        command.append(" /Fe\"").append(absOutput).append("\"");
                        lines.add(command.toString());
                        Files.write(batchFile, lines, StandardCharsets.UTF_8);
                        runProcess(List.of("cmd.exe", "/c", batchFile.toString()), scratchDir);
                    }
                } finally {
                    deleteRecursively(scratchDir);
                }
            }
        }
    }

    private static List<Path> collectSources(Path buildDir, Path cFile) throws IOException {
        var sources = new ArrayList<Path>();
        sources.add(cFile);
        try (var stream = Files.list(buildDir)) {
            var runtimeSources = stream
                    .filter(path -> {
                        var name = path.getFileName().toString();
                        return name.startsWith("pauli_") && name.endsWith(".c");
                    })
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
            sources.addAll(runtimeSources);
        }
        return sources;
    }

    private static List<String> buildPosixCommand(Path compiler, Path buildDir, List<Path> sources, Path output) {
        var command = new ArrayList<String>();
        command.add(compiler.toString());
        command.add("-std=c11");
        command.add("-O2");
        command.add("-I" + buildDir);
        for (var source : sources) {
            command.add(source.toString());
        }
        command.add("-o");
        command.add(output.toString());
        command.add("-lm");
        return command;
    }

    private static List<String> buildMsvcCommand(
            Path compiler,
            Path sourceDir,
            Path objDir,
            List<Path> sources,
            Path output
    ) {
        var command = new ArrayList<String>();
        command.add(compiler.toString());
        command.add("/nologo");
        command.add("/O2");
        command.add("/std:c11");
        command.add("/D_CRT_SECURE_NO_WARNINGS");
        command.add("/I" + sourceDir);
        for (var source : sources) {
            command.add(source.toString());
        }
        command.add("/Fo" + objDir + "/");
        command.add("/Fe" + output);
        return command;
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

    private static void runProcess(List<String> command, Path workingDir) throws IOException {
        var process = new ProcessBuilder(command)
                .directory(workingDir.toFile())
                .redirectErrorStream(true)
                .start();
        var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new QasmCodegenException("C compilation interrupted", e);
        }
        if (exitCode != 0) {
            throw new QasmCodegenException("C compilation failed:\n" + output.strip());
        }
    }

    private static Optional<Toolchain> detectToolchain() {
        for (var name : new String[]{"gcc", "clang", "cc"}) {
            var found = findOnPath(name);
            if (found.isPresent()) {
                return Optional.of(new Toolchain(CompilerKind.POSIX, found.get()));
            }
        }
        if (WINDOWS) {
            var cl = findOnPath("cl");
            if (cl.isPresent()) {
                return Optional.of(new Toolchain(CompilerKind.MSVC, cl.get()));
            }
            var vcvars = findVcvars64();
            if (vcvars.isPresent()) {
                return Optional.of(new Toolchain(CompilerKind.MSVC_VCVARS, vcvars.get()));
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> findOnPath(String baseName) {
        var pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return Optional.empty();
        }
        var candidates = WINDOWS ? List.of(baseName + ".exe", baseName) : List.of(baseName);
        for (var entry : pathEnv.split(File.pathSeparator)) {
            if (entry.isBlank()) {
                continue;
            }
            var cleaned = entry.replace("\"", "");
            try {
                var dir = Path.of(cleaned);
                for (var candidate : candidates) {
                    var path = dir.resolve(candidate);
                    if (Files.isRegularFile(path)) {
                        return Optional.of(path);
                    }
                }
            } catch (InvalidPathException _) {
            }
        }
        return Optional.empty();
    }

    private static Optional<Path> findVcvars64() {
        var vswhere = Path.of("C:\\Program Files (x86)\\Microsoft Visual Studio\\Installer\\vswhere.exe");
        if (Files.isRegularFile(vswhere)) {
            try {
                var process = new ProcessBuilder(
                        vswhere.toString(),
                        "-latest",
                        "-products", "*",
                        "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
                        "-property", "installationPath"
                ).redirectErrorStream(false).start();
                var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                if (process.waitFor() == 0 && !output.isEmpty()) {
                    var candidate = Path.of(output, "VC", "Auxiliary", "Build", "vcvars64.bat");
                    if (Files.isRegularFile(candidate)) {
                        return Optional.of(candidate);
                    }
                }
            } catch (IOException | InvalidPathException _) {
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        var matches = new ArrayList<Path>();
        for (var root : List.of(
                Path.of("C:\\Program Files\\Microsoft Visual Studio"),
                Path.of("C:\\Program Files (x86)\\Microsoft Visual Studio")
        )) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (var years = Files.list(root)) {
                for (var year : years.toList()) {
                    if (!Files.isDirectory(year)) {
                        continue;
                    }
                    try (var editions = Files.list(year)) {
                        for (var edition : editions.toList()) {
                            var candidate = edition.resolve(Path.of("VC", "Auxiliary", "Build", "vcvars64.bat"));
                            if (Files.isRegularFile(candidate)) {
                                matches.add(candidate);
                            }
                        }
                    }
                }
            } catch (IOException _) {
            }
        }
        return matches.stream().max(Comparator.comparing(Path::toString));
    }
}
