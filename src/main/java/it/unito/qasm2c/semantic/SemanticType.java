package it.unito.qasm2c.semantic;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

public sealed interface SemanticType
        permits SemanticType.Bool, SemanticType.Bit, SemanticType.Int, SemanticType.Uint,
                SemanticType.Float, SemanticType.Angle, SemanticType.Complex,
                SemanticType.Qubit, SemanticType.Array, SemanticType.Void {
    record Bool() implements SemanticType {
    }

    record Bit(OptionalInt size) implements SemanticType {
        public Bit {
            Objects.requireNonNull(size, "size must not be null");
        }
    }

    record Int(OptionalInt width) implements SemanticType {
        public Int {
            Objects.requireNonNull(width, "width must not be null");
        }
    }

    record Uint(OptionalInt width) implements SemanticType {
        public Uint {
            Objects.requireNonNull(width, "width must not be null");
        }
    }

    record Float(OptionalInt width) implements SemanticType {
        public Float {
            Objects.requireNonNull(width, "width must not be null");
        }
    }

    record Angle(OptionalInt width) implements SemanticType {
        public Angle {
            Objects.requireNonNull(width, "width must not be null");
        }
    }

    record Complex(OptionalInt width) implements SemanticType {
        public Complex {
            Objects.requireNonNull(width, "width must not be null");
        }
    }

    record Qubit(OptionalInt size) implements SemanticType {
        public Qubit {
            Objects.requireNonNull(size, "size must not be null");
        }
    }

    record Array(SemanticType elementType, List<Integer> dimensions, int rank, boolean readonly) implements SemanticType {
        public Array {
            Objects.requireNonNull(elementType, "elementType must not be null");
            dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions must not be null"));
        }
    }

    record Void() implements SemanticType {
    }
}
