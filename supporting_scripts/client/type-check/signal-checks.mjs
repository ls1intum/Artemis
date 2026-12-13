/**
 * The two Angular signal rules that need type information, run on the TypeScript program of the client type check.
 *
 * They are ports of `@angular-eslint/no-uncalled-signals` and `@angular-eslint/reactive-context-must-read-signal` (angular-eslint
 * 22.8.0) from ESLint's syntax tree to TypeScript's. Running them on the program that the type check builds anyway costs well
 * under a second, while running them in a linter means building that program a second time. Both report what the originals
 * report; signal-checks.spec.mjs holds the cases.
 *
 * A finding is suppressed by a `//` comment on the line above it, with the rule names and a reason:
 *
 *   // signal-checks-disable-next-line @angular-eslint/no-uncalled-signals -- the reason
 *
 * Unlike `eslint-disable-next-line`, the comment has to name the rules before the `--`: one that names none suppresses nothing.
 *
 * `eslint-disable` comments cannot be used: Oxlint does not run these rules and reports such a comment as unused. A
 * `signal-checks-disable-next-line` comment that suppresses nothing is reported, as Oxlint does for its own directives.
 */
import ts from 'typescript';

/** The signal types of `@angular/core`, as `@angular-eslint/eslint-plugin` lists them (utils/signals). */
const KNOWN_SIGNAL_TYPES = new Set(['InputSignal', 'ModelSignal', 'Signal', 'WritableSignal', 'InputSignalWithTransform']);

/**
 * The reactive contexts that must read a signal, and where their tracked function sits: the argument at `args`, or, when that
 * argument is an object literal, its properties named in `optionKeys`.
 */
const REACTIVE_CONTEXTS = {
    afterRenderEffect: { args: [0], optionKeys: ['earlyRead', 'write', 'mixedReadWrite', 'read'] },
    computed: { args: [0], optionKeys: [] },
    effect: { args: [0], optionKeys: [] },
    linkedSignal: { args: [0], optionKeys: ['source', 'computation'] },
};

const FUNCTION_MEMBERS = new Set(['arguments', 'caller', 'length', 'name', 'toString']);

export const UNCALLED_SIGNAL = {
    rule: 'no-uncalled-signals',
    message: 'Doing logic operations on signals will give unexpected results, you probably want to invoke the signal to get its value',
};

export const REACTIVE_CONTEXT_WITHOUT_SIGNAL_READ = {
    rule: 'reactive-context-must-read-signal',
    message: (primitive) => `${primitive}() must read at least one signal, otherwise it will never re-run when state changes.`,
};

const SK = ts.SyntaxKind;

/** ESLint's syntax tree has no parenthesized expressions, so the originals see the expression inside the parentheses. */
const unwrap = (node) => (node ? ts.skipOuterExpressions(node, ts.OuterExpressionKinds.Parentheses) : node);

const isAssignmentOperator = (kind) => kind >= SK.FirstAssignment && kind <= SK.LastAssignment;

const unionConstituents = (type) => (type.isUnion() ? type.types : [type]);

/** Functions whose body the rules look into: what ESLint calls a FunctionExpression or an ArrowFunctionExpression. */
function isInlineFunction(node) {
    return (
        node.kind === SK.ArrowFunction ||
        node.kind === SK.FunctionExpression ||
        // The method `{ source() {} }` and the accessors of an object literal are a FunctionExpression in ESLint's tree.
        ((node.kind === SK.MethodDeclaration || node.kind === SK.GetAccessor || node.kind === SK.SetAccessor) && node.parent?.kind === SK.ObjectLiteralExpression)
    );
}

/** The target of a destructuring assignment, which ESLint's tree has as an ObjectPattern. */
function isDestructuringTarget(node) {
    let child = node;
    let parent = node.parent;
    while (parent) {
        if (parent.kind === SK.ParenthesizedExpression || parent.kind === SK.ArrayLiteralExpression || parent.kind === SK.SpreadElement || parent.kind === SK.SpreadAssignment) {
            child = parent;
        } else if (parent.kind === SK.PropertyAssignment && parent.initializer === child) {
            child = parent.parent;
        } else if (parent.kind === SK.ShorthandPropertyAssignment) {
            child = parent.parent;
        } else {
            break;
        }
        parent = child.parent;
    }
    return (
        (parent?.kind === SK.BinaryExpression && parent.operatorToken.kind === SK.EqualsToken && parent.left === child) ||
        ((parent?.kind === SK.ForOfStatement || parent?.kind === SK.ForInStatement) && parent.initializer === child)
    );
}

