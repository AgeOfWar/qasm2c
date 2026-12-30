#include "pauli_common.h"

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

static uint64_t qasm2c_rng_state = 0;
static size_t qasm2c_max_weight = QASM2C_MAX_WEIGHT;

static void pauli_rng_init(void) {
    static bool qasm2c_rng_seeded = false;
    if (!qasm2c_rng_seeded) {
        const char *seed_env = getenv("QASM2C_SEED");
        qasm2c_rng_state = seed_env != NULL
            ? (uint64_t)strtoull(seed_env, NULL, 10)
            : (uint64_t)time(NULL);
        qasm2c_rng_seeded = true;
    }
}

void pauli_fail(const char *message) {
    fprintf(stderr, "qasm2c runtime error: %s\n", message);
    exit(EXIT_FAILURE);
}

double pauli_random_unit(void) {
    pauli_rng_init();
    qasm2c_rng_state += UINT64_C(0x9e3779b97f4a7c15);
    uint64_t z = qasm2c_rng_state;
    z = (z ^ (z >> 30)) * UINT64_C(0xbf58476d1ce4e5b9);
    z = (z ^ (z >> 27)) * UINT64_C(0x94d049bb133111eb);
    z ^= z >> 31;
    return (double)(z >> 11) * (1.0 / 9007199254740992.0);
}

size_t pauli_max_weight(void) {
    return qasm2c_max_weight;
}

void pauli_set_max_weight(size_t max_weight) {
    qasm2c_max_weight = max_weight;
}
