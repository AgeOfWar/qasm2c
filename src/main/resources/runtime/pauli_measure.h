#ifndef QASM2C_PAULI_MEASURE_H
#define QASM2C_PAULI_MEASURE_H

#include <stdbool.h>

#include "pauli_common.h"

bool measure(Qubit qubit);
void measure_register(const Qubit *qubits, bool *bits, size_t size);
void print_bits(const char *name, const bool *bits, size_t size);

#endif
