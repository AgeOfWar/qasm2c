package it.unito.qasm2c.lexer;

public sealed interface QasmTokenKind {
    enum IntBase {
        BINARY(2),
        OCTAL(8),
        DECIMAL(10),
        HEX(16);

        private final int radix;

        IntBase(int radix) {
            this.radix = radix;
        }

        public int radix() {
            return radix;
        }
    }

    enum TimeUnit {
        DT,
        NS,
        US,
        MS,
        S
    }

    record OpenQasm() implements QasmTokenKind {}
    record Include() implements QasmTokenKind {}
    record DefcalGrammar() implements QasmTokenKind {}
    record Def() implements QasmTokenKind {}
    record Cal() implements QasmTokenKind {}
    record Defcal() implements QasmTokenKind {}
    record Gate() implements QasmTokenKind {}
    record Extern() implements QasmTokenKind {}
    record Box() implements QasmTokenKind {}
    record Let() implements QasmTokenKind {}

    record Break() implements QasmTokenKind {}
    record Continue() implements QasmTokenKind {}
    record If() implements QasmTokenKind {}
    record Else() implements QasmTokenKind {}
    record End() implements QasmTokenKind {}
    record Return() implements QasmTokenKind {}
    record For() implements QasmTokenKind {}
    record While() implements QasmTokenKind {}
    record In() implements QasmTokenKind {}
    record Switch() implements QasmTokenKind {}
    record Case() implements QasmTokenKind {}
    record Default() implements QasmTokenKind {}
    record Nop() implements QasmTokenKind {}
    record Pragma() implements QasmTokenKind {}

    record Input() implements QasmTokenKind {}
    record Output() implements QasmTokenKind {}
    record Const() implements QasmTokenKind {}
    record Readonly() implements QasmTokenKind {}
    record Mutable() implements QasmTokenKind {}
    record Qubit() implements QasmTokenKind {}
    record Bool() implements QasmTokenKind {}
    record Bit() implements QasmTokenKind {}
    record Int() implements QasmTokenKind {}
    record Uint() implements QasmTokenKind {}
    record Float() implements QasmTokenKind {}
    record Angle() implements QasmTokenKind {}
    record Complex() implements QasmTokenKind {}
    record Array() implements QasmTokenKind {}
    record Void() implements QasmTokenKind {}
    record Duration() implements QasmTokenKind {}
    record Stretch() implements QasmTokenKind {}

    record Gphase() implements QasmTokenKind {}
    record Inv() implements QasmTokenKind {}
    record Pow() implements QasmTokenKind {}
    record Ctrl() implements QasmTokenKind {}
    record Negctrl() implements QasmTokenKind {}
    record Dim() implements QasmTokenKind {}
    record DurationOf() implements QasmTokenKind {}
    record Delay() implements QasmTokenKind {}
    record Reset() implements QasmTokenKind {}
    record Measure() implements QasmTokenKind {}
    record Barrier() implements QasmTokenKind {}
    record Imag() implements QasmTokenKind {}

    record LParen() implements QasmTokenKind {}
    record RParen() implements QasmTokenKind {}
    record LBracket() implements QasmTokenKind {}
    record RBracket() implements QasmTokenKind {}
    record LBrace() implements QasmTokenKind {}
    record RBrace() implements QasmTokenKind {}
    record Colon() implements QasmTokenKind {}
    record Semicolon() implements QasmTokenKind {}
    record Dot() implements QasmTokenKind {}
    record Comma() implements QasmTokenKind {}
    record At() implements QasmTokenKind {}

    record Equal() implements QasmTokenKind {}
    record Arrow() implements QasmTokenKind {}
    record Plus() implements QasmTokenKind {}
    record PlusPlus() implements QasmTokenKind {}
    record Minus() implements QasmTokenKind {}
    record Star() implements QasmTokenKind {}
    record StarStar() implements QasmTokenKind {}
    record Slash() implements QasmTokenKind {}
    record Percent() implements QasmTokenKind {}
    record Pipe() implements QasmTokenKind {}
    record PipePipe() implements QasmTokenKind {}
    record Amp() implements QasmTokenKind {}
    record AmpAmp() implements QasmTokenKind {}
    record Caret() implements QasmTokenKind {}
    record Tilde() implements QasmTokenKind {}
    record Bang() implements QasmTokenKind {}

    record EqualEqual() implements QasmTokenKind {}
    record BangEqual() implements QasmTokenKind {}
    record Less() implements QasmTokenKind {}
    record LessEqual() implements QasmTokenKind {}
    record Greater() implements QasmTokenKind {}
    record GreaterEqual() implements QasmTokenKind {}

    record ShiftLeft() implements QasmTokenKind {}
    record ShiftRight() implements QasmTokenKind {}

    record PlusEqual() implements QasmTokenKind {}
    record MinusEqual() implements QasmTokenKind {}
    record StarEqual() implements QasmTokenKind {}
    record SlashEqual() implements QasmTokenKind {}
    record PercentEqual() implements QasmTokenKind {}
    record AmpEqual() implements QasmTokenKind {}
    record PipeEqual() implements QasmTokenKind {}
    record CaretEqual() implements QasmTokenKind {}
    record ShiftLeftEqual() implements QasmTokenKind {}
    record ShiftRightEqual() implements QasmTokenKind {}
    record StarStarEqual() implements QasmTokenKind {}

    record VersionSpecifier(String value) implements QasmTokenKind {}
    record Identifier(String name) implements QasmTokenKind {}
    record HardwareQubit(String value) implements QasmTokenKind {}
    record AnnotationKeyword(String name) implements QasmTokenKind {}
    record RemainingLineContent(String content) implements QasmTokenKind {}
    record CalibrationBlock(String content) implements QasmTokenKind {}
    record BooleanLiteral(boolean value) implements QasmTokenKind {}
    record IntLiteral(String value, IntBase base) implements QasmTokenKind {}
    record FloatLiteral(String value) implements QasmTokenKind {}
    record ImaginaryLiteral(String value) implements QasmTokenKind {}
    record TimingLiteral(String value, TimeUnit unit) implements QasmTokenKind {}
    record BitstringLiteral(String value) implements QasmTokenKind {}
    record StringLiteral(String value) implements QasmTokenKind {}

    record Eof() implements QasmTokenKind {}
}
