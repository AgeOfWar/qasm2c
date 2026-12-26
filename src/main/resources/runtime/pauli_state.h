#ifndef QASM2C_PAULI_STATE_H
#define QASM2C_PAULI_STATE_H

#include <stdbool.h>
#include <stdint.h>

#include "pauli_common.h"

typedef uint8_t Pauli;

enum {
    PAULI_I = 0,
    PAULI_X = 1,
    PAULI_Y = 2,
    PAULI_Z = 3
};

typedef struct {
    Pauli *slots;
    double *coeffs;
    bool *active;
    
    // hash table fields
    bool *occupied;
    size_t capacity;
    size_t count;
    size_t qubit_count;
} PauliState;

const Pauli *pauli_slot_at(const PauliState *state, size_t index);
bool pauli_is_active(const PauliState *state, Qubit qubit);

void pauli_state_init(PauliState *state, size_t qubit_count, size_t initial_capacity);
void pauli_state_free(PauliState *state);
void pauli_state_clear(PauliState *state);
void pauli_state_add(PauliState *state, const Pauli *slots, double coeff);

#endif
