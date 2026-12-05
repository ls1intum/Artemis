/** Parse operator-provided CSS for an exercise statement or its isolated administration preview. */
export function createScopedExerciseStatementSheet(css: string): CSSStyleSheet {
    const sheet = new CSSStyleSheet();
    // insertRule accepts exactly one rule, so every selector must be inside the statement scope.
    sheet.insertRule(`@scope ([artemis-exercise-statement]) { ${css}\n }`);
    keepScopedRules(sheet.cssRules[0] as CSSScopeRule);
    return sheet;
}

/** @scope limits selector matching. Name-defining rules such as @keyframes and @font-face would still register globally. */
function keepScopedRules(parent: CSSGroupingRule): void {
    for (let index = parent.cssRules.length - 1; index >= 0; index--) {
        const rule = parent.cssRules[index];
        if (rule instanceof CSSStyleRule || rule instanceof CSSMediaRule || rule instanceof CSSSupportsRule || rule instanceof CSSContainerRule) {
            keepScopedRules(rule);
        } else if (typeof CSSNestedDeclarations === 'undefined' || !(rule instanceof CSSNestedDeclarations)) {
            parent.deleteRule(index);
        }
    }
}
