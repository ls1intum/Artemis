import * as templateParser from '@angular-eslint/template-parser';
import tsParser from '@typescript-eslint/parser';
import { RuleTester } from 'eslint';

/** A RuleTester preconfigured with the Angular template parser. */
export function createTemplateRuleTester() {
    return new RuleTester({ languageOptions: { parser: templateParser } });
}

/**
 * A RuleTester preconfigured with the TypeScript parser, for the rules in this directory that visit
 * TypeScript AST nodes (class members, decorators, …) rather than Angular template nodes.
 *
 * No `project`/`projectService` is configured on purpose: these rules are purely syntactic, so type
 * information is unnecessary and requiring a tsconfig would make the tests depend on the client build.
 */
export function createTypeScriptRuleTester() {
    return new RuleTester({
        languageOptions: {
            parser: tsParser,
            parserOptions: { ecmaVersion: 'latest', sourceType: 'module' },
        },
    });
}
