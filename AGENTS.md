# Regole del progetto qasm2c

## Panoramica
- Transpiler da **OpenQASM 3.0** puro a **C** in Java (`it.unito.qasm2c`), con build Gradle 9 (`build.gradle.kts`, `settings.gradle.kts` con Foojay) su **Java 25** e test **JUnit 5**.
- Nessuna retrocompatibilità con OpenQASM 2.0 (`qreg`, `creg`, `opaque`, `measure q -> c`, `qelib1.inc` sono rifiutati).
- Libreria standard OpenQASM 3.0 inclusa nel classpath in `src/main/resources/stdlib/stdgates.inc`.
- La cartella `examples/` alla root è gitignored e contiene circuiti OpenQASM 3.0 di prova.

## Stile Java
- Usa `var` per le variabili locali (inclusi i cicli `for-each`) ovunque sia possibile.
- Evita commenti inutili nel codice (inclusi Javadoc ridondanti che descrivono ciò che è già chiaro da nomi e tipi).
- Usa `_` per le variabili inutilizzate ove possibile.
- **Costruttori senza I/O né side-effect**: se un componente deve leggere un primo elemento in fase di avvio, usa costruttore `private` + factory `static init(...)` (pattern usato in `QasmLexer.LexerIterator` e `QasmParser.TokenParser`).
- **AST immutabile**: `QasmAst` usa `record` e `sealed interface`; evitare campi mutabili o `nullable` sui nodi AST. Eventuali metadati o arricchimenti per-nodo vivono in strutture esterne (`IdentityHashMap` in `AnalyzedQasmProgram` per non collidere sull'uguaglianza strutturale dei `record`) o passate separate.

## Architettura e stato della pipeline
- **`source`** (`SourceSpan`): `(String source, int line, int column, int offset, int length)` con `DEFAULT_SOURCE = "<input>"`, `endOffset()` e `merge(SourceSpan)` (che verifica lo stesso `source`).
- **`lexer`** (`QasmLexer`, `QasmToken`, `QasmTokenKind`, `QasmLexerException`): stream lazy (`tokenize(Reader, source)` / `tokenize(String, source)`) completo per OpenQASM 3.0 con lookahead buffer e modalità (`VERSION_IDENTIFIER`, `ARBITRARY_STRING`, `EAT_TO_LINE_END`, `CAL_PRELUDE`, `DEFCAL_PRELUDE`, `CAL_BLOCK`), letterali `0b`/`0o`/`0x`/decimali con `_`, `im`, unità temporali, bitstring, `$qubit`, `#dim`/`#pragma`, `@ann` e identificatori Unicode.
- **`parser`** (`QasmParser`, `QasmAst`, `QasmAstWalker`, `QasmParserException`):
  - Tipi annidati in `QasmAst` senza prefisso ridondante `Qasm*` (`Program`, `Statement`, `Type`, `GateModifier`, `GateOperand`, `IndexOperator`, `Expression`, ecc.).
  - Ogni record dell'AST termina con `SourceSpan span`.
  - `Program.version()` è `Optional<String>` (l'header `OPENQASM <version>;` è opzionale per poter parsare anche file `.inc`).
  - Supporto sintattico completo OpenQASM 3.0 (dichiarazioni, tipi scalari/`qubit`/`array`/`complex`, `const`, `input`/`output`, `let`, `gate` con modificatori e `gphase`, `def`, `extern`, `cal`/`defcal` grezzi, `if`/`else`/`for`/`while`/`switch`/`box`, precedenza espressioni completa con lookahead/`mark`/`restore`).
  - `QasmAstWalker`: dispatcher `walk(...)` esaustivi per `Program`, `Statement`, `Expression`, `Type`, `GateModifier`, `GateOperand`, `IndexOperator`, `IndexElement`, `ForIterable`, `SwitchCase`, `DefcalTarget`, `DefcalArgument`, `DefcalOperand`, `ArrayRefDimensions` e metodi `visit(...)` in overload sui nodi concreti che discendono automaticamente nei figli.
- **`semantic`**:
  - `IncludeResolver` (fuori da `QasmSemanticAnalyzer` per isolare I/O e parsing ricorsivo): risolve ricorsivamente gli `Include` con rilevamento cicli tramite sentinella `null` in `includes`, supporta `Path baseDir` in `FileSystemIncludeLoader` e fallback su `/stdlib/` (`StdlibIncludeLoader`, `DefaultIncludeLoader`).
  - `IncludeMerger`: espande la mappa degli include in un unico `QasmAst.Program` immutabile senza nodi `Include`, preservando gli `SourceSpan` originali dei singoli file.
  - `Symbol` e `SymbolTable`: scope lessicali con catena verso il globale e lookup dei builtin OpenQASM 3.0 (`U`, costanti `pi`/`π`/`tau`/`τ`/`euler`/`ℇ`, funzioni matematiche/bit; `CX` non è builtin ma definito in `stdgates.inc`). Nessun dettaglio di layout/IR (il layout dei qubit appartiene alla fase `ir`).
  - `AstValidator` (Pass 1, solo AST): verifica versione (`3`/`3.x`), assenza di `Include` residui, vincoli strutturali (`qubit`/`gate`/`def`/`input`/`output` solo globali, body del `gate`, `break`/`continue` nei loop, `return` nelle `def`, divieto di indicizzare qubit formali nei `gate`) e rifiuto dei costrutti OpenQASM 3.0 fuori subset (`cal`, `defcal`, `defcalgrammar`, `extern`, `$qubit`, `box`, `delay`, `duration`, `stretch`, `durationof`).
  - `SymbolResolver` (Pass 2): risoluzione di scope, visibilità e binding dei simboli (`SymbolResolution` espone `globalSymbols` e `resolvedSymbols`, incluse le dichiarazioni).
  - `ConstEvaluator` (Pass 3): valutazione best-effort delle espressioni compile-time (`ConstEvaluation` espone `expressionValues` e `symbolValues`), coercizione delle dichiarazioni `const`, cast e builtin costanti (`pi`/`tau`/`euler`, `sin`..`floor`, `sizeof`, `real`/`imag`, `popcount`, `mod`).
  - `TypeChecker` (Pass 4): `SemanticType`, controllo tipi, arità, modificatori (`ctrl`/`negctrl`/`pow`/`inv`), broadcasting, mutabilità, array, indicizzazione/slicing, alias `let`, control-flow e `return` usando i valori in `ConstEvaluation` (`TypeCheckResult` espone `expressionTypes` e `symbolTypes`).
  - `AnalyzedQasmProgram`, `QasmSemanticAnalyzer`, `QasmSemanticException`: orchestrano `AstValidator`, `SymbolResolver`, `ConstEvaluator` e `TypeChecker` esponendo `program`, `symbols` (`SymbolResolution`), `constants` (`ConstEvaluation`) e `types` (`TypeCheckResult`).
- **`ir`** (`QasmIr`, `QasmIrConverter`, `DeadCodeEliminator`): lowering tipizzato dall'AST analizzato (allocazione indici qubit `0..N-1`, espansione `let` e `for`, preservazione delle dichiarazioni `gate`/`def` e rimozione di `gate`/`def`/costanti inutilizzati).
- **`codegen`** (`CCodeGenerator`, `CCodeWriter`, `CCompiler`, `CExpressionEmitter`, `CIdentifiers`, `CIncludes`, `CNameTable`, `CPauliQuantumEmitter`, `CStatementEmitter`, `CTypes`, `QasmCodegenException`): generazione C11 pulita con `static void circuit(...)` + `main` con loop `--shots=<N>` (o `main` diretto per programmi puramente classici), tracciamento on-demand degli header standard (`CIncludes`), macro `PI`/`TAU`/`EULER` (per programmi senza runtime), omissione dei suffissi `LL` superflui, copia automatica del runtime con `-o` e compilazione diretta in eseguibile via `CCompiler` (`gcc`/`clang`/`cc` o MSVC `cl`/`vcvars64.bat`).
- **`runtime`** (`src/main/resources/runtime/`, 15 file C11 modulari):
  - `pauli_runtime.h`: header ombrello che espone `pauli_common.h`, `pauli_tape.h`, `pauli_gates.h`, `pauli_measure.h`, `pauli_shots.h`.
  - `pauli_common.{h,c}`: `Qubit = size_t`, SplitMix64 (`QASM2C_SEED`), peso massimo runtime (`pauli_max_weight`/`pauli_set_max_weight`, default compile-time `QASM2C_MAX_WEIGHT`) e macro compile-time `QASM2C_COEFF_EPS`.
  - `pauli_tape.{h,c}`: tape delle operazioni `U`/`CX`/`RESET`/`PROJECT` e inversione in-place.
  - `pauli_gates.{h,c}`: stack dei modificatori `ctrl`/`negctrl`/`inv`, `U`, `gphase`, `reset`.
  - `pauli_state.{h,c}`: hash table SoA di `Pauli` e troncamento in `pauli_should_truncate`.
  - `pauli_propagation.{h,c}`: propagazione all'indietro Heisenberg `pauli_expectation_z`.
  - `pauli_measure.{h,c}`: `measure`, `measure_register`.
  - `pauli_shots.{h,c}`: `parse_args`, `output_*`, `print_output` con aggregazione `--shots=<N>` e flag `--max-weight=<W>` (stato interno `static`, zero allocazioni senza `--shots`).
- **CLI** (`Main`): `--lex`, `--parse`, `-o`/`--output <file>` (scrive il C e copia il runtime nella stessa directory se presenti qubit), `-b`/`--build` (compila in directory temporanea in un eseguibile nativo; combinato con `-o` emette sia il `.c`/runtime sia l'eseguibile nella stessa cartella), `-h`/`--help`; senza `-o`/`--build` emette il C su stdout.

## Regole semantiche OpenQASM 3.0 adottate
- `include` ha semantica testuale diretta: i simboli sono visibili in ordine di apparizione (niente forward-reference, niente ricorsione nei `gate`/`def`, niente `#pragma once` implicito nei diamanti).
- Versione accettata: `OPENQASM 3;` o `OPENQASM 3.x;` (opzionale nei file `.inc`).
- Dichiarazioni consentite solo a scope globale: `qubit`, `gate`, `def`, `input`, `output`.
- Builtin immutabili e non ridefinibili (`U`, costanti e funzioni builtin).
- Scope isolato per `gate` (parametri e qubit distinti e disgiunti; accesso solo a locali, `gate` globali, `const` globali e builtin; niente indicizzazione dei qubit formali; body limitato a chiamate a gate/`gphase`/`barrier`) e per `def` (accesso solo a parametri/locali, `gate`/`def`/`const` globali e builtin).

## Comandi (Windows PowerShell)
- Eseguire tutti i test: `.\gradlew.bat test`
- Eseguire la CLI (parse): `.\gradlew.bat -q run --args="--parse examples/bell.qasm"`
- Transpilare su file (copia il runtime accanto al `.c`): `.\gradlew.bat -q run --args="-o examples/bell.c examples/bell.qasm"`
- Build diretta in eseguibile: `.\gradlew.bat -q run --args="--build examples/bell.qasm"`
- Eseguire con più shot: `.\examples\bell.exe --shots=100`
