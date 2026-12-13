# Regole del progetto qasm2c

## Panoramica
- Transpiler da **OpenQASM 2.0** a **C** in Java (`it.unito.qasm2c`), con build Gradle 9 (`build.gradle.kts`, `settings.gradle.kts` con Foojay) su **Java 25** e test **JUnit 5**.
- Libreria standard OpenQASM 2.0 inclusa nel classpath in `src/main/resources/stdlib/qelib1.inc`.
- La cartella `examples/` alla root è gitignored e contiene circuiti `.qasm` di prova.

## Stile Java
- Usa `var` per le variabili locali (inclusi i cicli `for-each`) ovunque sia possibile.
- Evita commenti inutili nel codice (inclusi Javadoc ridondanti che descrivono ciò che è già chiaro da nomi e tipi).
- Usa `_` per le variabili inutilizzate ove possibile.
- **Costruttori senza I/O né side-effect**: se un componente deve leggere un primo elemento in fase di avvio, usa costruttore `private` + factory `static init(...)` (pattern usato in `QasmLexer.LexerIterator` e `QasmParser.TokenParser`).
- **AST immutabile**: `QasmAst` usa `record` e `sealed interface`; evitare campi mutabili o `nullable` sui nodi AST. Eventuali metadati o arricchimenti per-nodo vivono in strutture esterne (es. `IdentityHashMap` per non collidere sull'uguaglianza strutturale dei `record`) o passate separate.

## Architettura e stato della pipeline
- **`source`** (`SourceSpan`): `(String source, int line, int column, int offset, int length)` con `DEFAULT_SOURCE = "<input>"`, `endOffset()` e `merge(SourceSpan)` (che verifica lo stesso `source`).
- **`lexer`** (`QasmLexer`, `QasmToken`, `QasmTokenKind`, `QasmLexerException`): stream lazy (`tokenize(Reader, source)` / `tokenize(String, source)`).
- **`parser`** (`QasmParser`, `QasmAst`, `QasmAstWalker`, `QasmParserException`):
  - Tipi annidati in `QasmAst` senza prefisso ridondante `Qasm*` (`Program`, `Statement`, `QuantumOperation`, `GateOperation`, `UnitaryOperation`, `Argument`, `Expression`, ecc.).
  - Ogni record dell'AST termina con `SourceSpan span`.
  - `Program.version()` è `Optional<String>` (l'header `OPENQASM <version>;` è opzionale per poter parsare anche file `.inc`).
  - `Expression.RealLiteral` usa `double`, `Expression.IntLiteral` usa `BigInteger`.
  - `QasmAstWalker`: 4 dispatcher `walk(Program | Statement | Argument | Expression)` con `switch` esaustivi + 22 metodi `visit(...)` in overload sui nodi concreti che discendono automaticamente nei figli.
- **`semantic`**:
  - `IncludeResolver` (fuori da `QasmSemanticAnalyzer` per isolare I/O e parsing ricorsivo): risolve ricorsivamente gli `Include` con rilevamento cicli tramite sentinella `null` in `includes`, supporta `Path baseDir` in `FileSystemIncludeLoader` e fallback su `/stdlib/` (`StdlibIncludeLoader`, `DefaultIncludeLoader`).
  - `IncludeMerger`: espande la mappa degli include in un unico `QasmAst.Program` senza nodi `Include`, preservando gli `SourceSpan` originali dei singoli file.
  - `SymbolTable`: contiene `qregs`, `cregs` e `gates` (`GateSymbol.Defined` | `GateSymbol.Opaque`). Non contiene dettagli di layout/allocazione (es. `baseQubitIndex` appartiene alla futura fase IR).
  - `QasmSemanticException`: eccezione semantica con `SourceSpan`.
  - `SymbolResolver`, `QasmSemanticAnalyzer`, `AnalyzedQasmProgram`: attualmente in lavorazione (a `SymbolResolver` mancano ancora nomi riservati, scope locale dei `gate`, registrazione dopo la visita del body per bloccare ricorsione, e controllo riferimenti d'uso; poi seguirà la validazione semantica non di scope).
- **Fasi future**: `ir` (lowering: allocazione qubit `0..N-1`, inlining dei `gate`, broadcasting, valutazione espressioni → `double`) e `codegen` (generazione C).
- **CLI** (`Main`): `--lex [file]`, `--parse [file]`, `-h`/`--help`; senza `--lex`/`--parse` esce con codice `1` finché il transpiler non è implementato.

## Regole semantiche OpenQASM 2.0 adottate
- `include` ha semantica testuale diretta: i simboli sono visibili in ordine di apparizione (niente forward-reference, niente ricorsione nei `gate`, niente `#pragma once` implicito nei diamanti).
- Unico namespace globale per `qreg`, `creg`, `gate` e `opaque`; vietato ridefinire i nomi riservati (`U`, `CX`, `pi`, `sin`, `cos`, `tan`, `exp`, `ln`, `sqrt`).
- Scope locale non annidabile dentro `gate`: `params` distinti, `qubits` formali distinti e disgiunti da `params`; i nomi locali possono coincidere con nomi globali o di altri `gate`.

## Comandi (Windows PowerShell)
- Eseguire tutti i test: `.\gradlew.bat test`
- Eseguire la CLI: `.\gradlew.bat -q run --args="--parse examples/bell.qasm"`
