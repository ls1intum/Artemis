import * as templateParser from '@angular-eslint/template-parser';
import { RuleTester } from 'eslint';
import { RuleTester as OxlintRuleTester } from 'oxlint/plugins-dev';

// The specs call run() inside a Vitest test, so Oxlint's tester checks its cases in place and throws on the first failing one.
OxlintRuleTester.describe = (_text, method) => method();
OxlintRuleTester.it = (_text, method) => method();
OxlintRuleTester.itOnly = (_text, method) => method();

/** A RuleTester preconfigured with the Angular template parser. */
export function createTemplateRuleTester() {
    return new RuleTester({ languageOptions: { parser: templateParser } });
}

/**
 * A RuleTester for the rules in this directory that visit TypeScript (class members, decorators, …) rather than Angular templates.
 * Oxlint runs these rules (oxlint.config.mts), so they are tested with Oxlint's RuleTester, which runs them through the same
 * ESLint-compatible plugin API. No type information is configured: the rules are purely syntactic.
 */
export function createTypeScriptRuleTester() {
    return new OxlintRuleTester({ eslintCompat: true, languageOptions: { sourceType: 'module', parserOptions: { lang: 'ts' } } });
}