/**
 * Checks a source file of the program and returns its findings, each with the zero-based position of the node.
 *
 * @param {ts.Program} program the program the file belongs to
 * @param {ts.SourceFile} sourceFile the file to check
 * @returns {{ rule: string, message: string, start: number }[]}
 */
export function checkSignals(program, sourceFile) {
    const checker = program.getTypeChecker();
    const findings = [];

    function isSignal(node) {
        const type = checker.getTypeAtLocation(node);
        // `Signal` is a type alias, so it is only found through the alias symbol; the other signal types are interfaces.
        return KNOWN_SIGNAL_TYPES.has(type.getSymbol()?.name) || KNOWN_SIGNAL_TYPES.has(type.aliasSymbol?.name);
    }

    // no-uncalled-signals: a signal used where its value is meant.
    function checkUncalled(node) {
        const expression = unwrap(node);
        if (expression && isSignal(expression)) {
            findings.push({ rule: UNCALLED_SIGNAL.rule, message: UNCALLED_SIGNAL.message, start: expression.getStart(sourceFile) });
        }
    }

    // reactive-context-must-read-signal: the state of every reactive context whose call is being visited, by call node.
    const analyses = new Map();
    const trackedFunctionToCall = new Map();
    const frames = [];

    const currentAnalysis = () => {
        const top = frames.at(-1);
        return top && analyses.get(top.call);
    };

    /** True when the symbol is declared only in TypeScript's default library (arrays, strings, Math, JSON, DOM, ...). */
    function isDeclaredInDefaultLibrary(symbol) {
        const declarations = symbol.getDeclarations();
        return !!declarations?.length && declarations.every((declaration) => program.isSourceFileDefaultLibrary(declaration.getSourceFile()));
    }

    /** True for a function-typed value the rule cannot look into, such as `this.transform` in `items.map(this.transform)`. */
    function isOpaqueFunctionValue(argument) {
        const node = unwrap(argument);
        if (isInlineFunction(node)) {
            return false;
        }
        if (node.kind === SK.SpreadElement) {
            return true;
        }
        const type = checker.getTypeAtLocation(node);
        if (type.flags & (ts.TypeFlags.Any | ts.TypeFlags.Unknown)) {
            return true;
        }
        return unionConstituents(type).some((constituent) => constituent.getCallSignatures().length > 0);
    }

    function isGetter(type, name) {
        return unionConstituents(type).some((constituent) => {
            const property = constituent.getProperty(name);
            return property !== undefined && (property.flags & ts.SymbolFlags.GetAccessor) !== 0;
        });
    }

    /** A call is known not to read a signal only when it calls the default library and passes it no function it could run. */
    function analyseCallLike(callee, args, analysis) {
        let symbol = checker.getSymbolAtLocation(unwrap(callee));
        if (symbol && symbol.flags & ts.SymbolFlags.Alias) {
            symbol = checker.getAliasedSymbol(symbol);
        }
        if (!symbol || !isDeclaredInDefaultLibrary(symbol) || symbol.name === 'call' || symbol.name === 'apply' || args.some(isOpaqueFunctionValue)) {
            analysis.hasUnknown = true;
        }
    }

    function registerTrackedFunction(node, call, analysis) {
        const value = unwrap(node);
        if (isInlineFunction(value)) {
            trackedFunctionToCall.set(value, call);
            analysis.hasTrackedFunction = true;
        } else {
            // Something the rule cannot look into, such as a signal passed as `source` or a function declared elsewhere.
            analysis.hasUnknown = true;
        }
    }

    function registerTrackedOptions(options, call, config, analysis) {
        for (const property of options.properties) {
            if (property.kind === SK.SpreadAssignment) {
                analysis.hasUnknown = true;
            } else if (property.name?.kind === SK.Identifier && config.optionKeys.includes(property.name.text)) {
                if (property.kind === SK.PropertyAssignment) {
                    registerTrackedFunction(property.initializer, call, analysis);
                } else if (property.kind === SK.ShorthandPropertyAssignment) {
                    analysis.hasUnknown = true;
                } else {
                    registerTrackedFunction(property, call, analysis);
                }
            }
        }
    }

    function enterCall(node) {
        const analysis = currentAnalysis();
        if (analysis) {
            if (isSignal(unwrap(node.expression))) {
                analysis.hasReactiveRead = true;
            } else {
                analyseCallLike(node.expression, node.arguments, analysis);
            }
        }
        const callee = unwrap(node.expression);
        if (callee.kind !== SK.Identifier || !Object.hasOwn(REACTIVE_CONTEXTS, callee.text)) {
            return;
        }
        const config = REACTIVE_CONTEXTS[callee.text];
        const newAnalysis = { primitive: callee.text, hasTrackedFunction: false, hasReactiveRead: false, hasUnknown: false };
        for (const index of config.args) {
            const argument = node.arguments[index];
            if (argument === undefined) {
                continue;
            }
            const value = unwrap(argument);
            if (config.optionKeys.length > 0 && value.kind === SK.ObjectLiteralExpression) {
                registerTrackedOptions(value, node, config, newAnalysis);
            } else {
                registerTrackedFunction(value, node, newAnalysis);
            }
        }
        analyses.set(node, newAnalysis);
    }

    function exitCall(node) {
        const analysis = analyses.get(node);
        if (!analysis) {
            return;
        }
        analyses.delete(node);
        // Report only when nothing in the tracked function can have read a signal.
        if (analysis.hasTrackedFunction && !analysis.hasReactiveRead && !analysis.hasUnknown) {
            findings.push({
                rule: REACTIVE_CONTEXT_WITHOUT_SIGNAL_READ.rule,
                message: REACTIVE_CONTEXT_WITHOUT_SIGNAL_READ.message(analysis.primitive),
                start: node.getStart(sourceFile),
            });
        }
    }

    /** Destructuring runs getters, like a member access does. */
    function checkDestructuring(node, analysis) {
        const type = checker.getTypeAtLocation(node);
        for (const element of node.elements ?? node.properties) {
            let key;
            if (element.kind === SK.BindingElement) {
                key = element.dotDotDotToken ? undefined : (element.propertyName ?? element.name);
            } else if (element.kind === SK.PropertyAssignment || element.kind === SK.ShorthandPropertyAssignment) {
                key = element.name;
            }
            if (key?.kind !== SK.Identifier || isGetter(type, key.text)) {
                analysis.hasUnknown = true;
            }
        }
    }

    function visit(node) {
        // no-uncalled-signals
        switch (node.kind) {
            case SK.IfStatement:
            case SK.WhileStatement:
            case SK.DoStatement:
            case SK.CaseClause:
                checkUncalled(node.expression);
                break;
            case SK.ForStatement:
                checkUncalled(node.condition);
                break;
            case SK.ConditionalExpression:
                checkUncalled(node.condition);
                break;
            case SK.PrefixUnaryExpression:
                if (node.operator !== SK.PlusPlusToken && node.operator !== SK.MinusMinusToken) {
                    checkUncalled(node.operand);
                }
                break;
            case SK.TypeOfExpression:
            case SK.VoidExpression:
                checkUncalled(node.expression);
                break;
            case SK.BinaryExpression:
                if (!isAssignmentOperator(node.operatorToken.kind) && node.operatorToken.kind !== SK.CommaToken) {
                    checkUncalled(node.left);
                    checkUncalled(node.right);
                }
                break;
            case SK.PropertyAccessExpression:
                if (node.name.kind === SK.Identifier && FUNCTION_MEMBERS.has(node.name.text)) {
                    checkUncalled(node.expression);
                }
                break;
            case SK.ElementAccessExpression:
                if (node.argumentExpression.kind === SK.Identifier && FUNCTION_MEMBERS.has(node.argumentExpression.text)) {
                    checkUncalled(node.expression);
                }
                break;
        }

        // reactive-context-must-read-signal
        const tracked = trackedFunctionToCall.get(node);
        if (tracked) {
            frames.push({ fn: node, call: tracked });
        }
        const analysis = currentAnalysis();
        switch (node.kind) {
            case SK.CallExpression:
                // `import()` is an ImportExpression in ESLint's tree, not a call.
                if (node.expression.kind !== SK.ImportKeyword) {
                    enterCall(node);
                }
                break;
            case SK.PropertyAccessExpression:
            case SK.ElementAccessExpression:
                if (analysis && (checker.getSymbolAtLocation(node)?.flags ?? 0) & ts.SymbolFlags.GetAccessor) {
                    analysis.hasUnknown = true;
                }
                break;
            case SK.NewExpression:
                if (analysis) {
                    analyseCallLike(node.expression, node.arguments ?? [], analysis);
                }
                break;
            case SK.TaggedTemplateExpression:
                if (analysis) {
                    analyseCallLike(node.tag, node.template.kind === SK.TemplateExpression ? node.template.templateSpans.map((span) => span.expression) : [], analysis);
                }
                break;
            case SK.ObjectBindingPattern:
                if (analysis) {
                    checkDestructuring(node, analysis);
                }
                break;
            case SK.ObjectLiteralExpression:
                if (analysis && isDestructuringTarget(node)) {
                    checkDestructuring(node, analysis);
                }
                break;
        }

        ts.forEachChild(node, visit);

        if (node.kind === SK.CallExpression) {
            exitCall(node);
        }
        if (frames.at(-1)?.fn === node) {
            frames.pop();
        }
    }

    visit(sourceFile);
    return applyDisableDirectives(sourceFile, findings);
}

