#include "pauli_measure.h"

#include <stdio.h>

#include "pauli_propagation.h"
#include "pauli_tape.h"

bool measure(Qubit qubit) {
    double exp_z = pauli_expectation_z(qubit);
    double p1 = 0.5 * (1.0 - exp_z);
    if (p1 < 0.0) {
        p1 = 0.0;
    } else if (p1 > 1.0) {
        p1 = 1.0;
    }
    double r = pauli_random_unit();
    bool outcome = r < p1;
    double outcome_prob = outcome ? p1 : (1.0 - p1);
    pauli_tape_record_prob(outcome_prob);
    pauli_tape_push_project(qubit, outcome);
    return outcome;
}

void measure_register(const Qubit *qubits, bool *bits, size_t size) {
    for (size_t i = 0; i < size; i++) {
        bits[i] = measure(qubits[i]);
    }
}

void print_bits(const char *name, const bool *bits, size_t size) {
    printf("%s=", name);
    for (size_t i = 0; i < size; i++) {
        putchar(bits[i] ? '1' : '0');
    }
    putchar('\n');
}
