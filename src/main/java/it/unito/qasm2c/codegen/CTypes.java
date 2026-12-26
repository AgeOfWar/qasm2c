package it.unito.qasm2c.codegen;

import it.unito.qasm2c.ir.QasmIr;

final class CTypes {
    private CTypes() {
    }

    public static String toCType(QasmIr.Type type) {
        return switch (type) {
            case QasmIr.ScalarType.BOOL, QasmIr.ScalarType.BIT -> "bool";
            case QasmIr.ScalarType.INT -> "int64_t";
            case QasmIr.ScalarType.UINT -> "uint64_t";
            case QasmIr.ScalarType.FLOAT -> "double";
            case QasmIr.ScalarType.COMPLEX -> "double complex";
            case QasmIr.Qubit _ -> "Qubit";
            case QasmIr.BitRegister _ -> "bool *";
            case QasmIr.QubitRegister _ -> "const Qubit *";
            case QasmIr.Array(var elementType, _) -> toCType(elementType) + " *";
            case QasmIr.ArrayReference _ -> throw new QasmCodegenException("Array references are not supported");
            case QasmIr.Void _ -> "void";
        };
    }

    public static String formatDeclaration(QasmIr.Type type, String name) {
        return switch (type) {
            case QasmIr.BitRegister(var size) -> "bool " + name + "[" + size + "]";
            case QasmIr.Array(var elementType, var dimensions) -> {
                var sb = new StringBuilder();
                if (elementType instanceof QasmIr.BitRegister(var bitSize)) {
                    sb.append("bool ").append(name);
                    for (var dimension : dimensions) {
                        sb.append("[").append(dimension).append("]");
                    }
                    sb.append("[").append(bitSize).append("]");
                } else {
                    sb.append(toCType(elementType)).append(" ").append(name);
                    for (var dimension : dimensions) {
                        sb.append("[").append(dimension).append("]");
                    }
                }
                yield sb.toString();
            }
            case QasmIr.QubitRegister(var size) -> "Qubit " + name + "[" + size + "]";
            case QasmIr.ArrayReference _ -> throw new QasmCodegenException("Array references are not supported");
            default -> toCType(type) + " " + name;
        };
    }

    public static String zeroInitializer(QasmIr.Type type) {
        return switch (type) {
            case QasmIr.ScalarType.BOOL, QasmIr.ScalarType.BIT -> "false";
            case QasmIr.BitRegister _ -> "{false}";
            case QasmIr.Array _, QasmIr.QubitRegister _ -> "{0}";
            default -> "0";
        };
    }
}
