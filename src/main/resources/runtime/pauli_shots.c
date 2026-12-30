#include "pauli_shots.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef enum {
    PAULI_SHOT_BITS,
    PAULI_SHOT_BOOL,
    PAULI_SHOT_NUMERIC,
    PAULI_SHOT_OTHER
} PauliShotKind;

typedef struct {
    const char *name;
    PauliShotKind kind;
    size_t bit_width;
    size_t total_shots;
    size_t *ones_count;
    size_t true_count;
    double numeric_sum;
    char **keys;
    size_t *counts;
    size_t entry_count;
    size_t entry_capacity;
} PauliShotHistogram;

typedef struct {
    const char *key;
    size_t count;
} PauliHistEntry;

static bool qasm2c_aggregate = false;
static size_t qasm2c_requested_shots = 1;
static PauliShotHistogram *qasm2c_histograms = NULL;
static size_t qasm2c_hist_count = 0;
static size_t qasm2c_hist_capacity = 0;

static size_t parse_size_arg(const char *value, const char *flag, bool allow_zero) {
    char message[128];
    if (value == NULL || value[0] == '\0') {
        snprintf(message, sizeof(message), "%s requires a %s integer", flag, allow_zero ? "non-negative" : "positive");
        pauli_fail(message);
    }
    if (value[0] == '-' || value[0] == '+') {
        snprintf(message, sizeof(message), "%s must be a %s integer", flag, allow_zero ? "non-negative" : "positive");
        pauli_fail(message);
    }
    for (const char *p = value; *p != '\0'; p++) {
        if (*p < '0' || *p > '9') {
            snprintf(message, sizeof(message), "%s must be a %s integer", flag, allow_zero ? "non-negative" : "positive");
            pauli_fail(message);
        }
    }
    errno = 0;
    char *end = NULL;
    unsigned long long parsed = strtoull(value, &end, 10);
    if (errno == ERANGE || end == value || *end != '\0' || (!allow_zero && parsed == 0) || parsed > (unsigned long long)SIZE_MAX) {
        snprintf(message, sizeof(message), "%s must be a %s integer", flag, allow_zero ? "non-negative" : "positive");
        pauli_fail(message);
    }
    return (size_t)parsed;
}

static void pauli_hist_free(PauliShotHistogram *hist) {
    free(hist->ones_count);
    for (size_t i = 0; i < hist->entry_capacity; i++) {
        free(hist->keys[i]);
    }
    free(hist->keys);
    free(hist->counts);
    hist->ones_count = NULL;
    hist->keys = NULL;
    hist->counts = NULL;
    hist->entry_count = 0;
    hist->entry_capacity = 0;
    hist->total_shots = 0;
    hist->true_count = 0;
    hist->numeric_sum = 0.0;
    hist->bit_width = 0;
}

static void pauli_shots_reset(void) {
    for (size_t i = 0; i < qasm2c_hist_count; i++) {
        pauli_hist_free(&qasm2c_histograms[i]);
    }
    free(qasm2c_histograms);
    qasm2c_histograms = NULL;
    qasm2c_hist_count = 0;
    qasm2c_hist_capacity = 0;
    qasm2c_aggregate = false;
    qasm2c_requested_shots = 1;
}

size_t parse_args(int *argc, char **argv, int expected_inputs, const char *usage_args) {
    pauli_shots_reset();

    size_t shots = 0;
    bool shots_found = false;
    size_t max_weight = QASM2C_MAX_WEIGHT;
    bool max_weight_found = false;
    int write_index = 1;
    for (int i = 1; i < *argc; i++) {
        const char *arg = argv[i];
        if (strncmp(arg, "--shots=", 8) == 0) {
            if (shots_found) {
                pauli_fail("--shots specified more than once");
            }
            shots = parse_size_arg(arg + 8, "--shots", false);
            shots_found = true;
        } else if (strcmp(arg, "--shots") == 0) {
            if (shots_found) {
                pauli_fail("--shots specified more than once");
            }
            if (i + 1 >= *argc) {
                pauli_fail("--shots requires a positive integer");
            }
            shots = parse_size_arg(argv[++i], "--shots", false);
            shots_found = true;
        } else if (strncmp(arg, "--max-weight=", 13) == 0) {
            if (max_weight_found) {
                pauli_fail("--max-weight specified more than once");
            }
            max_weight = parse_size_arg(arg + 13, "--max-weight", true);
            max_weight_found = true;
        } else if (strcmp(arg, "--max-weight") == 0) {
            if (max_weight_found) {
                pauli_fail("--max-weight specified more than once");
            }
            if (i + 1 >= *argc) {
                pauli_fail("--max-weight requires a non-negative integer");
            }
            max_weight = parse_size_arg(argv[++i], "--max-weight", true);
            max_weight_found = true;
        } else {
            argv[write_index++] = argv[i];
        }
    }
    *argc = write_index;

    if (*argc != expected_inputs + 1) {
        if (usage_args != NULL && usage_args[0] != '\0') {
            fprintf(stderr, "Usage: %s [--shots=<N>] [--max-weight=<W>] %s\n", argv[0], usage_args);
        } else {
            fprintf(stderr, "Usage: %s [--shots=<N>] [--max-weight=<W>]\n", argv[0]);
        }
        exit(EXIT_FAILURE);
    }

    pauli_set_max_weight(max_weight_found ? max_weight : QASM2C_MAX_WEIGHT);
    qasm2c_aggregate = shots_found;
    qasm2c_requested_shots = shots_found ? shots : 1;
    return qasm2c_requested_shots;
}

