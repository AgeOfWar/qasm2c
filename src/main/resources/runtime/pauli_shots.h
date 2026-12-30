#ifndef QASM2C_PAULI_SHOTS_H
#define QASM2C_PAULI_SHOTS_H

#include <stdbool.h>
#include <stdint.h>

#include "pauli_common.h"

size_t parse_args(int *argc, char **argv, int expected_inputs, const char *usage_args);

void output_bits(const char *name, const bool *bits, size_t size);
void output_bit(const char *name, bool value);
void output_bool(const char *name, bool value);
void output_int(const char *name, int64_t value);
void output_uint(const char *name, uint64_t value);
void output_float(const char *name, double value);
void output_complex(const char *name, double real, double imag);
void print_output(void);

#endif
