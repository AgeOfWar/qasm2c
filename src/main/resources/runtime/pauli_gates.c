#include "pauli_gates.h"

#include <math.h>

#include "pauli_tape.h"

typedef struct {
    Qubit controls[QASM2C_MAX_CONTROLS];
    bool control_values[QASM2C_MAX_CONTROLS];
    int control_count;
    size_t inversion_starts[QASM2C_MAX_INVERSIONS];
    int inversion_count;
} ModifierStack;

static ModifierStack qasm2c_modifiers;

static void pauli_u_power(
    double alpha,
    double theta,
    double phi,
    double lambda,
    double power,
    double *out_alpha,
    double *out_theta,
    double *out_phi,
    double *out_lambda
) {
    double half_theta = theta * 0.5;
    double half_sum = (phi + lambda) * 0.5;
    double half_diff = (phi - lambda) * 0.5;

    double w0 = cos(half_theta) * cos(half_sum);
    double nz = cos(half_theta) * sin(half_sum);
    double ny = sin(half_theta) * cos(half_diff);
    double nx = -sin(half_theta) * sin(half_diff);

    double s = sqrt(nx * nx + ny * ny + nz * nz);
    if (s < 1e-15) {
        *out_alpha = (w0 < 0.0 ? alpha + PI : alpha) * power;
        *out_theta = 0.0;
        *out_phi = 0.0;
        *out_lambda = 0.0;
        return;
    }

    double eta = atan2(s, w0) * power;
    double w0_p = cos(eta);
    double scale = sin(eta) / s;
    double nx_p = nx * scale;
    double ny_p = ny * scale;
    double nz_p = nz * scale;

    double cos_half = sqrt(w0_p * w0_p + nz_p * nz_p);
    double sin_half = sqrt(nx_p * nx_p + ny_p * ny_p);

    *out_alpha = alpha * power;
    *out_theta = 2.0 * atan2(sin_half, cos_half);
    if (sin_half < 1e-15) {
        *out_phi = 0.0;
        *out_lambda = 2.0 * atan2(nz_p, w0_p);
    } else if (cos_half < 1e-15) {
        *out_phi = 0.0;
        *out_lambda = 2.0 * atan2(nx_p, ny_p);
    } else {
        double sum = 2.0 * atan2(nz_p, w0_p);
        double diff = 2.0 * atan2(-nx_p, ny_p);
        *out_phi = (sum + diff) * 0.5;
        *out_lambda = (sum - diff) * 0.5;
    }
}

static void pauli_push_ctrl_u(
    const Qubit *controls,
    int control_count,
    double alpha,
    double theta,
    double phi,
    double lambda,
    Qubit target
) {
    if (control_count == 0) {
        pauli_tape_push_u(target, theta, phi, lambda);
        return;
    }

    if (control_count == 1) {
        Qubit c = controls[0];
        pauli_tape_push_u(target, 0.0, 0.0, (lambda - phi) * 0.5);
        pauli_tape_push_cx(c, target);
        pauli_tape_push_u(target, -theta * 0.5, 0.0, -(phi + lambda) * 0.5);
        pauli_tape_push_cx(c, target);
        pauli_tape_push_u(target, theta * 0.5, phi, 0.0);
        pauli_tape_push_u(c, 0.0, 0.0, alpha);
        return;
    }

    Qubit last_ctrl = controls[control_count - 1];
    int prev_count = control_count - 1;
    double v_alpha = 0.0;
    double v_theta = 0.0;
    double v_phi = 0.0;
    double v_lambda = 0.0;
    pauli_u_power(alpha, theta, phi, lambda, 0.5, &v_alpha, &v_theta, &v_phi, &v_lambda);

    pauli_push_ctrl_u(&last_ctrl, 1, v_alpha, v_theta, v_phi, v_lambda, target);
    pauli_push_ctrl_u(controls, prev_count, PI * 0.5, PI, 0.0, PI, last_ctrl);
    pauli_push_ctrl_u(&last_ctrl, 1, -v_alpha, -v_theta, -v_lambda, -v_phi, target);
    pauli_push_ctrl_u(controls, prev_count, PI * 0.5, PI, 0.0, PI, last_ctrl);
    pauli_push_ctrl_u(controls, prev_count, v_alpha, v_theta, v_phi, v_lambda, target);
}

static void pauli_flip_negative_controls(void) {
    for (int i = 0; i < qasm2c_modifiers.control_count; i++) {
        if (!qasm2c_modifiers.control_values[i]) {
            pauli_tape_push_u(qasm2c_modifiers.controls[i], PI, 0.0, PI);
        }
    }
}

static void pauli_push_control(Qubit control, bool value) {
    if (qasm2c_modifiers.control_count >= QASM2C_MAX_CONTROLS) {
        pauli_fail("maximum number of controls exceeded");
    }
    qasm2c_modifiers.controls[qasm2c_modifiers.control_count] = control;
    qasm2c_modifiers.control_values[qasm2c_modifiers.control_count] = value;
    qasm2c_modifiers.control_count++;
}

void ctrl_begin(Qubit control) {
    pauli_push_control(control, true);
}

void negctrl_begin(Qubit control) {
    pauli_push_control(control, false);
}

void ctrl_end(void) {
    if (qasm2c_modifiers.control_count <= 0) {
        pauli_fail("ctrl_end called with empty control stack");
    }
    qasm2c_modifiers.control_count--;
}

void inv_begin(void) {
    if (qasm2c_modifiers.inversion_count >= QASM2C_MAX_INVERSIONS) {
        pauli_fail("maximum number of nested inversions exceeded");
    }
    qasm2c_modifiers.inversion_starts[qasm2c_modifiers.inversion_count++] = pauli_tape_length();
}

void inv_end(void) {
    if (qasm2c_modifiers.inversion_count <= 0) {
        pauli_fail("inv_end called with empty inversion stack");
    }
    size_t start = qasm2c_modifiers.inversion_starts[--qasm2c_modifiers.inversion_count];
    pauli_tape_invert_from(start);
}

void U(double theta, double phi, double lambda, Qubit target) {
    pauli_flip_negative_controls();
    pauli_push_ctrl_u(
        qasm2c_modifiers.controls,
        qasm2c_modifiers.control_count,
        (theta + phi + lambda) * 0.5,
        theta,
        phi,
        lambda,
        target
    );
    pauli_flip_negative_controls();
}

void gphase(double angle) {
    int count = qasm2c_modifiers.control_count;
    if (count == 0) {
        return;
    }
    pauli_flip_negative_controls();
    pauli_push_ctrl_u(
        qasm2c_modifiers.controls,
        count - 1,
        angle * 0.5,
        0.0,
        0.0,
        angle,
        qasm2c_modifiers.controls[count - 1]
    );
    pauli_flip_negative_controls();
}

void reset(Qubit target) {
    pauli_tape_push_reset(target);
}
