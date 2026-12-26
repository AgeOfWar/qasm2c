package it.unito.qasm2c.codegen;

import java.util.Objects;

public class QasmCodegenException extends RuntimeException {
    public QasmCodegenException(String message) {
        super(Objects.requireNonNull(message, "message must not be null"));
    }

    public QasmCodegenException(String message, Throwable cause) {
        super(Objects.requireNonNull(message, "message must not be null"), cause);
    }
}