const DISABLE_DIRECTIVE = /\/\/[ \t]*signal-checks-disable-next-line(?![\w-])([^\r\n]*)/g;

/** The separator of the reason, as in ESLint's directive comments: two or more dashes between whitespace. */
const DIRECTIVE_REASON = /\s-{2,}(?:\s|$)/;

export const UNUSED_DISABLE_DIRECTIVE = {
    rule: 'unused-disable-directive',
    message: 'Unused signal-checks-disable-next-line directive (no problems were reported).',
};

/** True when a `//` comment starts at the position, rather than text in a string, a template literal or a regular expression. */
function startsLineComment(sourceFile, position) {
    // Descend to the token whose leading trivia or text contains the position: comments are in the trivia between tokens.
    let token = sourceFile;
    for (;;) {
        const child = token.getChildren(sourceFile).find((candidate) => candidate.pos <= position && position < candidate.end);
        if (!child) {
            break;
        }
        token = child;
    }
    const { text } = sourceFile;
    // The comments on the line of the previous token are its trailing comments, the ones on the following lines are leading comments.
    const comments = [...(ts.getTrailingCommentRanges(text, token.pos) ?? []), ...(ts.getLeadingCommentRanges(text, token.pos) ?? [])];
    return comments.some((comment) => comment.pos === position && comment.kind === SK.SingleLineCommentTrivia);
}

