package it.unito.qasm2c.codegen;

import java.text.Normalizer;
import java.util.Objects;
import java.util.Set;

final class CIdentifiers {
    private static final Set<String> C_RESERVED = Set.of(
            "auto", "break", "case", "char", "const", "continue", "default", "do",
            "double", "else", "enum", "extern", "float", "for", "goto", "if",
            "inline", "int", "long", "register", "restrict", "return", "short",
            "signed", "sizeof", "static", "struct", "switch", "typedef", "union",
            "unsigned", "void", "volatile", "while", "_Bool", "_Complex", "_Imaginary",
            "bool", "true", "false", "complex", "I", "main",
            "printf", "fprintf", "fputs", "putchar",
            "malloc", "calloc", "realloc", "free", "exit", "abort", "strtod", "strtol",
            "strtoll", "strtoull", "rand", "srand", "time",
            "abs", "fabs", "pow", "cpow", "sqrt", "sin", "cos", "tan", "asin", "acos",
            "atan", "atan2", "exp", "log", "ceil", "floor", "fmod", "creal", "cimag",
            "conj", "isfinite",
            "memset", "memcpy", "memcmp", "strcmp", "strlen",
            "stderr", "NULL", "EXIT_FAILURE", "EXIT_SUCCESS",
            "INT64_MIN", "NAN", "INFINITY", "RAND_MAX",
            "Qubit", "PI", "TAU", "EULER",
            "U", "gphase", "reset", "measure", "measure_register",
            "parse_args", "output_bits", "output_bit", "output_bool",
            "output_int", "output_uint", "output_float", "output_complex", "print_output",
            "ctrl_begin", "negctrl_begin", "ctrl_end", "inv_begin", "inv_end",
            "Pauli", "PAULI_I", "PAULI_X", "PAULI_Y", "PAULI_Z",
            "PauliOpKind", "PauliOp", "PauliTape", "PauliState"
    );

    private CIdentifiers() {
    }

    static String sanitize(String name) {
        Objects.requireNonNull(name, "name must not be null");
        var normalized = Normalizer.normalize(name, Normalizer.Form.NFD);
        var sb = new StringBuilder(normalized.length());
        for (var i = 0; i < normalized.length(); i++) {
            var ch = normalized.charAt(i);
            if (Character.getType(ch) == Character.NON_SPACING_MARK) {
                continue;
            }
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '_') {
                sb.append(ch);
            } else if (ch == '$') {
                sb.append("tmp_");
            } else {
                var greek = greekName(ch);
                if (greek != null) {
                    sb.append(greek);
                } else {
                    sb.append(String.format("u%04x", (int) ch));
                }
            }
        }
        var result = sb.toString();
        if (result.isEmpty()
                || Character.isDigit(result.charAt(0))
                || result.startsWith("__")
                || (result.length() >= 2 && result.charAt(0) == '_' && Character.isUpperCase(result.charAt(1)))) {
            result = "v_" + result;
        }
        if (C_RESERVED.contains(result)
                || result.startsWith("pauli_")
                || result.startsWith("qasm2c_")
                || result.startsWith("QASM2C_")) {
            result = result + "_";
        }
        return result;
    }

    private static String greekName(char ch) {
        return switch (Character.toLowerCase(ch)) {
            case 'α' -> "alpha";
            case 'β' -> "beta";
            case 'γ' -> "gamma";
            case 'δ' -> "delta";
            case 'ε' -> "epsilon";
            case 'ζ' -> "zeta";
            case 'η' -> "eta";
            case 'θ' -> "theta";
            case 'ι' -> "iota";
            case 'κ' -> "kappa";
            case 'λ' -> "lambda";
            case 'μ' -> "mu";
            case 'ν' -> "nu";
            case 'ξ' -> "xi";
            case 'ο' -> "omicron";
            case 'π' -> "pi";
            case 'ρ' -> "rho";
            case 'σ', 'ς' -> "sigma";
            case 'τ' -> "tau";
            case 'υ' -> "upsilon";
            case 'φ', 'ϕ' -> "phi";
            case 'χ' -> "chi";
            case 'ψ' -> "psi";
            case 'ω' -> "omega";
            default -> null;
        };
    }
}
