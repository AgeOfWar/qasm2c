#ifndef QASM2C_PAULI_COMMON_H
#define QASM2C_PAULI_COMMON_H

#include <stddef.h>

#ifndef QASM2C_MAX_WEIGHT
#define QASM2C_MAX_WEIGHT 0
#endif

#ifndef QASM2C_COEFF_EPS
#define QASM2C_COEFF_EPS 1e-12
#endif

#define QASM2C_MAX_CONTROLS 64
#define QASM2C_MAX_INVERSIONS 64

#ifndef PI
#define PI 3.14159265358979323846
#endif
#ifndef TAU
#define TAU 6.28318530717958647692
#endif
#ifndef EULER
#define EULER 2.71828182845904523536
#endif

typedef size_t Qubit;

void pauli_fail(const char *message);
double pauli_random_unit(void);
size_t pauli_max_weight(void);
void pauli_set_max_weight(size_t max_weight);

#endif
