import { describe, expect, it } from 'vitest';
import { lintWithOxlint } from './lint-with-oxlint.mjs';

describe('lintWithOxlint', () => {
    it('fails on a case that Oxlint cannot parse, instead of returning no rule diagnostics for it', () => {
        expect(() => lintWithOxlint([{ filePath: 'src/main/webapp/app/probe.ts', source: 'const value = ;' }])).toThrow(
            /belong to no rule:\nsrc\/main\/webapp\/app\/probe\.ts: Unexpected token\nconst value = ;/,
        );
    }, 120_000);
});
