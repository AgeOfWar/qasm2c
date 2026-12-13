package it.unito.qasm2c.parser;

import it.unito.qasm2c.lexer.QasmToken;
import it.unito.qasm2c.lexer.QasmTokenKind;
import it.unito.qasm2c.parser.QasmAst.*;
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
        private final Iterator<QasmToken> source;
        private final ArrayList<QasmToken> buffer = new ArrayList<>();
        private int index = 0;
        private QasmToken current;

        private static TokenParser init(Iterator<QasmToken> tokens) {
            var parser = new TokenParser(tokens);
            parser.current = parser.peek(0);
            return parser;
        }

        private TokenParser(Iterator<QasmToken> tokens) {
            this.source = tokens;
        }

        private Program parseProgram() {
            if (current == null) throw new IllegalStateException("TokenParser not initialized");
            var startSpan = current.span();
            var version = Optional.<String>empty();
            var endSpan = startSpan;

            if (current.kind() instanceof QasmTokenKind.OpenQasm) {
                expect(QasmTokenKind.OpenQasm.class, "'OPENQASM'");
                var versionToken = expect(QasmTokenKind.VersionSpecifier.class, "OpenQASM version");
                version = Optional.of(((QasmTokenKind.VersionSpecifier) versionToken.kind()).value());
                endSpan = expect(QasmTokenKind.Semicolon.class, "';'").span();
            }

            var statements = new ArrayList<Statement>();
            while (!(current.kind() instanceof QasmTokenKind.Eof)) {
                statements.add(parseStatementOrScope());
            }
            if (!statements.isEmpty()) {
                endSpan = statements.getLast().span();
            }
            return new Program(version, List.copyOf(statements), startSpan.merge(endSpan));
        }

        private Statement parseStatementOrScope() {
            if (current.kind() instanceof QasmTokenKind.LBrace) {
                return parseBlock();
            }
            return parseStatement();
        }

        private Statement parseStatement() {
            if (current.kind() instanceof QasmTokenKind.Pragma) {
                return parsePragma();
            }
            if (current.kind() instanceof QasmTokenKind.AnnotationKeyword) {
                var annotations = new ArrayList<Annotation>();
                while (current.kind() instanceof QasmTokenKind.AnnotationKeyword(var keyword)) {
                    var keywordToken = current;
                    advance();
                    var content = Optional.<String>empty();
                    var endSpan = keywordToken.span();
                    if (current.kind() instanceof QasmTokenKind.RemainingLineContent(var text)) {
                        content = Optional.of(text);
                        endSpan = current.span();
                        advance();
                    }
                    annotations.add(new Annotation(keyword, content, keywordToken.span().merge(endSpan)));
                }
                var target = parseAnnotatableStatement();
                var fullSpan = annotations.getFirst().span().merge(target.span());
                return new AnnotatedStatement(List.copyOf(annotations), target, fullSpan);
            }
            return parseUnannotatedStatement();
        }

        private Statement parseAnnotatableStatement() {
            return switch (current.kind()) {
                case QasmTokenKind.Eof _ -> throw new QasmParserException("Expected statement after annotation", current);
                case QasmTokenKind.RBrace _ -> throw new QasmParserException("Expected statement after annotation, found '}'", current);
                case QasmTokenKind.Pragma _ -> throw new QasmParserException("Pragma cannot be annotated", current);
                case QasmTokenKind.LBrace _ -> throw new QasmParserException("Scope block cannot be annotated directly", current);
                default -> parseUnannotatedStatement();
            };
        }

        private Statement parseUnannotatedStatement() {
            return switch (current.kind()) {
                case QasmTokenKind.Include _ -> parseInclude();
                case QasmTokenKind.DefcalGrammar _ -> parseDefcalGrammar();
                case QasmTokenKind.Qubit _ -> parseQuantumDeclaration();
                case QasmTokenKind.Const _ -> parseConstDeclaration();
                case QasmTokenKind.Input _, QasmTokenKind.Output _ -> parseIoDeclaration();
                case QasmTokenKind.Let _ -> parseAliasDeclaration();
                case QasmTokenKind.Gate _ -> parseGateDeclaration();
                case QasmTokenKind.Def _ -> parseDefDeclaration();
                case QasmTokenKind.Extern _ -> parseExternDeclaration();
                case QasmTokenKind.Cal _ -> parseCalStatement();
                case QasmTokenKind.Defcal _ -> parseDefcalStatement();
                case QasmTokenKind.Inv _, QasmTokenKind.Pow _, QasmTokenKind.Ctrl _, QasmTokenKind.Negctrl _ ->
                        parseModifiedGateOrGphaseCall();
                case QasmTokenKind.Gphase _ -> parseGphaseCall(List.of());
                case QasmTokenKind.Reset _ -> parseReset();
                case QasmTokenKind.Barrier _ -> parseBarrier();
                case QasmTokenKind.Delay _ -> parseDelay();
                case QasmTokenKind.Nop _ -> parseNop();
                case QasmTokenKind.Box _ -> parseBoxStatement();
                case QasmTokenKind.If _ -> parseIfStatement();
                case QasmTokenKind.For _ -> parseForStatement();
                case QasmTokenKind.While _ -> parseWhileStatement();
                case QasmTokenKind.Switch _ -> parseSwitchStatement();
                case QasmTokenKind.Break _ -> parseBreakStatement();
                case QasmTokenKind.Continue _ -> parseContinueStatement();
                case QasmTokenKind.End _ -> parseEndStatement();
                case QasmTokenKind.Return _ -> parseReturnStatement();
                case QasmTokenKind.Measure _ -> parseMeasureStatement();
                case QasmTokenKind.Identifier(var name) -> parseIdentifierStatement(name);
                default -> {
                    if (isClassicalTypeStart(current.kind())) {
                        yield parseClassicalDeclarationOrExpressionStatement();
                    }
                    if (isExpressionStart(current.kind())) {
                        yield parseExpressionStatement();
                    }
                    throw new QasmParserException("Unexpected token " + describe(current), current);
                }
            };
        }

        private Statement parseIdentifierStatement(String name) {
            if ((name.equals("qreg") || name.equals("creg") || name.equals("opaque"))
                    && peek(1).kind() instanceof QasmTokenKind.Identifier) {
                throw new QasmParserException(
                        "OpenQASM 2.0 syntax '" + name + "' is not supported; use OpenQASM 3.0 declarations",
                        current
                );
            }

            var afterIndices = skipIndexOperators(1);
            if (isAssignmentOperator(peek(afterIndices).kind())) {
                return parseAssignmentStatement();
            }

            var pos = 1;
            if (peek(pos).kind() instanceof QasmTokenKind.LParen) {
                pos = skipBalanced(pos, QasmTokenKind.LParen.class, QasmTokenKind.RParen.class);
            }
            if (peek(pos).kind() instanceof QasmTokenKind.LBracket) {
                pos = skipBalanced(pos, QasmTokenKind.LBracket.class, QasmTokenKind.RBracket.class);
            }
            if (isGateOperandStart(peek(pos).kind())) {
                return parseGateCallStatement(List.of());
            }

            return parseExpressionStatement();
        }

        private Statement parseClassicalDeclarationOrExpressionStatement() {
            var saved = mark();
            parseClassicalType();
            if (current.kind() instanceof QasmTokenKind.LParen) {
                restore(saved);
                return parseExpressionStatement();
            }
            restore(saved);
            return parseClassicalDeclaration();
        }

        private Block parseBlock() {
            var lbrace = expect(QasmTokenKind.LBrace.class, "'{'");
            var statements = new ArrayList<Statement>();
            while (!(current.kind() instanceof QasmTokenKind.RBrace)) {
                if (current.kind() instanceof QasmTokenKind.Eof) {
                    throw new QasmParserException("Expected '}' to close block", current);
                }
                statements.add(parseStatementOrScope());
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new Block(List.copyOf(statements), lbrace.span().merge(rbrace.span()));
        }

        private Pragma parsePragma() {
            var pragmaToken = expect(QasmTokenKind.Pragma.class, "'pragma'");
            var contentToken = expect(QasmTokenKind.RemainingLineContent.class, "pragma directive content");
            var content = ((QasmTokenKind.RemainingLineContent) contentToken.kind()).content();
            return new Pragma(content, pragmaToken.span().merge(contentToken.span()));
        }

        private Include parseInclude() {
            var includeToken = expect(QasmTokenKind.Include.class, "'include'");
            var pathToken = expect(QasmTokenKind.StringLiteral.class, "include path string");
            var path = ((QasmTokenKind.StringLiteral) pathToken.kind()).value();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Include(path, includeToken.span().merge(semicolon.span()));
        }

        private DefcalGrammar parseDefcalGrammar() {
            var keyword = expect(QasmTokenKind.DefcalGrammar.class, "'defcalgrammar'");
            var nameToken = expect(QasmTokenKind.StringLiteral.class, "calibration grammar name string");
            var name = ((QasmTokenKind.StringLiteral) nameToken.kind()).value();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new DefcalGrammar(name, keyword.span().merge(semicolon.span()));
        }

        private QuantumDeclaration parseQuantumDeclaration() {
            var type = parseQubitType();
            var name = expectIdentifier("qubit name");
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new QuantumDeclaration(type, name, type.span().merge(semicolon.span()));
        }

        private ClassicalDeclaration parseClassicalDeclaration() {
            var type = parseClassicalType();
            var name = expectIdentifier("variable name");
            var initializer = Optional.<Expression>empty();
            if (match(QasmTokenKind.Equal.class)) {
                initializer = Optional.of(parseDeclarationExpression());
            }
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ClassicalDeclaration(type, name, initializer, type.span().merge(semicolon.span()));
        }

        private ConstDeclaration parseConstDeclaration() {
            var constToken = expect(QasmTokenKind.Const.class, "'const'");
            var type = parseScalarType();
            var name = expectIdentifier("constant name");
            expect(QasmTokenKind.Equal.class, "'='");
            var initializer = parseDeclarationExpression();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ConstDeclaration(type, name, initializer, constToken.span().merge(semicolon.span()));
        }

        private IoDeclaration parseIoDeclaration() {
            var directionToken = current;
            var direction = switch (current.kind()) {
                case QasmTokenKind.Input _ -> {
                    advance();
                    yield IoDirection.INPUT;
                }
                case QasmTokenKind.Output _ -> {
                    advance();
                    yield IoDirection.OUTPUT;
                }
                default -> throw new QasmParserException("Expected 'input' or 'output', found " + describe(current), current);
            };
            var type = parseClassicalType();
            var name = expectIdentifier("I/O variable name");
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new IoDeclaration(direction, type, name, directionToken.span().merge(semicolon.span()));
        }

        private AliasDeclaration parseAliasDeclaration() {
            var letToken = expect(QasmTokenKind.Let.class, "'let'");
            var name = expectIdentifier("alias name");
            expect(QasmTokenKind.Equal.class, "'='");
            var values = new ArrayList<Expression>();
            values.add(parseExpression());
            while (match(QasmTokenKind.PlusPlus.class)) {
                values.add(parseExpression());
            }
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new AliasDeclaration(name, List.copyOf(values), letToken.span().merge(semicolon.span()));
        }

        private GateDeclaration parseGateDeclaration() {
            var gateToken = expect(QasmTokenKind.Gate.class, "'gate'");
            var name = expectIdentifier("gate name");
            var params = parseOptionalIdentifierParamNames();
            var qubits = parseIdentifierList();
            var body = parseBlock();
            return new GateDeclaration(name, params, qubits, body, gateToken.span().merge(body.span()));
        }

        private DefDeclaration parseDefDeclaration() {
            var defToken = expect(QasmTokenKind.Def.class, "'def'");
            var name = expectIdentifier("subroutine name");
            expect(QasmTokenKind.LParen.class, "'('");
            var parameters = parseArgumentDefinitionList();
            expect(QasmTokenKind.RParen.class, "')'");
            var returnType = parseOptionalReturnSignature();
            var body = parseBlock();
            return new DefDeclaration(name, parameters, returnType, body, defToken.span().merge(body.span()));
        }

        private ExternDeclaration parseExternDeclaration() {
            var externToken = expect(QasmTokenKind.Extern.class, "'extern'");
            var name = expectIdentifier("extern function name");
            expect(QasmTokenKind.LParen.class, "'('");
            var parameters = parseExternArgumentList();
            expect(QasmTokenKind.RParen.class, "')'");
            var returnType = parseOptionalReturnSignature();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ExternDeclaration(name, parameters, returnType, externToken.span().merge(semicolon.span()));
        }

        private CalStatement parseCalStatement() {
            var calToken = expect(QasmTokenKind.Cal.class, "'cal'");
            expect(QasmTokenKind.LBrace.class, "'{'");
            var body = Optional.<String>empty();
            if (current.kind() instanceof QasmTokenKind.CalibrationBlock(var content)) {
                body = Optional.of(content);
                advance();
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new CalStatement(body, calToken.span().merge(rbrace.span()));
        }

        private DefcalStatement parseDefcalStatement() {
            var defcalToken = expect(QasmTokenKind.Defcal.class, "'defcal'");
            var target = parseDefcalTarget();
            var arguments = List.<DefcalArgument>of();
            if (match(QasmTokenKind.LParen.class)) {
                if (!(current.kind() instanceof QasmTokenKind.RParen)) {
                    arguments = parseDefcalArgumentDefinitionList();
                }
                expect(QasmTokenKind.RParen.class, "')'");
            }
            var operands = parseDefcalOperandList();
            var returnType = parseOptionalReturnSignature();
            expect(QasmTokenKind.LBrace.class, "'{'");
            var body = Optional.<String>empty();
            if (current.kind() instanceof QasmTokenKind.CalibrationBlock(var content)) {
                body = Optional.of(content);
                advance();
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new DefcalStatement(target, arguments, operands, returnType, body, defcalToken.span().merge(rbrace.span()));
        }

        private Statement parseModifiedGateOrGphaseCall() {
            var modifiers = new ArrayList<GateModifier>();
            while (isGateModifierStart(current.kind())) {
                modifiers.add(parseGateModifier());
            }
            var modifierList = List.copyOf(modifiers);
            if (current.kind() instanceof QasmTokenKind.Gphase) {
                return parseGphaseCall(modifierList);
            }
            return parseGateCallStatement(modifierList);
        }

        private GateModifier parseGateModifier() {
            var start = current;
            return switch (current.kind()) {
                case QasmTokenKind.Inv _ -> {
                    advance();
                    var at = expect(QasmTokenKind.At.class, "'@'");
                    yield new GateModifier.Inv(start.span().merge(at.span()));
                }
                case QasmTokenKind.Pow _ -> {
                    advance();
                    expect(QasmTokenKind.LParen.class, "'('");
                    var exponent = parseExpression();
                    expect(QasmTokenKind.RParen.class, "')'");
                    var at = expect(QasmTokenKind.At.class, "'@'");
                    yield new GateModifier.Pow(exponent, start.span().merge(at.span()));
                }
                case QasmTokenKind.Ctrl _, QasmTokenKind.Negctrl _ -> {
                    var isNeg = current.kind() instanceof QasmTokenKind.Negctrl;
                    advance();
                    var count = Optional.<Expression>empty();
                    if (match(QasmTokenKind.LParen.class)) {
                        count = Optional.of(parseExpression());
                        expect(QasmTokenKind.RParen.class, "')'");
                    }
                    var at = expect(QasmTokenKind.At.class, "'@'");
                    var fullSpan = start.span().merge(at.span());
                    yield isNeg
                            ? new GateModifier.Negctrl(count, fullSpan)
                            : new GateModifier.Ctrl(count, fullSpan);
                }
                default -> throw new QasmParserException("Expected gate modifier, found " + describe(current), current);
            };
        }

        private GateCall parseGateCallStatement(List<GateModifier> modifiers) {
            var nameToken = expect(QasmTokenKind.Identifier.class, "gate name");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();
            var startSpan = modifiers.isEmpty() ? nameToken.span() : modifiers.getFirst().span();
            var arguments = parseOptionalParenExpressionList();
            var duration = parseOptionalDesignator();
            var operands = parseGateOperandList();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new GateCall(modifiers, name, arguments, duration, operands, startSpan.merge(semicolon.span()));
        }

        private GphaseCall parseGphaseCall(List<GateModifier> modifiers) {
            var gphaseToken = expect(QasmTokenKind.Gphase.class, "'gphase'");
            var startSpan = modifiers.isEmpty() ? gphaseToken.span() : modifiers.getFirst().span();
            var arguments = parseOptionalParenExpressionList();
            var duration = parseOptionalDesignator();
            var operands = isGateOperandStart(current.kind()) ? parseGateOperandList() : List.<GateOperand>of();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new GphaseCall(modifiers, arguments, duration, operands, startSpan.merge(semicolon.span()));
        }

        private Reset parseReset() {
            var resetToken = expect(QasmTokenKind.Reset.class, "'reset'");
            var operand = parseGateOperand();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Reset(operand, resetToken.span().merge(semicolon.span()));
        }

        private Barrier parseBarrier() {
            var barrierToken = expect(QasmTokenKind.Barrier.class, "'barrier'");
            var operands = isGateOperandStart(current.kind()) ? parseGateOperandList() : List.<GateOperand>of();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Barrier(operands, barrierToken.span().merge(semicolon.span()));
        }

        private Delay parseDelay() {
            var delayToken = expect(QasmTokenKind.Delay.class, "'delay'");
            var duration = parseDesignator("delay duration");
            var operands = isGateOperandStart(current.kind()) ? parseGateOperandList() : List.<GateOperand>of();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Delay(duration, operands, delayToken.span().merge(semicolon.span()));
        }

        private Nop parseNop() {
            var nopToken = expect(QasmTokenKind.Nop.class, "'nop'");
            var operands = isGateOperandStart(current.kind()) ? parseGateOperandList() : List.<GateOperand>of();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Nop(operands, nopToken.span().merge(semicolon.span()));
        }

        private BoxStatement parseBoxStatement() {
            var boxToken = expect(QasmTokenKind.Box.class, "'box'");
            var duration = parseOptionalDesignator();
            var body = parseBlock();
            return new BoxStatement(duration, body, boxToken.span().merge(body.span()));
        }

        private IfStatement parseIfStatement() {
            var ifToken = expect(QasmTokenKind.If.class, "'if'");
            expect(QasmTokenKind.LParen.class, "'('");
            var condition = parseExpression();
            expect(QasmTokenKind.RParen.class, "')'");
            var thenBranch = parseStatementOrScope();
            var elseBranch = Optional.<Statement>empty();
            var endSpan = thenBranch.span();
            if (match(QasmTokenKind.Else.class)) {
                var branch = parseStatementOrScope();
                elseBranch = Optional.of(branch);
                endSpan = branch.span();
            }
            return new IfStatement(condition, thenBranch, elseBranch, ifToken.span().merge(endSpan));
        }

        private ForStatement parseForStatement() {
            var forToken = expect(QasmTokenKind.For.class, "'for'");
            var variableType = parseScalarType();
            var variableName = expectIdentifier("loop variable name");
            expect(QasmTokenKind.In.class, "'in'");
            var iterable = parseForIterable();
            var body = parseStatementOrScope();
            return new ForStatement(variableType, variableName, iterable, body, forToken.span().merge(body.span()));
        }

        private ForIterable parseForIterable() {
            if (current.kind() instanceof QasmTokenKind.LBrace) {
                var set = parseSetExpression();
                return new ForIterable.Set(set.elements(), set.span());
            }
            if (current.kind() instanceof QasmTokenKind.LBracket) {
                var lbracket = expect(QasmTokenKind.LBracket.class, "'['");
                var range = parseRangeExpression();
                var rbracket = expect(QasmTokenKind.RBracket.class, "']'");
                return new ForIterable.Range(range, lbracket.span().merge(rbracket.span()));
            }
            var expr = parseExpression();
            return new ForIterable.Expr(expr, expr.span());
        }

        private WhileStatement parseWhileStatement() {
            var whileToken = expect(QasmTokenKind.While.class, "'while'");
            expect(QasmTokenKind.LParen.class, "'('");
            var condition = parseExpression();
            expect(QasmTokenKind.RParen.class, "')'");
            var body = parseStatementOrScope();
            return new WhileStatement(condition, body, whileToken.span().merge(body.span()));
        }

        private SwitchStatement parseSwitchStatement() {
            var switchToken = expect(QasmTokenKind.Switch.class, "'switch'");
            expect(QasmTokenKind.LParen.class, "'('");
            var target = parseExpression();
            expect(QasmTokenKind.RParen.class, "')'");
            expect(QasmTokenKind.LBrace.class, "'{'");
            var cases = new ArrayList<SwitchCase>();
            while (!(current.kind() instanceof QasmTokenKind.RBrace)) {
                if (current.kind() instanceof QasmTokenKind.Eof) {
                    throw new QasmParserException("Expected '}' to close switch statement", current);
                }
                cases.add(parseSwitchCase());
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new SwitchStatement(target, List.copyOf(cases), switchToken.span().merge(rbrace.span()));
        }

        private SwitchCase parseSwitchCase() {
            return switch (current.kind()) {
                case QasmTokenKind.Case _ -> {
                    var caseToken = current;
                    advance();
                    var values = parseExpressionList();
                    var body = parseBlock();
                    yield new SwitchCase.Case(values, body, caseToken.span().merge(body.span()));
                }
                case QasmTokenKind.Default _ -> {
                    var defaultToken = current;
                    advance();
                    var body = parseBlock();
                    yield new SwitchCase.Default(body, defaultToken.span().merge(body.span()));
                }
                default -> throw new QasmParserException("Expected 'case' or 'default', found " + describe(current), current);
            };
        }

        private BreakStatement parseBreakStatement() {
            var token = expect(QasmTokenKind.Break.class, "'break'");
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new BreakStatement(token.span().merge(semicolon.span()));
        }

        private ContinueStatement parseContinueStatement() {
            var token = expect(QasmTokenKind.Continue.class, "'continue'");
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ContinueStatement(token.span().merge(semicolon.span()));
        }

        private EndStatement parseEndStatement() {
            var token = expect(QasmTokenKind.End.class, "'end'");
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new EndStatement(token.span().merge(semicolon.span()));
        }

        private ReturnStatement parseReturnStatement() {
            var token = expect(QasmTokenKind.Return.class, "'return'");
            var value = Optional.<Expression>empty();
            if (!(current.kind() instanceof QasmTokenKind.Semicolon)) {
                value = Optional.of(parseValueExpression());
            }
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ReturnStatement(value, token.span().merge(semicolon.span()));
        }

        private ExpressionStatement parseMeasureStatement() {
            var measureExpr = parseMeasureExpression();
            if (current.kind() instanceof QasmTokenKind.Arrow) {
                throw new QasmParserException(
                        "Expected ';', found '->' (use 'target = measure operand;' in OpenQASM 3.0)",
                        current
                );
            }
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ExpressionStatement(measureExpr, measureExpr.span().merge(semicolon.span()));
        }

        private Assignment parseAssignmentStatement() {
            var target = parseIndexedIdentifier();
            var op = expectAssignmentOperator();
            var value = parseValueExpression();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new Assignment(target, op, value, target.span().merge(semicolon.span()));
        }

        private ExpressionStatement parseExpressionStatement() {
            var expr = parseExpression();
            var semicolon = expect(QasmTokenKind.Semicolon.class, "';'");
            return new ExpressionStatement(expr, expr.span().merge(semicolon.span()));
        }

        private Expression parseDeclarationExpression() {
            if (current.kind() instanceof QasmTokenKind.LBrace) {
                return parseArrayLiteral();
            }
            return parseValueExpression();
        }

        private Expression parseValueExpression() {
            if (current.kind() instanceof QasmTokenKind.Measure) {
                return parseMeasureExpression();
            }
            if (isQuantumCallStart()) {
                return parseQuantumCallExpression();
            }
            return parseExpression();
        }

        private boolean isQuantumCallStart() {
            if (!(current.kind() instanceof QasmTokenKind.Identifier)) {
                return false;
            }
            var pos = 1;
            if (peek(pos).kind() instanceof QasmTokenKind.LParen) {
                pos = skipBalanced(pos, QasmTokenKind.LParen.class, QasmTokenKind.RParen.class);
            }
            return isGateOperandStart(peek(pos).kind());
        }

        private Expression.Measure parseMeasureExpression() {
            var measureToken = expect(QasmTokenKind.Measure.class, "'measure'");
            var operand = parseGateOperand();
            return new Expression.Measure(operand, measureToken.span().merge(operand.span()));
        }

        private Expression.QuantumCall parseQuantumCallExpression() {
            var nameToken = expect(QasmTokenKind.Identifier.class, "gate name");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();
            var args = parseOptionalParenExpressionList();
            var operands = parseGateOperandList();
            return new Expression.QuantumCall(name, args, operands, nameToken.span().merge(operands.getLast().span()));
        }

        private Expression.ArrayLiteral parseArrayLiteral() {
            var lbrace = expect(QasmTokenKind.LBrace.class, "'{'");
            var elements = new ArrayList<Expression>();
            if (!(current.kind() instanceof QasmTokenKind.RBrace)) {
                elements.add(parseArrayLiteralElement());
                while (match(QasmTokenKind.Comma.class)) {
                    if (current.kind() instanceof QasmTokenKind.RBrace) {
                        break;
                    }
                    elements.add(parseArrayLiteralElement());
                }
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new Expression.ArrayLiteral(List.copyOf(elements), lbrace.span().merge(rbrace.span()));
        }

        private Expression parseArrayLiteralElement() {
            if (current.kind() instanceof QasmTokenKind.LBrace) {
                return parseArrayLiteral();
            }
            return parseExpression();
        }

        private Type parseClassicalType() {
            if (current.kind() instanceof QasmTokenKind.Array) {
                return parseArrayType();
            }
            return parseScalarType();
        }

        private ScalarType parseScalarType() {
            var start = current;
            return switch (current.kind()) {
                case QasmTokenKind.Bit _ -> {
                    advance();
                    var size = parseOptionalDesignator();
                    yield new ScalarType.Bit(size, mergeEnd(start.span(), size));
                }
                case QasmTokenKind.Int _ -> {
                    advance();
                    var size = parseOptionalDesignator();
                    yield new ScalarType.Int(size, mergeEnd(start.span(), size));
                }
                case QasmTokenKind.Uint _ -> {
                    advance();
                    var size = parseOptionalDesignator();
                    yield new ScalarType.Uint(size, mergeEnd(start.span(), size));
                }
                case QasmTokenKind.Float _ -> {
                    advance();
                    var size = parseOptionalDesignator();
                    yield new ScalarType.Float(size, mergeEnd(start.span(), size));
                }
                case QasmTokenKind.Angle _ -> {
                    advance();
                    var size = parseOptionalDesignator();
                    yield new ScalarType.Angle(size, mergeEnd(start.span(), size));
                }
                case QasmTokenKind.Bool _ -> {
                    advance();
                    yield new ScalarType.Bool(start.span());
                }
                case QasmTokenKind.Duration _ -> {
                    advance();
                    yield new ScalarType.Duration(start.span());
                }
                case QasmTokenKind.Stretch _ -> {
                    advance();
                    yield new ScalarType.Stretch(start.span());
                }
                case QasmTokenKind.Complex _ -> {
                    advance();
                    var baseType = Optional.<ScalarType>empty();
                    var endSpan = start.span();
                    if (match(QasmTokenKind.LBracket.class)) {
                        baseType = Optional.of(parseScalarType());
                        endSpan = expect(QasmTokenKind.RBracket.class, "']'").span();
                    }
                    yield new ScalarType.Complex(baseType, start.span().merge(endSpan));
                }
                default -> throw new QasmParserException("Expected scalar type, found " + describe(current), current);
            };
        }

        private SourceSpan mergeEnd(SourceSpan start, Optional<Expression> maybeDesignator) {
            if (maybeDesignator.isEmpty()) {
                return start;
            }
            var lastRBracket = buffer.get(index - 1).span();
            return start.merge(lastRBracket);
        }

        private QubitType parseQubitType() {
            var qubitToken = expect(QasmTokenKind.Qubit.class, "'qubit'");
            var size = parseOptionalDesignator();
            return new QubitType(size, mergeEnd(qubitToken.span(), size));
        }

        private ArrayType parseArrayType() {
            var arrayToken = expect(QasmTokenKind.Array.class, "'array'");
            expect(QasmTokenKind.LBracket.class, "'['");
            var elementType = parseScalarType();
            expect(QasmTokenKind.Comma.class, "','");
            var dimensions = parseExpressionList();
            var rbracket = expect(QasmTokenKind.RBracket.class, "']'");
            return new ArrayType(elementType, dimensions, arrayToken.span().merge(rbracket.span()));
        }

        private ArrayReferenceType parseArrayReferenceType() {
            var start = current;
            var mutability = switch (current.kind()) {
                case QasmTokenKind.Readonly _ -> {
                    advance();
                    yield ArrayMutability.READONLY;
                }
                case QasmTokenKind.Mutable _ -> {
                    advance();
                    yield ArrayMutability.MUTABLE;
                }
                default -> throw new QasmParserException("Expected 'readonly' or 'mutable', found " + describe(current), current);
            };
            expect(QasmTokenKind.Array.class, "'array'");
            expect(QasmTokenKind.LBracket.class, "'['");
            var elementType = parseScalarType();
            expect(QasmTokenKind.Comma.class, "','");
            ArrayRefDimensions dimensions;
            if (current.kind() instanceof QasmTokenKind.Dim) {
                var dimToken = current;
                advance();
                expect(QasmTokenKind.Equal.class, "'='");
                var count = parseExpression();
                dimensions = new ArrayRefDimensions.Dim(count, dimToken.span().merge(count.span()));
            } else {
                var exprs = parseExpressionList();
                var dimSpan = exprs.getFirst().span().merge(exprs.getLast().span());
                dimensions = new ArrayRefDimensions.Explicit(exprs, dimSpan);
            }
            var rbracket = expect(QasmTokenKind.RBracket.class, "']'");
            return new ArrayReferenceType(mutability, elementType, dimensions, start.span().merge(rbracket.span()));
        }

        private Optional<Expression> parseOptionalDesignator() {
            if (!(current.kind() instanceof QasmTokenKind.LBracket)) {
                return Optional.empty();
            }
            return Optional.of(parseDesignator("size designator"));
        }

        private Expression parseDesignator(String description) {
            expect(QasmTokenKind.LBracket.class, "'[' for " + description);
            var expr = parseExpression();
            expect(QasmTokenKind.RBracket.class, "']'");
            return expr;
        }

        private Optional<ScalarType> parseOptionalReturnSignature() {
            if (!match(QasmTokenKind.Arrow.class)) {
                return Optional.empty();
            }
            return Optional.of(parseScalarType());
        }

        private List<Parameter> parseArgumentDefinitionList() {
            if (current.kind() instanceof QasmTokenKind.RParen) {
                return List.of();
            }
            var params = new ArrayList<Parameter>();
            params.add(parseArgumentDefinition());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.RParen) {
                    break;
                }
                params.add(parseArgumentDefinition());
            }
            return List.copyOf(params);
        }

        private Parameter parseArgumentDefinition() {
            var type = parseArgumentType();
            var nameToken = expect(QasmTokenKind.Identifier.class, "parameter name");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();
            return new Parameter(type, name, type.span().merge(nameToken.span()));
        }

        private Type parseArgumentType() {
            return switch (current.kind()) {
                case QasmTokenKind.Qubit _ -> parseQubitType();
                case QasmTokenKind.Readonly _, QasmTokenKind.Mutable _ -> parseArrayReferenceType();
                default -> parseScalarType();
            };
        }

        private List<Type> parseExternArgumentList() {
            if (current.kind() instanceof QasmTokenKind.RParen) {
                return List.of();
            }
            var types = new ArrayList<Type>();
            types.add(parseExternArgument());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.RParen) {
                    break;
                }
                types.add(parseExternArgument());
            }
            return List.copyOf(types);
        }

        private Type parseExternArgument() {
            return switch (current.kind()) {
                case QasmTokenKind.Readonly _, QasmTokenKind.Mutable _ -> parseArrayReferenceType();
                default -> parseScalarType();
            };
        }

        private DefcalTarget parseDefcalTarget() {
            var token = current;
            return switch (current.kind()) {
                case QasmTokenKind.Measure _ -> {
                    advance();
                    yield new DefcalTarget.Measure(token.span());
                }
                case QasmTokenKind.Reset _ -> {
                    advance();
                    yield new DefcalTarget.Reset(token.span());
                }
                case QasmTokenKind.Delay _ -> {
                    advance();
                    yield new DefcalTarget.Delay(token.span());
                }
                case QasmTokenKind.Identifier(var name) -> {
                    advance();
                    yield new DefcalTarget.Gate(name, token.span());
                }
                default -> throw new QasmParserException("Expected defcal target, found " + describe(current), current);
            };
        }

        private List<DefcalArgument> parseDefcalArgumentDefinitionList() {
            var args = new ArrayList<DefcalArgument>();
            args.add(parseDefcalArgumentDefinition());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.RParen) {
                    break;
                }
                args.add(parseDefcalArgumentDefinition());
            }
            return List.copyOf(args);
        }

        private DefcalArgument parseDefcalArgumentDefinition() {
            if (current.kind() instanceof QasmTokenKind.Qubit
                    || current.kind() instanceof QasmTokenKind.Readonly
                    || current.kind() instanceof QasmTokenKind.Mutable) {
                var param = parseArgumentDefinition();
                return new DefcalArgument.Param(param, param.span());
            }
            if (isScalarTypeStart(current.kind())) {
                var saved = mark();
                parseScalarType();
                if (current.kind() instanceof QasmTokenKind.Identifier) {
                    restore(saved);
                    var param = parseArgumentDefinition();
                    return new DefcalArgument.Param(param, param.span());
                }
                restore(saved);
            }
            var expr = parseExpression();
            return new DefcalArgument.Expr(expr, expr.span());
        }

        private List<DefcalOperand> parseDefcalOperandList() {
            var operands = new ArrayList<DefcalOperand>();
            operands.add(parseDefcalOperand());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.Arrow || current.kind() instanceof QasmTokenKind.LBrace) {
                    break;
                }
                operands.add(parseDefcalOperand());
            }
            return List.copyOf(operands);
        }

        private DefcalOperand parseDefcalOperand() {
            var token = current;
            return switch (current.kind()) {
                case QasmTokenKind.HardwareQubit(var value) -> {
                    advance();
                    yield new DefcalOperand.HardwareQubit(value, token.span());
                }
                case QasmTokenKind.Identifier(var name) -> {
                    advance();
                    yield new DefcalOperand.Identifier(name, token.span());
                }
                default -> throw new QasmParserException("Expected defcal operand, found " + describe(current), current);
            };
        }

        private IndexedIdentifier parseIndexedIdentifier() {
            var nameToken = expect(QasmTokenKind.Identifier.class, "identifier");
            var name = ((QasmTokenKind.Identifier) nameToken.kind()).name();
            var indices = new ArrayList<IndexOperator>();
            var endSpan = nameToken.span();
            while (current.kind() instanceof QasmTokenKind.LBracket) {
                var op = parseIndexOperator();
                indices.add(op);
                endSpan = op.span();
            }
            return new IndexedIdentifier(name, List.copyOf(indices), nameToken.span().merge(endSpan));
        }

        private IndexOperator parseIndexOperator() {
            var lbracket = expect(QasmTokenKind.LBracket.class, "'['");
            if (current.kind() instanceof QasmTokenKind.LBrace) {
                var set = parseSetExpression();
                var rbracket = expect(QasmTokenKind.RBracket.class, "']'");
                return new IndexOperator.Set(set.elements(), lbracket.span().merge(rbracket.span()));
            }
            var items = new ArrayList<IndexElement>();
            items.add(parseIndexElement());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.RBracket) {
                    break;
                }
                items.add(parseIndexElement());
            }
            var rbracket = expect(QasmTokenKind.RBracket.class, "']'");
            return new IndexOperator.Items(List.copyOf(items), lbracket.span().merge(rbracket.span()));
        }

        private IndexElement parseIndexElement() {
            if (current.kind() instanceof QasmTokenKind.Colon) {
                var colonToken = current;
                advance();
                var range = finishRangeExpression(Optional.empty(), colonToken.span(), colonToken.span());
                return new IndexElement.Range(range, range.span());
            }
            var first = parseExpression();
            if (current.kind() instanceof QasmTokenKind.Colon) {
                var colonToken = current;
                advance();
                var range = finishRangeExpression(Optional.of(first), first.span(), colonToken.span());
                return new IndexElement.Range(range, range.span());
            }
            return new IndexElement.Expr(first, first.span());
        }

        private RangeExpression parseRangeExpression() {
            if (current.kind() instanceof QasmTokenKind.Colon) {
                var colonToken = current;
                advance();
                return finishRangeExpression(Optional.empty(), colonToken.span(), colonToken.span());
            }
            var start = parseExpression();
            var colonToken = expect(QasmTokenKind.Colon.class, "':'");
            return finishRangeExpression(Optional.of(start), start.span(), colonToken.span());
        }

        private RangeExpression finishRangeExpression(
                Optional<Expression> start,
                SourceSpan startSpan,
                SourceSpan firstColonSpan
        ) {
            var second = Optional.<Expression>empty();
            var endSpan = firstColonSpan;
            if (!isRangeTerminator(current.kind()) && !(current.kind() instanceof QasmTokenKind.Colon)) {
                var expr = parseExpression();
                second = Optional.of(expr);
                endSpan = expr.span();
            }
            if (match(QasmTokenKind.Colon.class)) {
                var secondColonSpan = buffer.get(index - 1).span();
                var third = Optional.<Expression>empty();
                endSpan = secondColonSpan;
                if (!isRangeTerminator(current.kind())) {
                    var expr = parseExpression();
                    third = Optional.of(expr);
                    endSpan = expr.span();
                }
                return new RangeExpression(start, second, third, startSpan.merge(endSpan));
            }
            return new RangeExpression(start, Optional.empty(), second, startSpan.merge(endSpan));
        }

        private static boolean isRangeTerminator(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.Comma || kind instanceof QasmTokenKind.RBracket;
        }

        private IndexOperator.Set parseSetExpression() {
            var lbrace = expect(QasmTokenKind.LBrace.class, "'{'");
            var elements = new ArrayList<Expression>();
            elements.add(parseExpression());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.RBrace) {
                    break;
                }
                elements.add(parseExpression());
            }
            var rbrace = expect(QasmTokenKind.RBrace.class, "'}'");
            return new IndexOperator.Set(List.copyOf(elements), lbrace.span().merge(rbrace.span()));
        }

        private List<GateOperand> parseGateOperandList() {
            var operands = new ArrayList<GateOperand>();
            operands.add(parseGateOperand());
            while (match(QasmTokenKind.Comma.class)) {
                if (current.kind() instanceof QasmTokenKind.Semicolon || current.kind() instanceof QasmTokenKind.Arrow) {
                    break;
                }
                operands.add(parseGateOperand());
            }
            return List.copyOf(operands);
        }

        private GateOperand parseGateOperand() {
            if (current.kind() instanceof QasmTokenKind.HardwareQubit(var value)) {
                var token = current;
                advance();
                return new GateOperand.HardwareQubit(value, token.span());
            }
            if (current.kind() instanceof QasmTokenKind.Identifier) {
                var identifier = parseIndexedIdentifier();
                return new GateOperand.Indexed(identifier, identifier.span());
            }
            throw new QasmParserException("Expected gate operand, found " + describe(current), current);
        }

        private List<String> parseOptionalIdentifierParamNames() {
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
                if (current.kind() instanceof QasmTokenKind.RParen || current.kind() instanceof QasmTokenKind.LBrace) {
                    break;
                }
                ids.add(expectIdentifier("identifier"));
            }
            return List.copyOf(ids);
        }

        private List<Expression> parseOptionalParenExpressionList() {
            if (!match(QasmTokenKind.LParen.class)) {
                return List.of();
            }
            if (match(QasmTokenKind.RParen.class)) {
                return List.of();
            }
            var exprs = parseExpressionList();
            expect(QasmTokenKind.RParen.class, "')'");
            return exprs;
        }

        private List<Expression> parseExpressionList() {
            var exprs = new ArrayList<Expression>();
            exprs.add(parseExpression());
            while (match(QasmTokenKind.Comma.class)) {
                if (isExpressionListTerminator(current.kind())) {
                    break;
                }
                exprs.add(parseExpression());
            }
            return List.copyOf(exprs);
        }

        private static boolean isExpressionListTerminator(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.RParen
                    || kind instanceof QasmTokenKind.RBracket
                    || kind instanceof QasmTokenKind.LBrace;
        }

        private Expression parseExpression() {
            return parseLogicalOr();
        }

        private Expression parseLogicalOr() {
            var expr = parseLogicalAnd();
            while (match(QasmTokenKind.PipePipe.class)) {
                var right = parseLogicalAnd();
                expr = new Expression.Binary(BinaryOperation.LOGICAL_OR, expr, right, expr.span().merge(right.span()));
            }
            return expr;
        }

        private Expression parseLogicalAnd() {
            var expr = parseBitwiseOr();
            while (match(QasmTokenKind.AmpAmp.class)) {
                var right = parseBitwiseOr();
                expr = new Expression.Binary(BinaryOperation.LOGICAL_AND, expr, right, expr.span().merge(right.span()));
            }
            return expr;
        }

        private Expression parseBitwiseOr() {
            var expr = parseBitwiseXor();
            while (match(QasmTokenKind.Pipe.class)) {
                var right = parseBitwiseXor();
                expr = new Expression.Binary(BinaryOperation.BIT_OR, expr, right, expr.span().merge(right.span()));
            }
            return expr;
        }

        private Expression parseBitwiseXor() {
            var expr = parseBitwiseAnd();
            while (match(QasmTokenKind.Caret.class)) {
                var right = parseBitwiseAnd();
                expr = new Expression.Binary(BinaryOperation.BIT_XOR, expr, right, expr.span().merge(right.span()));
            }
            return expr;
        }

        private Expression parseBitwiseAnd() {
            var expr = parseEquality();
            while (match(QasmTokenKind.Amp.class)) {
                var right = parseEquality();
                expr = new Expression.Binary(BinaryOperation.BIT_AND, expr, right, expr.span().merge(right.span()));
            }
            return expr;
        }

        private Expression parseEquality() {
            var expr = parseComparison();
            while (true) {
                if (match(QasmTokenKind.EqualEqual.class)) {
                    var right = parseComparison();
                    expr = new Expression.Binary(BinaryOperation.EQ, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.BangEqual.class)) {
                    var right = parseComparison();
                    expr = new Expression.Binary(BinaryOperation.NEQ, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
        }

        private Expression parseComparison() {
            var expr = parseBitshift();
            while (true) {
                if (match(QasmTokenKind.Less.class)) {
                    var right = parseBitshift();
                    expr = new Expression.Binary(BinaryOperation.LT, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.LessEqual.class)) {
                    var right = parseBitshift();
                    expr = new Expression.Binary(BinaryOperation.LE, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.Greater.class)) {
                    var right = parseBitshift();
                    expr = new Expression.Binary(BinaryOperation.GT, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.GreaterEqual.class)) {
                    var right = parseBitshift();
                    expr = new Expression.Binary(BinaryOperation.GE, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
        }

        private Expression parseBitshift() {
            var expr = parseAdditive();
            while (true) {
                if (match(QasmTokenKind.ShiftLeft.class)) {
                    var right = parseAdditive();
                    expr = new Expression.Binary(BinaryOperation.SHL, expr, right, expr.span().merge(right.span()));
                } else if (match(QasmTokenKind.ShiftRight.class)) {
                    var right = parseAdditive();
                    expr = new Expression.Binary(BinaryOperation.SHR, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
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
                } else if (match(QasmTokenKind.Percent.class)) {
                    var right = parseUnary();
                    expr = new Expression.Binary(BinaryOperation.MOD, expr, right, expr.span().merge(right.span()));
                } else {
                    return expr;
                }
            }
        }

        private Expression parseUnary() {
            var op = switch (current.kind()) {
                case QasmTokenKind.Tilde _ -> UnaryOperation.BIT_NOT;
                case QasmTokenKind.Bang _ -> UnaryOperation.LOGICAL_NOT;
                case QasmTokenKind.Minus _ -> UnaryOperation.NEGATE;
                case QasmTokenKind.Plus _ -> UnaryOperation.PLUS;
                default -> null;
            };
            if (op != null) {
                var opSpan = current.span();
                advance();
                var operand = parseUnary();
                return new Expression.Unary(op, operand, opSpan.merge(operand.span()));
            }
            return parsePower();
        }

        private Expression parsePower() {
            var base = parsePostfix();
            if (match(QasmTokenKind.StarStar.class)) {
                var exponent = parseUnary();
                return new Expression.Binary(BinaryOperation.POW, base, exponent, base.span().merge(exponent.span()));
            }
            return base;
        }

        private Expression parsePostfix() {
            var expr = parsePrimary();
            while (current.kind() instanceof QasmTokenKind.LBracket) {
                var indexOp = parseIndexOperator();
                expr = new Expression.Index(expr, indexOp, expr.span().merge(indexOp.span()));
            }
            return expr;
        }

        private Expression parsePrimary() {
            return switch (current.kind()) {
                case QasmTokenKind.IntLiteral(var value, var base) -> {
                    var token = current;
                    advance();
                    yield new Expression.IntLiteral(new BigInteger(value, base.radix()), token.span());
                }
                case QasmTokenKind.FloatLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.FloatLiteral(parseDouble(value, token, "Float"), token.span());
                }
                case QasmTokenKind.ImaginaryLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.ImaginaryLiteral(parseDouble(value, token, "Imaginary"), token.span());
                }
                case QasmTokenKind.BooleanLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.BooleanLiteral(value, token.span());
                }
                case QasmTokenKind.BitstringLiteral(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.BitstringLiteral(value, token.span());
                }
                case QasmTokenKind.TimingLiteral(var value, var unit) -> {
                    var token = current;
                    advance();
                    yield new Expression.TimingLiteral(parseDouble(value, token, "Timing"), unit, token.span());
                }
                case QasmTokenKind.HardwareQubit(var value) -> {
                    var token = current;
                    advance();
                    yield new Expression.HardwareQubit(value, token.span());
                }
                case QasmTokenKind.Identifier(var name) -> {
                    var token = current;
                    advance();
                    if (current.kind() instanceof QasmTokenKind.LParen) {
                        var args = parseOptionalParenExpressionList();
                        var endSpan = buffer.get(index - 1).span();
                        yield new Expression.FunctionCall(name, args, token.span().merge(endSpan));
                    }
                    yield new Expression.Identifier(name, token.span());
                }
                case QasmTokenKind.DurationOf _ -> {
                    var token = current;
                    advance();
                    expect(QasmTokenKind.LParen.class, "'('");
                    var body = parseBlock();
                    var rparen = expect(QasmTokenKind.RParen.class, "')'");
                    yield new Expression.DurationOf(body, token.span().merge(rparen.span()));
                }
                case QasmTokenKind.LParen _ -> {
                    advance();
                    var expr = parseExpression();
                    expect(QasmTokenKind.RParen.class, "')'");
                    yield expr;
                }
                default -> {
                    if (isClassicalTypeStart(current.kind())) {
                        var targetType = parseClassicalType();
                        expect(QasmTokenKind.LParen.class, "'('");
                        var operand = parseExpression();
                        var rparen = expect(QasmTokenKind.RParen.class, "')'");
                        yield new Expression.Cast(targetType, operand, targetType.span().merge(rparen.span()));
                    }
                    throw new QasmParserException("Expected expression, found " + describe(current), current);
                }
            };
        }

        private AssignmentOperator expectAssignmentOperator() {
            var op = switch (current.kind()) {
                case QasmTokenKind.Equal _ -> AssignmentOperator.ASSIGN;
                case QasmTokenKind.PlusEqual _ -> AssignmentOperator.ADD_ASSIGN;
                case QasmTokenKind.MinusEqual _ -> AssignmentOperator.SUB_ASSIGN;
                case QasmTokenKind.StarEqual _ -> AssignmentOperator.MUL_ASSIGN;
                case QasmTokenKind.SlashEqual _ -> AssignmentOperator.DIV_ASSIGN;
                case QasmTokenKind.PercentEqual _ -> AssignmentOperator.MOD_ASSIGN;
                case QasmTokenKind.AmpEqual _ -> AssignmentOperator.BIT_AND_ASSIGN;
                case QasmTokenKind.PipeEqual _ -> AssignmentOperator.BIT_OR_ASSIGN;
                case QasmTokenKind.CaretEqual _ -> AssignmentOperator.BIT_XOR_ASSIGN;
                case QasmTokenKind.ShiftLeftEqual _ -> AssignmentOperator.SHL_ASSIGN;
                case QasmTokenKind.ShiftRightEqual _ -> AssignmentOperator.SHR_ASSIGN;
                case QasmTokenKind.StarStarEqual _ -> AssignmentOperator.POW_ASSIGN;
                default -> throw new QasmParserException("Expected assignment operator, found " + describe(current), current);
            };
            advance();
            return op;
        }

        private static boolean isAssignmentOperator(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.Equal
                    || kind instanceof QasmTokenKind.PlusEqual
                    || kind instanceof QasmTokenKind.MinusEqual
                    || kind instanceof QasmTokenKind.StarEqual
                    || kind instanceof QasmTokenKind.SlashEqual
                    || kind instanceof QasmTokenKind.PercentEqual
                    || kind instanceof QasmTokenKind.AmpEqual
                    || kind instanceof QasmTokenKind.PipeEqual
                    || kind instanceof QasmTokenKind.CaretEqual
                    || kind instanceof QasmTokenKind.ShiftLeftEqual
                    || kind instanceof QasmTokenKind.ShiftRightEqual
                    || kind instanceof QasmTokenKind.StarStarEqual;
        }

        private static boolean isScalarTypeStart(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.Bit
                    || kind instanceof QasmTokenKind.Int
                    || kind instanceof QasmTokenKind.Uint
                    || kind instanceof QasmTokenKind.Float
                    || kind instanceof QasmTokenKind.Angle
                    || kind instanceof QasmTokenKind.Bool
                    || kind instanceof QasmTokenKind.Duration
                    || kind instanceof QasmTokenKind.Stretch
                    || kind instanceof QasmTokenKind.Complex;
        }

        private static boolean isClassicalTypeStart(QasmTokenKind kind) {
            return isScalarTypeStart(kind) || kind instanceof QasmTokenKind.Array;
        }

        private static boolean isGateModifierStart(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.Inv
                    || kind instanceof QasmTokenKind.Pow
                    || kind instanceof QasmTokenKind.Ctrl
                    || kind instanceof QasmTokenKind.Negctrl;
        }

        private static boolean isGateOperandStart(QasmTokenKind kind) {
            return kind instanceof QasmTokenKind.Identifier || kind instanceof QasmTokenKind.HardwareQubit;
        }

        private static boolean isExpressionStart(QasmTokenKind kind) {
            return isClassicalTypeStart(kind)
                    || kind instanceof QasmTokenKind.LParen
                    || kind instanceof QasmTokenKind.Tilde
                    || kind instanceof QasmTokenKind.Bang
                    || kind instanceof QasmTokenKind.Minus
                    || kind instanceof QasmTokenKind.Plus
                    || kind instanceof QasmTokenKind.DurationOf
                    || kind instanceof QasmTokenKind.Identifier
                    || kind instanceof QasmTokenKind.IntLiteral
                    || kind instanceof QasmTokenKind.FloatLiteral
                    || kind instanceof QasmTokenKind.ImaginaryLiteral
                    || kind instanceof QasmTokenKind.BooleanLiteral
                    || kind instanceof QasmTokenKind.BitstringLiteral
                    || kind instanceof QasmTokenKind.TimingLiteral
                    || kind instanceof QasmTokenKind.HardwareQubit;
        }

        private int mark() {
            return index;
        }

        private void restore(int savedIndex) {
            index = savedIndex;
            current = peek(0);
        }

        private QasmToken peek(int ahead) {
            if (ahead < 0) throw new IllegalArgumentException("ahead must be >= 0");
            var target = index + ahead;
            while (buffer.size() <= target) {
                if (!source.hasNext()) {
                    var fallback = buffer.isEmpty() ? new SourceSpan(1, 1, 0, 0) : buffer.getLast().span();
                    return new QasmToken(new QasmTokenKind.Eof(), "", fallback);
                }
                var next = Objects.requireNonNull(source.next(), "token must not be null");
                buffer.add(next);
            }
            return buffer.get(target);
        }

        private int skipBalanced(
                int startAhead,
                Class<? extends QasmTokenKind> openKind,
                Class<? extends QasmTokenKind> closeKind
        ) {
            if (!openKind.isInstance(peek(startAhead).kind())) {
                return startAhead;
            }
            var depth = 1;
            var pos = startAhead + 1;
            while (depth > 0) {
                var kind = peek(pos).kind();
                if (kind instanceof QasmTokenKind.Eof) {
                    return pos;
                }
                if (openKind.isInstance(kind)) {
                    depth++;
                } else if (closeKind.isInstance(kind)) {
                    depth--;
                }
                pos++;
            }
            return pos;
        }

        private int skipIndexOperators(int pos) {
            while (peek(pos).kind() instanceof QasmTokenKind.LBracket) {
                pos = skipBalanced(pos, QasmTokenKind.LBracket.class, QasmTokenKind.RBracket.class);
            }
            return pos;
        }

        private void advance() {
            if (current != null && current.kind() instanceof QasmTokenKind.Eof) {
                return;
            }
            index++;
            current = peek(0);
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

        private double parseDouble(String raw, QasmToken token, String label) {
            var value = Double.parseDouble(raw);
            if (!Double.isFinite(value)) {
                throw new QasmParserException(label + " literal out of range: " + raw, token);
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
