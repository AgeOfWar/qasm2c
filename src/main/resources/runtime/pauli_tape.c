#include "pauli_tape.h"

#include <math.h>
#include <stdlib.h>

typedef struct {
    PauliOp *ops;
    size_t length;
    size_t capacity;
    size_t qubit_count;
    double prob_history;
} PauliTape;

static PauliTape qasm2c_tape = { NULL, 0, 0, 0, 1.0 };

static void pauli_tape_append(PauliOp op) {
    if (qasm2c_tape.length == qasm2c_tape.capacity) {
        size_t new_capacity = qasm2c_tape.capacity == 0 ? 64 : qasm2c_tape.capacity * 2;
        if (new_capacity <= qasm2c_tape.capacity) {
            pauli_fail("tape capacity overflow");
        }
        PauliOp *new_ops = (PauliOp *)realloc(qasm2c_tape.ops, new_capacity * sizeof(PauliOp));
        if (new_ops == NULL) {
            pauli_fail("out of memory growing tape");
        }
        qasm2c_tape.ops = new_ops;
        qasm2c_tape.capacity = new_capacity;
    }
    qasm2c_tape.ops[qasm2c_tape.length++] = op;
}

static void rotation_matrix(double theta, double phi, double lambda, double matrix[3][3]) {
    double ctheta = cos(theta);
    double stheta = sin(theta);
    double cphi = cos(phi);
    double sphi = sin(phi);
    double clambda = cos(lambda);
    double slambda = sin(lambda);

    matrix[0][0] = cphi * ctheta * clambda - sphi * slambda;
    matrix[0][1] = -cphi * ctheta * slambda - sphi * clambda;
    matrix[0][2] = cphi * stheta;
    matrix[1][0] = sphi * ctheta * clambda + cphi * slambda;
    matrix[1][1] = -sphi * ctheta * slambda + cphi * clambda;
    matrix[1][2] = sphi * stheta;
    matrix[2][0] = -stheta * clambda;
    matrix[2][1] = stheta * slambda;
    matrix[2][2] = ctheta;
}

static bool is_identity_rotation(const double matrix[3][3]) {
    for (int i = 0; i < 3; i++) {
        for (int j = 0; j < 3; j++) {
            double expected = (i == j) ? 1.0 : 0.0;
            if (fabs(matrix[i][j] - expected) > QASM2C_COEFF_EPS) {
                return false;
            }
        }
    }
    return true;
}

void pauli_tape_init(size_t qubit_count) {
    if (qubit_count == 0) {
        pauli_fail("qubit count must be positive");
    }
    qasm2c_tape.ops = NULL;
    qasm2c_tape.length = 0;
    qasm2c_tape.capacity = 0;
    qasm2c_tape.qubit_count = qubit_count;
    qasm2c_tape.prob_history = 1.0;
}

void pauli_tape_free(void) {
    free(qasm2c_tape.ops);
    qasm2c_tape.ops = NULL;
    qasm2c_tape.length = 0;
    qasm2c_tape.capacity = 0;
    qasm2c_tape.qubit_count = 0;
    qasm2c_tape.prob_history = 1.0;
}

size_t pauli_tape_qubit_count(void) {
    return qasm2c_tape.qubit_count;
}

size_t pauli_tape_length(void) {
    return qasm2c_tape.length;
}

const PauliOp *pauli_tape_op(size_t index) {
    if (index >= qasm2c_tape.length) {
        pauli_fail("tape index out of range");
    }
    return &qasm2c_tape.ops[index];
}

double pauli_tape_prob_history(void) {
    return qasm2c_tape.prob_history;
}

void pauli_tape_record_prob(double outcome_prob) {
    qasm2c_tape.prob_history *= outcome_prob;
}

void pauli_tape_push_u(Qubit target, double theta, double phi, double lambda) {
    PauliOp op;
    op.kind = QASM2C_OP_U;
    op.target = target;
    rotation_matrix(theta, phi, lambda, op.data.matrix);
    if (!is_identity_rotation(op.data.matrix)) {
        pauli_tape_append(op);
    }
}

void pauli_tape_push_cx(Qubit control, Qubit target) {
    PauliOp op;
    op.kind = QASM2C_OP_CX;
    op.target = target;
    op.data.control = control;
    pauli_tape_append(op);
}

void pauli_tape_push_reset(Qubit target) {
    PauliOp op;
    op.kind = QASM2C_OP_RESET;
    op.target = target;
    pauli_tape_append(op);
}

void pauli_tape_push_project(Qubit target, bool outcome) {
    PauliOp op;
    op.kind = QASM2C_OP_PROJECT;
    op.target = target;
    op.data.outcome = outcome;
    pauli_tape_append(op);
}

void pauli_tape_invert_from(size_t start) {
    if (start >= qasm2c_tape.length) {
        return;
    }
    size_t length = qasm2c_tape.length - start;
    for (size_t i = 0; i < length / 2; i++) {
        PauliOp *first = &qasm2c_tape.ops[start + i];
        PauliOp *last = &qasm2c_tape.ops[start + length - 1 - i];
        PauliOp tmp = *first;
        *first = *last;
        *last = tmp;
    }
    for (size_t i = start; i < qasm2c_tape.length; i++) {
        PauliOp *op = &qasm2c_tape.ops[i];
        if (op->kind != QASM2C_OP_U) {
            continue;
        }
        for (int row = 0; row < 3; row++) {
            for (int col = row + 1; col < 3; col++) {
                double tmp = op->data.matrix[row][col];
                op->data.matrix[row][col] = op->data.matrix[col][row];
                op->data.matrix[col][row] = tmp;
            }
        }
    }
}
