package it.unito.qasm2c.codegen;

import java.util.EnumSet;
import java.util.Set;

import it.unito.qasm2c.ir.QasmIr;

final class CIncludes {
    enum StandardHeader {
        STDIO("<stdio.h>"),
        STDBOOL("<stdbool.h>"),
        STDDEF("<stddef.h>"),
        STDINT("<stdint.h>"),
        STDLIB("<stdlib.h>"),
        STRING("<string.h>"),
        COMPLEX("<complex.h>"),
        MATH("<math.h>");

        private final String includeToken;

        StandardHeader(String includeToken) {
            this.includeToken = includeToken;
        }
    }

    private final Set<StandardHeader> headers = EnumSet.noneOf(StandardHeader.class);

    void require(StandardHeader header) {
        headers.add(header);
    }

    void requireForType(QasmIr.Type type) {
        switch (type) {
            case QasmIr.ScalarType.BOOL, QasmIr.ScalarType.BIT -> require(StandardHeader.STDBOOL);
            case QasmIr.BitRegister _ -> require(StandardHeader.STDBOOL);
            case QasmIr.ScalarType.INT, QasmIr.ScalarType.UINT -> require(StandardHeader.STDINT);
            case QasmIr.ScalarType.COMPLEX -> require(StandardHeader.COMPLEX);
            case QasmIr.Array(var elementType, _) -> requireForType(elementType);
            case QasmIr.ScalarType.FLOAT -> {
            }
            case QasmIr.Qubit _, QasmIr.QubitRegister _, QasmIr.ArrayReference _, QasmIr.Void _ -> {
            }
        }
    }

    void emitTo(CCodeWriter writer) {
        if (headers.isEmpty()) {
            return;
        }
        for (var header : headers) {
            writer.writeLine("#include " + header.includeToken);
        }
        writer.writeLine();
    }
}
