#include "pauli_state.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

static size_t pauli_weight(const Pauli *slots, size_t qubit_count) {
    size_t weight = 0;
    for (size_t q = 0; q < qubit_count; q++) {
        if (slots[q] != PAULI_I) {
            weight++;
        }
    }
    return weight;
}

static uint64_t pauli_hash(const Pauli *slots, size_t qubit_count) {
    uint64_t h = UINT64_C(0xcbf29ce484222325);
    for (size_t q = 0; q < qubit_count; q++) {
        h ^= (uint64_t)slots[q];
        h *= UINT64_C(0x100000001b3);
    }
    return h;
}

static bool pauli_equal(const Pauli *a, const Pauli *b, size_t qubit_count) {
    return memcmp(a, b, qubit_count * sizeof(Pauli)) == 0;
}

static Pauli *state_at_mut(PauliState *state, size_t index) {
    return &state->slots[index * state->qubit_count];
}

const Pauli *pauli_slot_at(const PauliState *state, size_t index) {
    return &state->slots[index * state->qubit_count];
}

bool pauli_is_active(const PauliState *state, Qubit qubit) {
    return state->active[qubit];
}

void pauli_state_init(PauliState *state, size_t qubit_count, size_t initial_capacity) {
    if (qubit_count == 0) {
        pauli_fail("qubit count must be positive");
    }
    size_t capacity = 16;
    while (capacity < initial_capacity) {
        if (capacity > SIZE_MAX / 2) {
            pauli_fail("PauliState capacity overflow");
        }
        capacity *= 2;
    }
    if (capacity > SIZE_MAX / qubit_count) {
        pauli_fail("PauliState allocation overflow");
    }
    state->slots = (Pauli *)calloc(capacity * qubit_count, sizeof(Pauli));
    state->coeffs = (double *)calloc(capacity, sizeof(double));
    state->occupied = (bool *)calloc(capacity, sizeof(bool));
    state->active = (bool *)calloc(qubit_count, sizeof(bool));
    if (state->slots == NULL || state->coeffs == NULL || state->occupied == NULL || state->active == NULL) {
        free(state->slots);
        free(state->coeffs);
        free(state->occupied);
        free(state->active);
        pauli_fail("out of memory initializing PauliState");
    }
    state->capacity = capacity;
    state->count = 0;
    state->qubit_count = qubit_count;
}

void pauli_state_free(PauliState *state) {
    free(state->slots);
    free(state->coeffs);
    free(state->occupied);
    free(state->active);
    state->slots = NULL;
    state->coeffs = NULL;
    state->occupied = NULL;
    state->active = NULL;
    state->capacity = 0;
    state->count = 0;
    state->qubit_count = 0;
}

void pauli_state_clear(PauliState *state) {
    memset(state->occupied, 0, state->capacity * sizeof(bool));
    memset(state->active, 0, state->qubit_count * sizeof(bool));
    state->count = 0;
}

static void pauli_state_insert_unchecked(
    PauliState *state,
    const Pauli *slots,
    double coeff
) {
    size_t qubit_count = state->qubit_count;
    size_t mask = state->capacity - 1;
    size_t index = (size_t)pauli_hash(slots, qubit_count) & mask;
    while (state->occupied[index]) {
        if (pauli_equal(pauli_slot_at(state, index), slots, qubit_count)) {
            state->coeffs[index] += coeff;
            return;
        }
        index = (index + 1) & mask;
    }
    memcpy(state_at_mut(state, index), slots, qubit_count * sizeof(Pauli));
    for (size_t q = 0; q < qubit_count; q++) {
        if (slots[q] != PAULI_I) {
            state->active[q] = true;
        }
    }
    state->coeffs[index] = coeff;
    state->occupied[index] = true;
    state->count++;
}

static void pauli_state_grow(PauliState *state) {
    size_t new_capacity = state->capacity * 2;
    size_t n = state->qubit_count;
    if (new_capacity <= state->capacity || new_capacity > SIZE_MAX / n) {
        pauli_fail("PauliState capacity overflow");
    }
    Pauli *old_paulis = state->slots;
    double *old_coeffs = state->coeffs;
    bool *old_occupied = state->occupied;
    size_t old_capacity = state->capacity;

    Pauli *new_paulis = (Pauli *)calloc(new_capacity * n, sizeof(Pauli));
    double *new_coeffs = (double *)calloc(new_capacity, sizeof(double));
    bool *new_occupied = (bool *)calloc(new_capacity, sizeof(bool));
    if (new_paulis == NULL || new_coeffs == NULL || new_occupied == NULL) {
        free(new_paulis);
        free(new_coeffs);
        free(new_occupied);
        pauli_fail("out of memory growing PauliState");
    }

    state->slots = new_paulis;
    state->coeffs = new_coeffs;
    state->occupied = new_occupied;
    state->capacity = new_capacity;
    state->count = 0;
    memset(state->active, 0, n * sizeof(bool));

    for (size_t i = 0; i < old_capacity; i++) {
        if (old_occupied[i] && fabs(old_coeffs[i]) > QASM2C_COEFF_EPS) {
            pauli_state_insert_unchecked(state, &old_paulis[i * n], old_coeffs[i]);
        }
    }
    free(old_paulis);
    free(old_coeffs);
    free(old_occupied);
}

void pauli_state_add(PauliState *state, const Pauli *slots, double coeff) {
    int max_weight = QASM2C_MAX_WEIGHT;
    if (fabs(coeff) <= QASM2C_COEFF_EPS) {
        return;
    }
    if (max_weight > 0 && pauli_weight(slots, state->qubit_count) > (size_t)max_weight) {
        return;
    }
    if ((state->count + 1) * 10 >= state->capacity * 7) {
        pauli_state_grow(state);
    }
    pauli_state_insert_unchecked(state, slots, coeff);
}
