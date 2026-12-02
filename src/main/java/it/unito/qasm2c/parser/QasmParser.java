package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.lexer.QasmTokenKind;
import it.unito.qasm2c.parser.QasmAst.Argument;
import it.unito.qasm2c.parser.QasmAst.Barrier;
import it.unito.qasm2c.parser.QasmAst.BinaryOperation;
import it.unito.qasm2c.parser.QasmAst.CregDeclaration;
import it.unito.qasm2c.parser.QasmAst.CxOperation;
import it.unito.qasm2c.parser.QasmAst.Expression;
import it.unito.qasm2c.parser.QasmAst.GateCall;
import it.unito.qasm2c.parser.QasmAst.GateDeclaration;
import it.unito.qasm2c.parser.QasmAst.GateOperation;
import it.unito.qasm2c.parser.QasmAst.IfStatement;
import it.unito.qasm2c.parser.QasmAst.Include;
import it.unito.qasm2c.parser.QasmAst.MathFunction;
import it.unito.qasm2c.parser.QasmAst.Measure;
import it.unito.qasm2c.parser.QasmAst.OpaqueDeclaration;
import it.unito.qasm2c.parser.QasmAst.Program;
import it.unito.qasm2c.parser.QasmAst.QregDeclaration;
import it.unito.qasm2c.parser.QasmAst.QuantumOperation;
import it.unito.qasm2c.parser.QasmAst.Reset;
import it.unito.qasm2c.parser.QasmAst.Statement;
import it.unito.qasm2c.parser.QasmAst.UOperation;
import it.unito.qasm2c.parser.QasmAst.UnaryOperation;
import it.unito.qasm2c.parser.QasmAst.UnitaryOperation;
import it.unito.qasm2c.source.SourceSpan;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

public class QasmParser {
    public QasmParser() {
    }