static PauliShotHistogram *pauli_hist_get_or_create(const char *name, PauliShotKind kind, size_t bit_width) {
    for (size_t i = 0; i < qasm2c_hist_count; i++) {
        if (strcmp(qasm2c_histograms[i].name, name) == 0) {
            return &qasm2c_histograms[i];
        }
    }
    if (qasm2c_hist_count == qasm2c_hist_capacity) {
        size_t new_capacity = qasm2c_hist_capacity == 0 ? 4 : qasm2c_hist_capacity * 2;
        if (new_capacity <= qasm2c_hist_capacity) {
            pauli_fail("histogram list capacity overflow");
        }
        PauliShotHistogram *new_hists = (PauliShotHistogram *)realloc(
            qasm2c_histograms,
            new_capacity * sizeof(PauliShotHistogram)
        );
        if (new_hists == NULL) {
            pauli_fail("out of memory growing histogram list");
        }
        qasm2c_histograms = new_hists;
        qasm2c_hist_capacity = new_capacity;
    }
    PauliShotHistogram *hist = &qasm2c_histograms[qasm2c_hist_count++];
    hist->name = name;
    hist->kind = kind;
    hist->bit_width = bit_width;
    hist->total_shots = 0;
    hist->ones_count = NULL;
    hist->true_count = 0;
    hist->numeric_sum = 0.0;
    hist->keys = NULL;
    hist->counts = NULL;
    hist->entry_count = 0;
    hist->entry_capacity = 0;
    if (kind == PAULI_SHOT_BITS && bit_width > 0) {
        hist->ones_count = (size_t *)calloc(bit_width, sizeof(size_t));
        if (hist->ones_count == NULL) {
            pauli_fail("out of memory initializing shot bit counts");
        }
    }
    return hist;
}

static char *pauli_copy_string(const char *src, size_t len) {
    char *copy = (char *)malloc(len + 1);
    if (copy == NULL) {
        pauli_fail("out of memory copying shot key");
    }
    memcpy(copy, src, len);
    copy[len] = '\0';
    return copy;
}

static uint64_t pauli_hash_string(const char *key) {
    uint64_t h = UINT64_C(0xcbf29ce484222325);
    for (const unsigned char *p = (const unsigned char *)key; *p != '\0'; p++) {
        h ^= (uint64_t)(*p);
        h *= UINT64_C(0x100000001b3);
    }
    return h;
}

static void pauli_hist_grow(PauliShotHistogram *hist) {
    size_t new_capacity = hist->entry_capacity == 0 ? 16 : hist->entry_capacity * 2;
    if (new_capacity <= hist->entry_capacity) {
        pauli_fail("shot histogram capacity overflow");
    }
    char **new_keys = (char **)calloc(new_capacity, sizeof(char *));
    size_t *new_counts = (size_t *)calloc(new_capacity, sizeof(size_t));
    if (new_keys == NULL || new_counts == NULL) {
        free(new_keys);
        free(new_counts);
        pauli_fail("out of memory growing shot histogram");
    }
    size_t mask = new_capacity - 1;
    for (size_t i = 0; i < hist->entry_capacity; i++) {
        if (hist->keys[i] == NULL) {
            continue;
        }
        size_t idx = (size_t)pauli_hash_string(hist->keys[i]) & mask;
        while (new_keys[idx] != NULL) {
            idx = (idx + 1) & mask;
        }
        new_keys[idx] = hist->keys[i];
        new_counts[idx] = hist->counts[i];
    }
    free(hist->keys);
    free(hist->counts);
    hist->keys = new_keys;
    hist->counts = new_counts;
    hist->entry_capacity = new_capacity;
}

static void pauli_hist_inc_key(PauliShotHistogram *hist, const char *key, size_t len) {
    if (hist->entry_capacity == 0 || (hist->entry_count + 1) * 10 >= hist->entry_capacity * 7) {
        pauli_hist_grow(hist);
    }
    size_t mask = hist->entry_capacity - 1;
    size_t idx = (size_t)pauli_hash_string(key) & mask;
    while (hist->keys[idx] != NULL) {
        if (strcmp(hist->keys[idx], key) == 0) {
            hist->counts[idx]++;
            return;
        }
        idx = (idx + 1) & mask;
    }
    hist->keys[idx] = pauli_copy_string(key, len);
    hist->counts[idx] = 1;
    hist->entry_count++;
}

