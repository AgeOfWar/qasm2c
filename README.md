# QASM2C

Transpiler da **OpenQASM 3.0** a **C11** scritto in **Java 25**, corredato da un runtime C basato su **Pauli Propagation** (propagazione all'indietro).

## Pipeline

```text
OpenQASM 3.0
  └─▶ Lexer (QasmLexer)
        └─▶ Parser (QasmParser)
              └─▶ Analisi semantica (QasmSemanticAnalyzer)
                    └─▶ IR (QasmIrConverter)
                          └─▶ Codegen C11 (CCodeGenerator)
```

## Utilizzo

> Negli esempi sotto viene usato `.\gradlew.bat` (Windows PowerShell). Su Linux/macOS sostituisci con `./gradlew`.

### Opzioni CLI

```text
Usage: qasm2c [--lex | --parse | --build] [-o file] [file]
  --lex               Print lexer token stream
  --parse             Print parsed AST
  -b, --build         Compile generated C code into an executable
  -o, --output <file> Write generated C code (and runtime); with --build emits both C and executable
  -h, --help          Show this help message
  [file]              Input OpenQASM 3.0 file (reads from stdin if omitted or '-')
```

| Obiettivo | Comando (PowerShell) |
| --- | --- |
| Emettere il `.c` su file | `.\gradlew.bat -q run --args="-o examples/bell.c examples/bell.qasm"` |
| Emettere l'eseguibile | `.\gradlew.bat -q run --args="--build examples/bell.qasm"` |
| Emettere sia `.c` che eseguibile | `.\gradlew.bat -q run --args="-b -o examples/bell.c examples/bell.qasm"` |
| Ispezionare i token del lexer | `.\gradlew.bat -q run --args="--lex examples/bell.qasm"` |
| Ispezionare l'AST | `.\gradlew.bat -q run --args="--parse examples/bell.qasm"` |

### Esempio

Dato `bell.qasm`:

```qasm
OPENQASM 3.0;
include "stdgates.inc";

qubit[2] q;
output bit[2] c;

h q[0];
cx q[0], q[1];
c = measure q;
```

Codice C generato (`bell.c`):

```c
#include <stdbool.h>
#include <stddef.h>

#include "pauli_runtime.h"

static void x(Qubit a) {
    U(PI, 0, PI, a);
    gphase(-PI / 2);
}

static void h(Qubit a) {
    U(PI / 2, 0, PI, a);
    gphase(-PI / 4);
}

static void cx(Qubit a, Qubit b) {
    ctrl_begin(a);
    x(b);
    ctrl_end();
}

static void circuit(void) {
    const Qubit q[2] = {0, 1};
    bool c[2] = {false};

    h(q[0]);
    cx(q[0], q[1]);
    measure_register(q, c, 2);

    output_bits("c", c, 2);
}

int main(int argc, char **argv) {
    size_t shots = parse_args(&argc, argv, 0, "");

    for (size_t shot = 0; shot < shots; ++shot) {
        pauli_tape_init(2);
        circuit();
        pauli_tape_free();
    }

    print_output();
    return 0;
}
```

Compilazione ed esecuzione:

```powershell
.\gradlew.bat -q run --args="--build bell.qasm"

# Singolo shot (zero allocazioni extra nel runtime)
.\bell.exe
# Output: c=11

# Più shot con riepilogo aggregato
.\bell.exe --shots=1000
```

Esempio di output con `--shots=1000`:

```text
Shots: 1000

[c]
  00: 503 (50.30%)
  11: 497 (49.70%)
  bit[0]: P(0)=0.5030, P(1)=0.4970
  bit[1]: P(0)=0.5030, P(1)=0.4970
```

### Circuiti con `input`

Se il circuito dichiara variabili `input`, vanno passate da riga di comando nell'ordine di dichiarazione. Il flag `--shots=<N>` (o `--shots <N>`) può comparire in qualsiasi posizione:

```powershell
.\gradlew.bat -q run --args="--build examples/qc.qasm"
.\qc.exe 1.0471975511965976
.\qc.exe --shots=1000 1.0471975511965976
.\qc.exe 1.0471975511965976 --shots 100
```

### Compilazione manuale del C generato

Dopo aver generato `bell.c` con `-o`:

- **GCC / Clang**:
  ```bash
  gcc -O2 -std=c11 -I. bell.c pauli_*.c -lm -o bell
  ```

### Opzioni dell'eseguibile

- `--shots=<N>` / `--shots <N>`: esegue il circuito `N` volte e stampa distribuzioni, percentuali e marginali (`P(0)`/`P(1)` per `bit`/`bit[N]`, `P(true)`/`P(false)` per `bool`, media per `int`/`uint`/`float`, conteggi per `complex`).
- `--max-weight=<W>` / `--max-weight <W>`: imposta a runtime il pesomassimo delle stringhe di Pauli mantenute nella propagazione (`0` = nessuntroncamento).
- `QASM2C_SEED`: variabile d'ambiente numerica per inizializzare in mododeterministico il PRNG **SplitMix64** (se assente usa `time(NULL)`).
  ```powershell
  $env:QASM2C_SEED = "42"
  .\bell.exe --shots=100 --max-weight=4
  ```

## Cosa non è ancora supportato

- Calibrazione e funzioni esterne: `cal`, `defcal`, `defcalgrammar`, `extern`.
- Qubit hardware e timing/scheduling: qubit fisici (`$0`, ...), `box`, `delay`, `duration`, `stretch`, `durationof`, letterali temporali e specificatori di durata sulle chiamate a gate/`gphase`.
- le chiamate ricorsive in `def` non sono supportate.
- Concatenazione di alias con `++`.
- Modificatore `pow(...)`, di conseguenza falliscono in codegen i gate di `stdgates.inc` definiti tramite `pow`: `s`, `sdg`, `t`, `tdg`, `sx`
- slicing (`[a:b]`) e set di indici (`[{0, 2}]`);
- assegnamenti parziali su array multidimensionali;
- array literal fuori da dichiarazioni/inizializzatori;
- riferimenti ad array (`readonly`/`mutable array[...]`) come parametri.
- su `bit[N]` sono supportati solo `==` e `!=` tra due registri (niente`~`, `&`, `|`, `^`, shift, confronti con scalari o cast tra `bit[N]` ealtri tipi);
- `measure` su un intero registro è ammessa solo come statement o comeassegnamento diretto (`c = measure q;`), non come sotto-espressione.
- `popcount`, `rotl`, `rotr` (e `sizeof` su tipi non-array).
- `array` non è supportato né come `input` né come `output`, `complex` non è supportato come `input`.
- il codice generato per `complex` usa `double complex` C11 (`<complex.h>`), supportato da `gcc` e `clang` ma non dal compilatore C di MSVC.
