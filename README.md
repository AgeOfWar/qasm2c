# QASM2C

Transpiler da **OpenQASM 3.0** puro a **C11** scritto in **Java 25**, corredato da un runtime C modulare basato su **Pauli Propagation** (propagazione all'indietro in Heisenberg picture).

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

### Esempio end-to-end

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

Dopo aver generato `bell.c` con `-o`, i 15 file `pauli_*.{h,c}` del runtime sono già presenti nella stessa cartella:

- **GCC / Clang**:
  ```bash
  gcc -O2 -std=c11 -I. bell.c pauli_*.c -lm -o bell
  ```
- **MSVC (`cl`)** (da Developer Command Prompt / dopo `vcvars64.bat`):
  ```powershell
  cl /nologo /O2 /std:c11 /D_CRT_SECURE_NO_WARNINGS /I. bell.c pauli_*.c /Fe:bell.exe
  ```

### Opzioni dell'eseguibile e del runtime

- **A runtime**
  - `--shots=<N>` / `--shots <N>`: esegue il circuito `N` volte e stampa distribuzioni, percentuali e marginali (`P(0)`/`P(1)` per `bit`/`bit[N]`, `P(true)`/`P(false)` per `bool`, media per `int`/`uint`/`float`, conteggi per `complex`). Richiede un intero decimale strettamente positivo `<= SIZE_MAX`; non può essere ripetuto.
  - `QASM2C_SEED`: variabile d'ambiente numerica per inizializzare in modo deterministico il PRNG **SplitMix64** (se assente usa `time(NULL)`).
    ```powershell
    $env:QASM2C_SEED = "42"
    .\bell.exe --shots=100
    ```
- **A compile-time** (quando compili manualmente il C generato)
  - `QASM2C_MAX_WEIGHT` (default `0`): peso massimo delle stringhe di Pauli mantenute nella propagazione (`0` = nessun troncamento).
  - `QASM2C_COEFF_EPS` (default `1e-12`): soglia sotto la quale un coefficiente viene troncato a zero.
  ```bash
  gcc -O2 -std=c11 -DQASM2C_MAX_WEIGHT=4 -DQASM2C_COEFF_EPS=1e-6 bell.c pauli_*.c -lm -o bell
  ```

### Eseguire i test

```powershell
.\gradlew.bat test
```

## Cosa non è ancora supportato

### OpenQASM 2.0 (escluso per scelta)

Non è prevista retrocompatibilità con OpenQASM 2.0: sono accettate solo le intestazioni `OPENQASM 3;` / `OPENQASM 3.x;` (opzionali nei file `.inc`). Costrutti legacy come `qreg`, `creg`, `opaque`, `measure q -> c` e `qelib1.inc` vengono rifiutati.

### Costrutti OpenQASM 3.0 esclusi in analisi semantica

- **Calibrazione e funzioni esterne**: `cal`, `defcal`, `defcalgrammar`, `extern`.
- **Qubit hardware e timing/scheduling**: qubit fisici (`$0`, ...), `box`, `delay`, `duration`, `stretch`, `durationof`, letterali temporali e specificatori di durata sulle chiamate a gate/`gphase`.
- **Visibilità e ricorsione**: gli `include` hanno semantica testuale in ordine di apparizione; non sono supportati forward-reference, ricorsione in `gate`/`def` né deduplicazione implicita (`#pragma once`) degli include a diamante.
- **Vincoli di scope**: `qubit`, `gate`, `def`, `input` e `output` sono ammessi solo a scope globale; nei body dei `gate` non si possono indicizzare qubit formali né usare costrutti diversi da chiamate a gate/`gphase`/`barrier`.

### Limitazioni in IR

- Concatenazione di alias con `++`.

### Limitazioni in codegen C

- **Modificatore `pow(...)`**: non ancora emesso dal codegen (anche se la primitiva interna è presente nel runtime). Di conseguenza falliscono in codegen i gate di `stdgates.inc` definiti tramite `pow`:
  - `s`, `sdg`, `t`, `tdg`, `sx`
  - Workaround: usare le rotazioni equivalenti (`p(pi / 2)`, `p(-pi / 2)`, `p(pi / 4)`, `p(-pi / 4)`, `rx(pi / 2)`).
- **Indicizzazione, array e parametri**:
  - slicing (`[a:b]`) e set di indici (`[{0, 2}]`);
  - assegnamenti parziali su array multidimensionali;
  - array literal fuori da dichiarazioni/inizializzatori;
  - riferimenti ad array (`readonly`/`mutable array[...]`) come parametri.
- **Operazioni su `bit[N]` e misure**:
  - su `bit[N]` sono supportati solo `==` e `!=` tra due registri (niente `~`, `&`, `|`, `^`, shift, confronti con scalari o cast tra `bit[N]` e altri tipi);
  - `measure` su un intero registro è ammessa solo come statement o come assegnamento diretto (`c = measure q;`), non come sotto-espressione.
- **Builtin non supportate in codegen**: `popcount`, `rotl`, `rotr` (e `sizeof` su tipi non-array).
- **Tipi `input` / `output`**:
  - `array` non è supportato né come `input` né come `output`;
  - `complex` non è supportato come `input`.
- **Portabilità `complex` con MSVC**: il codice generato per `complex` usa `double complex` C11 (`<complex.h>`), supportato da `gcc` e `clang` ma non dal compilatore C di MSVC.
