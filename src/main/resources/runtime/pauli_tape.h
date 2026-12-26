#ifndef QASM2C_PAULI_TAPE_H
#define QASM2C_PAULI_TAPE_H

#include <stdbool.h>

#include "pauli_common.h"

typedef enum {
    QASM2C_OP_U,
    QASM2C_OP_CX,
    QASM2C_OP_RESET,
    QASM2C_OP_PROJECT
} PauliOpKind;

typedef struct {
    PauliOpKind kind;
    Qubit target;
    union {
        double matrix[3][3];
        Qubit control;
        bool outcome;
    } data;
} PauliOp;

void pauli_tape_init(size_t qubit_count);
void pauli_tape_free(void);

size_t pauli_tape_qubit_count(void);
size_t pauli_tape_length(void);
const PauliOp *pauli_tape_op(size_t index);
double pauli_tape_prob_history(void);
void pauli_tape_record_prob(double outcome_prob);

void pauli_tape_push_u(Qubit target, double theta, double phi, double lambda);
void pauli_tape_push_cx(Qubit control, Qubit target);
void pauli_tape_push_reset(Qubit target);
void pauli_tape_push_project(Qubit target, bool outcome);
void pauli_tape_invert_from(size_t start);

#endif
