#include "pauli_propagation.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#include "pauli_state.h"
#include "pauli_tape.h"

static void pauli_apply_u(
    const PauliState *src,
    PauliState *dst,
    Qubit target,
    const double matrix[3][3],
    Pauli *scratch
) {
    size_t n = src->qubit_count;
    for (size_t i = 0; i < src->capacity; i++) {
        if (!src->occupied[i] || fabs(src->coeffs[i]) <= QASM2C_COEFF_EPS) {
            continue;
        }
        double coeff = src->coeffs[i];
        const Pauli *slots = pauli_slot_at(src, i);
        Pauli p_in = slots[target];
        if (p_in == PAULI_I) {
            pauli_state_add(dst, slots, coeff);
            continue;
        }

        memcpy(scratch, slots, n * sizeof(Pauli));
        for (int p_out = 0; p_out < 3; p_out++) {
            double c = coeff * matrix[p_in - 1][p_out];
            if (fabs(c) <= QASM2C_COEFF_EPS) {
                continue;
            }
            scratch[target] = (Pauli)(p_out + 1);
            pauli_state_add(dst, scratch, c);
        }
    }
}

static void pauli_apply_cx(
    const PauliState *src,
    PauliState *dst,
    Qubit control,
    Qubit target,
    Pauli *scratch
) {
    static const Pauli cx_ctrl[4][4] = {
        { PAULI_I, PAULI_I, PAULI_Z, PAULI_Z },
        { PAULI_X, PAULI_X, PAULI_Y, PAULI_Y },
        { PAULI_Y, PAULI_Y, PAULI_X, PAULI_X },
        { PAULI_Z, PAULI_Z, PAULI_I, PAULI_I }
    };
    static const Pauli cx_targ[4][4] = {
        { PAULI_I, PAULI_X, PAULI_Y, PAULI_Z },
        { PAULI_X, PAULI_I, PAULI_Z, PAULI_Y },
        { PAULI_X, PAULI_I, PAULI_Z, PAULI_Y },
        { PAULI_I, PAULI_X, PAULI_Y, PAULI_Z }
    };
    static const double cx_sign[4][4] = {
        { 1.0, 1.0,  1.0,  1.0 },
        { 1.0, 1.0,  1.0, -1.0 },
        { 1.0, 1.0, -1.0,  1.0 },
        { 1.0, 1.0,  1.0,  1.0 }
    };

    size_t n = src->qubit_count;
    for (size_t i = 0; i < src->capacity; i++) {
        if (!src->occupied[i] || fabs(src->coeffs[i]) <= QASM2C_COEFF_EPS) {
            continue;
        }
        const Pauli *slots = pauli_slot_at(src, i);
        Pauli pc = slots[control];
        Pauli pt = slots[target];
        memcpy(scratch, slots, n * sizeof(Pauli));
        scratch[control] = cx_ctrl[pc][pt];
        scratch[target] = cx_targ[pc][pt];
        pauli_state_add(dst, scratch, src->coeffs[i] * cx_sign[pc][pt]);
    }
}

static void pauli_apply_reset(
    const PauliState *src,
    PauliState *dst,
    Qubit target,
    Pauli *scratch
) {
    size_t n = src->qubit_count;
    for (size_t i = 0; i < src->capacity; i++) {
        if (!src->occupied[i] || fabs(src->coeffs[i]) <= QASM2C_COEFF_EPS) {
            continue;
        }
        const Pauli *slots = pauli_slot_at(src, i);
        Pauli p = slots[target];
        if (p == PAULI_X || p == PAULI_Y) {
            continue;
        }
        memcpy(scratch, slots, n * sizeof(Pauli));
        scratch[target] = PAULI_I;
        pauli_state_add(dst, scratch, src->coeffs[i]);
    }
}