    public Program parse(Stream<QasmToken> tokens) {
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

        private Program parseProgram() {
            if (current == null) throw new IllegalStateException("TokenParser not initialized");
            var startSpan = current.span();
            var version = Optional.<String>empty();
            var endSpan = startSpan;

            if (current.kind() instanceof QasmTokenKind.OpenQasm) {
                expect(QasmTokenKind.OpenQasm.class, "'OPENQASM'");
                var versionToken = expect(QasmTokenKind.RealLiteral.class, "OpenQASM version");
                version = Optional.of(((QasmTokenKind.RealLiteral) versionToken.kind()).value());
                endSpan = expect(QasmTokenKind.Semicolon.class, "';'").span();
            }

            var statements = new ArrayList<Statement>();
            while (!(current.kind() instanceof QasmTokenKind.Eof)) {
                statements.add(parseStatement());
            }
            if (!statements.isEmpty()) {
                endSpan = statements.getLast().span();
            }
            return new Program(version, List.copyOf(statements), startSpan.merge(endSpan));
        }

        private Statement parseStatement() {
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
            var includeToken = expect(QasmTokenKind.Include.class, "'include'");
            var pathToken = expect(QasmTokenKind.StringLiteral.class, "include path string");
            var path = ((QasmTokenKind.StringLiteral) pathToken.kind()).value();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Include(path, includeToken.span().merge(semicolon.span()));
        }

        private QregDeclaration parseQregDeclaration() {
            var qregToken = expect(QasmTokenKind.Qreg.class, "'qreg'");
            var name = expectIdentifier("qreg name");
            var size = parseRegisterSize();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new QregDeclaration(name, size, qregToken.span().merge(semicolon.span()));
        }

        private CregDeclaration parseCregDeclaration() {
            var cregToken = expect(QasmTokenKind.Creg.class, "'creg'");
            var name = expectIdentifier("creg name");
            var size = parseRegisterSize();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new CregDeclaration(name, size, cregToken.span().merge(semicolon.span()));
        }

        private int parseRegisterSize() {
            expect(QasmTokenKind.LBracket.class, "'['");
            var size = expectInt("register size");
            expect(QasmTokenKind.RBracket.class, "']'");
            return size;
        }

        private GateDeclaration parseGateDeclaration() {
            var gateToken = expect(QasmTokenKind.Gate.class, "'gate'");
            var name = expectIdentifier("gate name");
            var params = parseOptionalParamNames();
            var qubits = parseIdentifierList();
            expect(QasmTokenKind.LBrace.class, "'{'");

            var body = new ArrayList<GateOperation>();
            while (!(current.kind() instanceof QasmTokenKind.RBrace)) {
                if (current.kind() instanceof QasmTokenKind.Eof) {
                    throw new QasmParserException("Expected '}' to close gate declaration", current);
                }
                body.add(parseGateOperation());
            }
            var rbraceToken = expect(QasmTokenKind.RBrace.class, "'}'");
            return new GateDeclaration(name, params, qubits, List.copyOf(body), gateToken.span().merge(rbraceToken.span()));
        }

        private OpaqueDeclaration parseOpaqueDeclaration() {
            var opaqueToken = expect(QasmTokenKind.Opaque.class, "'opaque'");
            var name = expectIdentifier("opaque gate name");
            var params = parseOptionalParamNames();
            var qubits = parseIdentifierList();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new OpaqueDeclaration(name, params, qubits, opaqueToken.span().merge(semicolon.span()));
        }

        private IfStatement parseIfStatement() {
            var ifToken = expect(QasmTokenKind.If.class, "'if'");
            expect(QasmTokenKind.LParen.class, "'('");
            var cregName = expectIdentifier("classical register name");
            expect(QasmTokenKind.EqualEqual.class, "'=='");
            var value = expectBigInteger("integer value");
            expect(QasmTokenKind.RParen.class, "')'");
            var operation = parseQuantumOperation();
            return new IfStatement(cregName, value, operation, ifToken.span().merge(operation.span()));
        }

        private QuantumOperation parseQuantumOperation() {
            return switch (current.kind()) {
                case QasmTokenKind.Measure _ -> parseMeasure();
                case QasmTokenKind.Reset _ -> parseReset();
                case QasmTokenKind.Identifier _ -> parseUnitaryOperation(true);
                default -> throw new QasmParserException("Expected quantum operation, found " + describe(current), current);
            };
        }

        private GateOperation parseGateOperation() {
            return switch (current.kind()) {
                case QasmTokenKind.Barrier _ -> parseBarrier(false);
                case QasmTokenKind.Identifier _ -> parseUnitaryOperation(false);
                default -> throw new QasmParserException("Expected gate operation, found " + describe(current), current);
            };
        }

        private Barrier parseBarrier(boolean allowIndexed) {
            var barrierToken = expect(QasmTokenKind.Barrier.class, "'barrier'");
            var arguments = parseArgumentList(allowIndexed);
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Barrier(arguments, barrierToken.span().merge(semicolon.span()));
        }

        private Measure parseMeasure() {
            var measureToken = expect(QasmTokenKind.Measure.class, "'measure'");
            var source = parseArgument(true);
            expect(QasmTokenKind.Arrow.class, "'->'");
            var target = parseArgument(true);
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Measure(source, target, measureToken.span().merge(semicolon.span()));
        }

        private Reset parseReset() {
            var resetToken = expect(QasmTokenKind.Reset.class, "'reset'");
            var target = parseArgument(true);
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Reset(target, resetToken.span().merge(semicolon.span()));
        }

        private UnitaryOperation parseUnitaryOperation(boolean allowIndexed) {
            var nameToken = expect(QasmTokenKind.Identifier.class, "gate name");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();

            if (name.equals("U")) {
                expect(QasmTokenKind.LParen.class, "'('");
                var theta = parseExpression();
                expect(QasmTokenKind.Comma.class, "','");
                var phi = parseExpression();
                expect(QasmTokenKind.Comma.class, "','");
                var lambda = parseExpression();
                expect(QasmTokenKind.RParen.class, "')'");
                var target = parseArgument(allowIndexed);
                var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
                return new UOperation(theta, phi, lambda, target, nameToken.span().merge(semicolon.span()));
            }

            if (name.equals("CX")) {
                var control = parseArgument(allowIndexed);
                expect(QasmTokenKind.Comma.class, "','");
                var target = parseArgument(allowIndexed);
                var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
                return new CxOperation(control, target, nameToken.span().merge(semicolon.span()));
            }

            var params = parseOptionalExpressionArgs();
            var arguments = parseArgumentList(allowIndexed);
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new GateCall(name, params, arguments, nameToken.span().merge(semicolon.span()));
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

        private List<Expression> parseOptionalExpressionArgs() {
            if (!match(QasmTokenKind.LParen.class)) {
                return List.of();
            }
            if (match(QasmTokenKind.RParen.class)) {
                return List.of();
            }
            var exprs = new ArrayList<Expression>();
            exprs.add(parseExpression());
            while (match(QasmTokenKind.Comma.class)) {
                exprs.add(parseExpression());
            }
            expect(QasmTokenKind.RParen.class, "')'");
            return List.copyOf(exprs);
        }

        private Argument parseArgument(boolean allowIndexed) {
            var nameToken = expect(QasmTokenKind.Identifier.class, "register or qubit identifier");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();
            if (allowIndexed && match(QasmTokenKind.LBracket.class)) {
                var index = expectInt("index");
                var rbracketToken = expect(QasmTokenKind.RBracket.class, "']'");
                return new Argument.Indexed(name, index, nameToken.span().merge(rbracketToken.span()));
            }
            return new Argument.Register(name, nameToken.span());
        }

        private List<Argument> parseArgumentList(boolean allowIndexed) {
            var args = new ArrayList<Argument>();
            args.add(parseArgument(allowIndexed));
            while (match(QasmTokenKind.Comma.class)) {
                args.add(parseArgument(allowIndexed));
            }
            return List.copyOf(args);
        }

        private Expression parseExpression() {
            return parseAdditive();
        }

        private Expression parseAdditive() {
            var expr = parseMultiplicative();
            while (true) {
                if (match(QasmTokenKind.Plus.class)) {
                    var right = parseMultiplicative();
                    expr = new Expression.Binary(BinaryOperation.ADD, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.Minus.class)) {
                    var right = parseMultiplicative();
                    expr = new Expression.Binary(BinaryOperation.SUB, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
        }

        private Expression parseMultiplicative() {
            var expr = parseUnary();
            while (true) {
                if (match(QasmTokenKind.Star.class)) {
                    var right = parseUnary();
                    expr = new Expression.Binary(BinaryOperation.MUL, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.Slash.class)) {
                    var right = parseUnary();
                    expr = new Expression.Binary(BinaryOperation.DIV, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
        }

        private Expression parseUnary() {
            if (current.kind() instanceof QasmTokenKind.Minus) {
                var minusSpan = current.span();
                advance();
                var operand = parseUnary();
                return new Expression.Unary(UnaryOperation.NEGATE, operand, minusSpan.merge(operand.span()));
            }
            return parsePower();
        }

        private Expression parsePower() {
            var base = parsePrimary();
            if (match(QasmTokenKind.Caret.class)) {
                var exponent = parseUnary();
                return new Expression.Binary(BinaryOperation.POW, base, exponent, base.span().merge(exponent.span()));
            }
            return base;
        }

        private Expression parsePrimary() {
            return switch (current.kind()) {
                case QasmTokenKind.RealLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.RealLiteral(parseDouble(value, token), token.span());
                }
                case QasmTokenKind.IntLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.IntLiteral(new BigInteger(value), token.span());
                }
                case QasmTokenKind.Identifier(var name) -> {
                    var token = current;
                    advance();
                    if (name.equals("pi")) {
                        yield new Expression.Pi(token.span());
                    }
                    var mathFn = MathFunction.fromName(name);
                    if (mathFn.isPresent()) {
                        expect(QasmTokenKind.LParen.class, "'('");
                        var arg = parseExpression();
                        var rparen = expect(QasmTokenKind.RParen.class, "')'");
                        yield new Expression.FunctionCall(mathFn.get(), arg, token.span().merge(rparen.span()));
                    }
                    yield new Expression.Identifier(name, token.span());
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
                current = nextOrSyntheticEof(new SourceSpan(1, 1, 0, 0));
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
