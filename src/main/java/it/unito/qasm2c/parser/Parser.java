package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.lexer.QasmTokenKind;
import it.unito.qasm2c.parser.QasmAst.Barrier;
import it.unito.qasm2c.parser.QasmAst.BinaryOperation;
import it.unito.qasm2c.parser.QasmAst.CregDeclaration;
import it.unito.qasm2c.parser.QasmAst.CxOperation;
import it.unito.qasm2c.parser.QasmAst.GateCall;
import it.unito.qasm2c.parser.QasmAst.GateDeclaration;
import it.unito.qasm2c.parser.QasmAst.IfStatement;
import it.unito.qasm2c.parser.QasmAst.Include;
import it.unito.qasm2c.parser.QasmAst.MathFunction;
import it.unito.qasm2c.parser.QasmAst.Measure;
import it.unito.qasm2c.parser.QasmAst.OpaqueDeclaration;
import it.unito.qasm2c.parser.QasmAst.QasmArgument;
import it.unito.qasm2c.parser.QasmAst.QasmExpression;
import it.unito.qasm2c.parser.QasmAst.QasmGateOperation;
import it.unito.qasm2c.parser.QasmAst.QasmProgram;
import it.unito.qasm2c.parser.QasmAst.QasmQuantumOperation;
import it.unito.qasm2c.parser.QasmAst.QasmStatement;
import it.unito.qasm2c.parser.QasmAst.QasmUnitaryOperation;
import it.unito.qasm2c.parser.QasmAst.QregDeclaration;
import it.unito.qasm2c.parser.QasmAst.Reset;
import it.unito.qasm2c.parser.QasmAst.UOperation;
import it.unito.qasm2c.parser.QasmAst.UnaryOperation;
import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public class Parser {
    public Parser() {
    }

    public QasmProgram parse(Stream<QasmToken> tokens) {
        Objects.requireNonNull(tokens, "tokens must not be null");
        return TokenParser.init(tokens.iterator()).parseProgram();
    }

    private static final class TokenParser {
        private final Iterator<QasmToken> tokens;
        private QasmToken current;

        private static TokenParser init(Iterator<QasmToken> tokens) {
            var parser = new TokenParser(tokens);
            parser.advance();
            return parser;
        }

        private TokenParser(Iterator<QasmToken> tokens) {
            this.tokens = tokens;
        }

        private QasmProgram parseProgram() {
            if (current == null) throw new IllegalStateException("TokenParser not initialized");
            expect(QasmTokenKind.OpenQasm.class, "'OPENQASM'");
            var versionToken = expect(QasmTokenKind.RealLiteral.class, "OpenQASM version");
            var version = ((QasmTokenKind.RealLiteral) versionToken.kind()).value();
            expect(QasmTokenKind.Semicolon.class, "';'");

            var statements = new ArrayList<QasmStatement>();
            while (!(current.kind() instanceof QasmTokenKind.Eof)) {
                statements.add(parseStatement());
            }
            return new QasmProgram(version, List.copyOf(statements));
        }

        private QasmStatement parseStatement() {
            return switch (current.kind()) {
                case QasmTokenKind.Include _ -> parseInclude();
                case QasmTokenKind.Qreg _ -> parseQregDeclaration();
                case QasmTokenKind.Creg _ -> parseCregDeclaration();
                case QasmTokenKind.Gate _ -> parseGateDeclaration();
                case QasmTokenKind.Opaque _ -> parseOpaqueDeclaration();
                case QasmTokenKind.If _ -> parseIfStatement();
                case QasmTokenKind.Barrier _ -> parseBarrier(true);
                case QasmTokenKind.Measure _ -> parseMeasure();
                case QasmTokenKind.Reset _ -> parseReset();
                case QasmTokenKind.Identifier _ -> parseUnitaryOperation(true);
                default -> throw new QasmParserException("Unexpected token " + describe(current), current);
            };
        }

        private Include parseInclude() {
            expect(QasmTokenKind.Include.class, "'include'");
            var pathToken = expect(QasmTokenKind.StringLiteral.class, "include path string");
            var path = ((QasmTokenKind.StringLiteral) pathToken.kind()).value();
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new Include(path);
        }

        private QregDeclaration parseQregDeclaration() {
            expect(QasmTokenKind.Qreg.class, "'qreg'");
            var name = expectIdentifier("qreg name");
            var size = parseRegisterSize();
            return new QregDeclaration(name, size);
        }

        private CregDeclaration parseCregDeclaration() {
            expect(QasmTokenKind.Creg.class, "'creg'");
            var name = expectIdentifier("creg name");
            var size = parseRegisterSize();
            return new CregDeclaration(name, size);
        }

        private int parseRegisterSize() {
            expect(QasmTokenKind.LBracket.class, "'['");
            var size = expectInt("register size");
            expect(QasmTokenKind.RBracket.class, "']'");
            expect(QasmTokenKind.Semicolon.class, "';'");
            return size;
        }

        private GateDeclaration parseGateDeclaration() {
            expect(QasmTokenKind.Gate.class, "'gate'");
            var name = expectIdentifier("gate name");
            var params = parseOptionalParamNames();
            var qubits = parseIdentifierList();
            expect(QasmTokenKind.LBrace.class, "'{'");

            var body = new ArrayList<QasmGateOperation>();
            while (!(current.kind() instanceof QasmTokenKind.RBrace)) {
                if (current.kind() instanceof QasmTokenKind.Eof) {
                    throw new QasmParserException("Expected '}' to close gate declaration", current);
                }
                body.add(parseGateOperation());
            }
            expect(QasmTokenKind.RBrace.class, "'}'");
            return new GateDeclaration(name, params, qubits, List.copyOf(body));
        }

        private OpaqueDeclaration parseOpaqueDeclaration() {
            expect(QasmTokenKind.Opaque.class, "'opaque'");
            var name = expectIdentifier("opaque gate name");
            var params = parseOptionalParamNames();
            var qubits = parseIdentifierList();
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new OpaqueDeclaration(name, params, qubits);
        }

        private IfStatement parseIfStatement() {
            expect(QasmTokenKind.If.class, "'if'");
            expect(QasmTokenKind.LParen.class, "'('");
            var cregName = expectIdentifier("classical register name");
            expect(QasmTokenKind.EqualEqual.class, "'=='");
            var value = expectBigInteger("integer value");
            expect(QasmTokenKind.RParen.class, "')'");
            var operation = parseQuantumOperation();
            return new IfStatement(cregName, value, operation);
        }

        private QasmQuantumOperation parseQuantumOperation() {
            return switch (current.kind()) {
                case QasmTokenKind.Measure _ -> parseMeasure();
                case QasmTokenKind.Reset _ -> parseReset();
                case QasmTokenKind.Identifier _ -> parseUnitaryOperation(true);
                default -> throw new QasmParserException("Expected quantum operation, found " + describe(current), current);
            };
        }

        private QasmGateOperation parseGateOperation() {
            return switch (current.kind()) {
                case QasmTokenKind.Barrier _ -> parseBarrier(false);
                case QasmTokenKind.Identifier _ -> parseUnitaryOperation(false);
                default -> throw new QasmParserException("Expected gate operation, found " + describe(current), current);
            };
        }

        private Barrier parseBarrier(boolean allowIndexed) {
            expect(QasmTokenKind.Barrier.class, "'barrier'");
            var arguments = parseArgumentList(allowIndexed);
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new Barrier(arguments);
        }

        private Measure parseMeasure() {
            expect(QasmTokenKind.Measure.class, "'measure'");
            var source = parseArgument(true);
            expect(QasmTokenKind.Arrow.class, "'->'");
            var target = parseArgument(true);
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new Measure(source, target);
        }

        private Reset parseReset() {
            expect(QasmTokenKind.Reset.class, "'reset'");
            var target = parseArgument(true);
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new Reset(target);
        }

        private QasmUnitaryOperation parseUnitaryOperation(boolean allowIndexed) {
            var name = expectIdentifier("gate name");

            if (name.equals("U")) {
                expect(QasmTokenKind.LParen.class, "'('");
                var theta = parseExpression();
                expect(QasmTokenKind.Comma.class, "','");
                var phi = parseExpression();
                expect(QasmTokenKind.Comma.class, "','");
                var lambda = parseExpression();
                expect(QasmTokenKind.RParen.class, "')'");
                var target = parseArgument(allowIndexed);
                expect(QasmTokenKind.Semicolon.class, "';'");
                return new UOperation(theta, phi, lambda, target);
            }

            if (name.equals("CX")) {
                var control = parseArgument(allowIndexed);
                expect(QasmTokenKind.Comma.class, "','");
                var target = parseArgument(allowIndexed);
                expect(QasmTokenKind.Semicolon.class, "';'");
                return new CxOperation(control, target);
            }

            var params = parseOptionalExpressionArgs();
            var arguments = parseArgumentList(allowIndexed);
            expect(QasmTokenKind.Semicolon.class, "';'");
            return new GateCall(name, params, arguments);
        }

        private List<String> parseOptionalParamNames() {
            if (!match(QasmTokenKind.LParen.class)) {
                return List.of();
            }
            if (match(QasmTokenKind.RParen.class)) {
                return List.of();
            }
            var params = parseIdentifierList();
            expect(QasmTokenKind.RParen.class, "')'");
            return params;
        }

        private List<String> parseIdentifierList() {
            var ids = new ArrayList<String>();
            ids.add(expectIdentifier("identifier"));
            while (match(QasmTokenKind.Comma.class)) {
                ids.add(expectIdentifier("identifier"));
            }
            return List.copyOf(ids);
        }

        private List<QasmExpression> parseOptionalExpressionArgs() {
            if (!match(QasmTokenKind.LParen.class)) {
                return List.of();
            }
            if (match(QasmTokenKind.RParen.class)) {
                return List.of();
            }
            var exprs = new ArrayList<QasmExpression>();
            exprs.add(parseExpression());
            while (match(QasmTokenKind.Comma.class)) {
                exprs.add(parseExpression());
            }
            expect(QasmTokenKind.RParen.class, "')'");
            return List.copyOf(exprs);
        }

        private QasmArgument parseArgument(boolean allowIndexed) {
            var name = expectIdentifier("register or qubit identifier");
            if (allowIndexed && match(QasmTokenKind.LBracket.class)) {
                var index = expectInt("index");
                expect(QasmTokenKind.RBracket.class, "']'");
                return new QasmArgument.Indexed(name, index);
            }
            return new QasmArgument.Register(name);
        }

        private List<QasmArgument> parseArgumentList(boolean allowIndexed) {
            var args = new ArrayList<QasmArgument>();
            args.add(parseArgument(allowIndexed));
            while (match(QasmTokenKind.Comma.class)) {
                args.add(parseArgument(allowIndexed));
            }
            return List.copyOf(args);
        }

        private QasmExpression parseExpression() {
            return parseAdditive();
        }

        private QasmExpression parseAdditive() {
            var expr = parseMultiplicative();
            while (true) {
                if (match(QasmTokenKind.Plus.class)) {
                    expr = new QasmExpression.Binary(BinaryOperation.ADD, expr, parseMultiplicative());
                } else if (match(QasmTokenKind.Minus.class)) {
                    expr = new QasmExpression.Binary(BinaryOperation.SUB, expr, parseMultiplicative());
                } else {
                    return expr;
                }
            }
        }

        private QasmExpression parseMultiplicative() {
            var expr = parseUnary();
            while (true) {
                if (match(QasmTokenKind.Star.class)) {
                    expr = new QasmExpression.Binary(BinaryOperation.MUL, expr, parseUnary());
                } else if (match(QasmTokenKind.Slash.class)) {
                    expr = new QasmExpression.Binary(BinaryOperation.DIV, expr, parseUnary());
                } else {
                    return expr;
                }
            }
        }

        private QasmExpression parseUnary() {
            if (match(QasmTokenKind.Minus.class)) {
                return new QasmExpression.Unary(UnaryOperation.NEGATE, parseUnary());
            }
            return parsePower();
        }

        private QasmExpression parsePower() {
            var base = parsePrimary();
            if (match(QasmTokenKind.Caret.class)) {
                return new QasmExpression.Binary(BinaryOperation.POW, base, parseUnary());
            }
            return base;
        }

        private QasmExpression parsePrimary() {
            return switch (current.kind()) {
                case QasmTokenKind.RealLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new QasmExpression.RealLiteral(parseDouble(value, token));
                }
                case QasmTokenKind.IntLiteral(var value) -> {
                    advance();
                    yield new QasmExpression.IntLiteral(new BigInteger(value));
                }
                case QasmTokenKind.Identifier(var name) -> {
                    advance();
                    if (name.equals("pi")) {
                        yield new QasmExpression.Pi();
                    }
                    var mathFn = MathFunction.fromName(name);
                    if (mathFn.isPresent()) {
                        expect(QasmTokenKind.LParen.class, "'('");
                        var arg = parseExpression();
                        expect(QasmTokenKind.RParen.class, "')'");
                        yield new QasmExpression.FunctionCall(mathFn.get(), arg);
                    }
                    yield new QasmExpression.Identifier(name);
                }
                case QasmTokenKind.LParen _ -> {
                    advance();
                    var expr = parseExpression();
                    expect(QasmTokenKind.RParen.class, "')'");
                    yield expr;
                }
                default -> throw new QasmParserException("Expected expression, found " + describe(current), current);
            };
        }

        private void advance() {
            if (current == null) {
                current = nextOrSyntheticEof(new SourceSpan(1, 1, 0));
                return;
            }
            if (current.kind() instanceof QasmTokenKind.Eof) {
                return;
            }
            current = nextOrSyntheticEof(current.span());
        }

        private QasmToken nextOrSyntheticEof(SourceSpan fallbackSpan) {
            if (tokens.hasNext()) {
                return Objects.requireNonNull(tokens.next(), "token must not be null");
            }
            return new QasmToken(new QasmTokenKind.Eof(), "", fallbackSpan);
        }

        private QasmToken expect(Class<? extends QasmTokenKind> kindClass, String expectedDescription) {
            if (!kindClass.isInstance(current.kind())) {
                throw new QasmParserException("Expected " + expectedDescription + ", found " + describe(current), current);
            }
            var matched = current;
            advance();
            return matched;
        }

        private boolean match(Class<? extends QasmTokenKind> kindClass) {
            if (!kindClass.isInstance(current.kind())) {
                return false;
            }
            advance();
            return true;
        }

        private String expectIdentifier(String expectedDescription) {
            var token = expect(QasmTokenKind.Identifier.class, expectedDescription);
            return ((QasmTokenKind.Identifier) token.kind()).name();
        }

        private int expectInt(String expectedDescription) {
            var token = expect(QasmTokenKind.IntLiteral.class, expectedDescription);
            var raw = ((QasmTokenKind.IntLiteral) token.kind()).value();
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                throw new QasmParserException("Integer literal out of range: " + raw, token);
            }
        }

        private BigInteger expectBigInteger(String expectedDescription) {
            var token = expect(QasmTokenKind.IntLiteral.class, expectedDescription);
            var raw = ((QasmTokenKind.IntLiteral) token.kind()).value();
            return new BigInteger(raw);
        }

        private double parseDouble(String raw, QasmToken token) {
            var value = Double.parseDouble(raw);
            if (!Double.isFinite(value)) {
                throw new QasmParserException("Real literal out of range: " + raw, token);
            }
            return value;
        }

        private static String describe(QasmToken token) {
            if (token.kind() instanceof QasmTokenKind.Eof) {
                return "end of file";
            }
            return "'" + token.lexeme() + "'";
        }
    }
}