void output_bits(const char *name, const bool *bits, size_t size) {
    if (!qasm2c_aggregate) {
        printf("%s=", name);
        for (size_t i = 0; i < size; i++) {
            putchar(bits[i] ? '1' : '0');
        }
        putchar('\n');
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_BITS, size);
    char *key = (char *)malloc(size + 1);
    if (key == NULL) {
        pauli_fail("out of memory formatting shot bitstring");
    }
    for (size_t i = 0; i < size; i++) {
        key[i] = bits[i] ? '1' : '0';
        if (bits[i] && i < hist->bit_width) {
            hist->ones_count[i]++;
        }
    }
    key[size] = '\0';
    hist->total_shots++;
    pauli_hist_inc_key(hist, key, size);
    free(key);
}

void output_bit(const char *name, bool value) {
    if (!qasm2c_aggregate) {
        printf("%s=%d\n", name, value ? 1 : 0);
        return;
    }
    output_bits(name, &value, 1);
}

void output_bool(const char *name, bool value) {
    if (!qasm2c_aggregate) {
        printf("%s=%s\n", name, value ? "true" : "false");
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_BOOL, 0);
    hist->total_shots++;
    if (value) {
        hist->true_count++;
    }
}

void output_int(const char *name, int64_t value) {
    if (!qasm2c_aggregate) {
        printf("%s=%lld\n", name, (long long)value);
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_NUMERIC, 0);
    hist->total_shots++;
    hist->numeric_sum += (double)value;
}

void output_uint(const char *name, uint64_t value) {
    if (!qasm2c_aggregate) {
        printf("%s=%llu\n", name, (unsigned long long)value);
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_NUMERIC, 0);
    hist->total_shots++;
    hist->numeric_sum += (double)value;
}

void output_float(const char *name, double value) {
    if (!qasm2c_aggregate) {
        printf("%s=%.17g\n", name, value);
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_NUMERIC, 0);
    hist->total_shots++;
    hist->numeric_sum += value;
}

void output_complex(const char *name, double real, double imag) {
    if (!qasm2c_aggregate) {
        printf("%s=%.17g%+.17gi\n", name, real, imag);
        return;
    }
    PauliShotHistogram *hist = pauli_hist_get_or_create(name, PAULI_SHOT_OTHER, 0);
    char buf[128];
    int len = snprintf(buf, sizeof(buf), "%.17g%+.17gi", real, imag);
    if (len < 0) {
        pauli_fail("failed formatting complex shot value");
    }
    size_t actual_len = (size_t)len < sizeof(buf) - 1 ? (size_t)len : sizeof(buf) - 1;
    hist->total_shots++;
    pauli_hist_inc_key(hist, buf, actual_len);
}

static int compare_hist_entries(const void *a, const void *b) {
    const PauliHistEntry *ea = (const PauliHistEntry *)a;
    const PauliHistEntry *eb = (const PauliHistEntry *)b;
    return strcmp(ea->key, eb->key);
}

static void pauli_hist_print_entries(const PauliShotHistogram *hist) {
    if (hist->entry_count == 0) {
        return;
    }
    PauliHistEntry *entries = (PauliHistEntry *)malloc(hist->entry_count * sizeof(PauliHistEntry));
    if (entries == NULL) {
        pauli_fail("out of memory sorting shot histogram");
    }
    size_t out = 0;
    for (size_t i = 0; i < hist->entry_capacity; i++) {
        if (hist->keys[i] != NULL) {
            entries[out].key = hist->keys[i];
            entries[out].count = hist->counts[i];
            out++;
        }
    }
    qsort(entries, out, sizeof(PauliHistEntry), compare_hist_entries);
    double n = (double)hist->total_shots;
    for (size_t i = 0; i < out; i++) {
        printf("  %s: %zu (%.2f%%)\n", entries[i].key, entries[i].count, 100.0 * (double)entries[i].count / n);
    }
    free(entries);
}

void print_output(void) {
    if (!qasm2c_aggregate) {
        return;
    }
    printf("Shots: %zu\n", qasm2c_requested_shots);
    for (size_t h = 0; h < qasm2c_hist_count; h++) {
        const PauliShotHistogram *hist = &qasm2c_histograms[h];
        if (hist->total_shots == 0) {
            continue;
        }
        double n = (double)hist->total_shots;
        printf("\n[%s]\n", hist->name);
        switch (hist->kind) {
            case PAULI_SHOT_BITS:
                pauli_hist_print_entries(hist);
                for (size_t i = 0; i < hist->bit_width; i++) {
                    double p1 = (double)hist->ones_count[i] / n;
                    double p0 = 1.0 - p1;
                    printf("  bit[%zu]: P(0)=%.4f, P(1)=%.4f\n", i, p0, p1);
                }
                break;
            case PAULI_SHOT_BOOL: {
                double p_true = (double)hist->true_count / n;
                printf("  P(true)=%.4f, P(false)=%.4f\n", p_true, 1.0 - p_true);
                break;
            }
            case PAULI_SHOT_NUMERIC:
                printf("  mean=%.6f\n", hist->numeric_sum / n);
                break;
            case PAULI_SHOT_OTHER:
                pauli_hist_print_entries(hist);
                break;
        }
    }
    pauli_shots_reset();
}
