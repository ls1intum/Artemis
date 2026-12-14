import { Linter } from 'eslint';
import { describe, expect, it } from 'vitest';

function lintWithRuleOption(schema, option) {
    const rule = { meta: { schema: [schema] }, create: () => ({}) };
    return new Linter().verify('', {
        plugins: { example: { rules: { option: rule } } },
        rules: { 'example/option': ['error', option] },
    });
}

describe('ESLint rule option validation', () => {
    it('checks string formats', () => {
        const schema = { type: 'string', format: 'email' };
        expect(lintWithRuleOption(schema, 'alice@example.org')).toEqual([]);
        expect(() => lintWithRuleOption(schema, 'missing-domain')).toThrow(/format "email"/);
    });

    it('checks draft-04 exclusive bounds', () => {
        const schema = { type: 'number', minimum: 0, exclusiveMinimum: true, maximum: 2, exclusiveMaximum: true };
        expect(lintWithRuleOption(schema, 1)).toEqual([]);
        expect(() => lintWithRuleOption(schema, 0)).toThrow(/> 0/);
        expect(() => lintWithRuleOption(schema, 2)).toThrow(/< 2/);
    });
});
