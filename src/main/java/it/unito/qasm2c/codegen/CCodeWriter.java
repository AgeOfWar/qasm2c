package it.unito.qasm2c.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;

final class CCodeWriter {
    private final Writer writer;
    private int indentLevel = 0;
    private boolean atLineStart = true;

    CCodeWriter(Writer writer) {
        this.writer = writer;
    }

    void indent() {
        indentLevel++;
    }

    void dedent() {
        if (indentLevel == 0) {
            throw new IllegalStateException("Indentation level cannot be negative");
        }
        indentLevel--;
    }

    void write(String str) {
        try {
            for (var i = 0; i < str.length(); i++) {
                var ch = str.charAt(i);
                if (ch == '\n') {
                    writer.write('\n');
                    atLineStart = true;
                } else {
                    if (atLineStart) {
                        for (var j = 0; j < indentLevel; j++) {
                            writer.write("    ");
                        }
                        atLineStart = false;
                    }
                    writer.write(ch);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void writeLine(String str) {
        write(str);
        write("\n");
    }

    void writeLine() {
        write("\n");
    }
}
