package it.unito.qasm2c.semantic;

import java.math.BigInteger;
import java.util.Objects;

public sealed interface ConstValue
        permits ConstValue.IntVal, ConstValue.FloatVal, ConstValue.BoolVal, ConstValue.ComplexVal {
    record IntVal(BigInteger value) implements ConstValue {
        public IntVal {
            Objects.requireNonNull(value, "value must not be null");
        }
    }

    record FloatVal(double value) implements ConstValue {
    }

    record BoolVal(boolean value) implements ConstValue {
    }

    record ComplexVal(double real, double imag) implements ConstValue {
    }
}