/**
 * Drops the findings that a `signal-checks-disable-next-line` comment on the line above names, and reports the comments that drop
 * nothing.
 *
 * @param {ts.SourceFile} sourceFile the checked file
 * @param {{ rule: string, message: string, start: number }[]} findings the findings in the file
 * @returns {{ rule: string, message: string, start: number }[]} the findings that remain
 */
function applyDisableDirectives(sourceFile, findings) {
    const text = sourceFile.text;
    if (!text.includes('signal-checks-disable-next-line')) {
        return findings;
    }
    const directives = [];
    for (const match of text.matchAll(DISABLE_DIRECTIVE)) {
        if (!startsLineComment(sourceFile, match.index)) {
            continue;
        }
        const line = sourceFile.getLineAndCharacterOfPosition(match.index).line;
        // Rule names come before the reason; a directive that names no rule suppresses nothing, and is reported as unused.
        const [names] = match[1].split(DIRECTIVE_REASON);
        const rules = new Set(names.split(/[\s,]+/).filter(Boolean));
        directives.push({ line: line + 1, rules, start: match.index, used: false });
    }
    const remaining = findings.filter((finding) => {
        const line = sourceFile.getLineAndCharacterOfPosition(finding.start).line;
        const directive = directives.find((candidate) => candidate.line === line && candidate.rules.has(`@angular-eslint/${finding.rule}`));
        if (directive) {
            directive.used = true;
        }
        return !directive;
    });
    for (const directive of directives.filter((candidate) => !candidate.used)) {
        remaining.push({ rule: UNUSED_DISABLE_DIRECTIVE.rule, message: UNUSED_DISABLE_DIRECTIVE.message, start: directive.start });
    }
    return remaining;
}
