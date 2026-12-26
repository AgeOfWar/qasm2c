#ifndef QASM2C_PAULI_GATES_H
#define QASM2C_PAULI_GATES_H

#include "pauli_common.h"

void ctrl_begin(Qubit control);
void negctrl_begin(Qubit control);
void ctrl_end(void);
void inv_begin(void);
void inv_end(void);

void U(double theta, double phi, double lambda, Qubit target);
void gphase(double angle);
void reset(Qubit target);

#endif
