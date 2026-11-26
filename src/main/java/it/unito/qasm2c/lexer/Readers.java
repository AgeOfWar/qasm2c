package it.unito.qasm2c.lexer;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;

public final class Readers {
    private Readers() {
    }

    public static int read(Reader reader) {
        try {
            return reader.read();
        } catch (IOException e) {
            throw new UncheckedIOException("Error reading from Reader", e);
        }
    }
}