static void pauli_apply_project(
    const PauliState *src,
    PauliState *dst,
    Qubit target,
    bool outcome,
    Pauli *scratch
) {
    double s = outcome ? -1.0 : 1.0;
    size_t n = src->qubit_count;

    for (size_t i = 0; i < src->capacity; i++) {
        if (!src->occupied[i] || fabs(src->coeffs[i]) <= QASM2C_COEFF_EPS) {
            continue;
        }
        const Pauli *slots = pauli_slot_at(src, i);
        Pauli p = slots[target];
        if (p == PAULI_X || p == PAULI_Y) {
            continue;
        }
        memcpy(scratch, slots, n * sizeof(Pauli));
        double half = src->coeffs[i] * 0.5;
        if (p == PAULI_I) {
            pauli_state_add(dst, scratch, half);
            scratch[target] = PAULI_Z;
            pauli_state_add(dst, scratch, s * half);
        } else {
            pauli_state_add(dst, scratch, half);
            scratch[target] = PAULI_I;
            pauli_state_add(dst, scratch, s * half);
        }
    }
}

double pauli_expectation_z(Qubit qubit) {
    size_t qubit_count = pauli_tape_qubit_count();
    if (qubit >= qubit_count) {
        pauli_fail("qubit index out of range");
    }

    PauliState state_a;
    PauliState state_b;
    pauli_state_init(&state_a, qubit_count, 64);
    pauli_state_init(&state_b, qubit_count, 64);

    Pauli *scratch = (Pauli *)malloc(qubit_count * sizeof(Pauli));
    if (scratch == NULL) {
        pauli_state_free(&state_a);
        pauli_state_free(&state_b);
        pauli_fail("out of memory allocating scratch buffer");
    }

    PauliState *cur = &state_a;
    PauliState *next = &state_b;

    memset(scratch, PAULI_I, qubit_count * sizeof(Pauli));
    scratch[qubit] = PAULI_Z;
    pauli_state_add(cur, scratch, 1.0);

    for (size_t i = pauli_tape_length(); i > 0; i--) {
        const PauliOp *op = pauli_tape_op(i - 1);
        switch (op->kind) {
            case QASM2C_OP_U:
                if (!pauli_is_active(cur, op->target)) {
                    continue;
                }
                pauli_state_clear(next);
                pauli_apply_u(cur, next, op->target, op->data.matrix, scratch);
                break;
            case QASM2C_OP_CX:
                if (!pauli_is_active(cur, op->data.control) && !pauli_is_active(cur, op->target)) {
                    continue;
                }
                pauli_state_clear(next);
                pauli_apply_cx(cur, next, op->data.control, op->target, scratch);
                break;
            case QASM2C_OP_RESET:
                if (!pauli_is_active(cur, op->target)) {
                    continue;
                }
                pauli_state_clear(next);
                pauli_apply_reset(cur, next, op->target, scratch);
                break;
            case QASM2C_OP_PROJECT:
                pauli_state_clear(next);
                pauli_apply_project(cur, next, op->target, op->data.outcome, scratch);
                break;
        }
        PauliState *tmp = cur;
        cur = next;
        next = tmp;
        if (cur->count == 0) {
            break;
        }
    }

    double sum = 0.0;
    for (size_t i = 0; i < cur->capacity; i++) {
        if (!cur->occupied[i]) {
            continue;
        }
        const Pauli *slots = pauli_slot_at(cur, i);
        bool has_xy = false;
        for (size_t q = 0; q < qubit_count; q++) {
            if (slots[q] == PAULI_X || slots[q] == PAULI_Y) {
                has_xy = true;
                break;
            }
        }
        if (!has_xy) {
            sum += cur->coeffs[i];
        }
    }

    free(scratch);
    pauli_state_free(&state_a);
    pauli_state_free(&state_b);

    double prob_history = pauli_tape_prob_history();
    if (prob_history <= QASM2C_COEFF_EPS) {
        return 0.0;
    }
    return sum / prob_history;
}
