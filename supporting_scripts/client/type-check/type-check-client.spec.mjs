import { globSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import ts from 'typescript';
import { describe, expect, it } from 'vitest';
import { typeCheck } from './type-check-client.mjs';

const repositoryRoot = path.resolve(import.meta.dirname, '../../..');

describe('typeCheck', () => {
    it('reports a syntax error in the tsconfig that TypeScript recovers from, next to the errors in its options', () => {
        const directory = mkdtempSync(path.join(tmpdir(), 'artemis-type-check-'));
        try {
            // The comma after `compilerOptions` is missing.
            writeFileSync(path.join(directory, 'tsconfig.json'), '{ "compilerOptions": { "noEmit": true, "types": [], "unknownOption": true } "files": ["probe.ts"] }');
            writeFileSync(path.join(directory, 'probe.ts'), 'export const value = 1;\n');
            const { diagnostics, fileCount } = typeCheck(path.join(directory, 'tsconfig.json'));
            expect(fileCount).toBe(1);
            expect(diagnostics.map((diagnostic) => ts.flattenDiagnosticMessageText(diagnostic.messageText, '\n'))).toEqual([
                "Unknown compiler option 'unknownOption'.",
                "',' expected.",
            ]);
        } finally {
            rmSync(directory, { recursive: true, force: true });
        }
    });
});

describe('the client type check', () => {
    it('covers every file of the client and of TUM AET UI that uses Angular, so that the signal checks run on it', () => {
        const parsed = ts.getParsedCommandLineOfConfigFile(
            path.join(repositoryRoot, 'config/client/tsconfig.check.json'),
            {},
            { ...ts.sys, onUnRecoverableConfigFileDiagnostic: () => {} },
        );
        // TypeScript reports file names with forward slashes, also on Windows.
        const checked = new Set(parsed.fileNames);
        const angularFiles = globSync(['src/main/webapp/**/*.ts', 'src/test/javascript/**/*.ts', 'packages/tum-aet-ui/**/*.ts'], {
            cwd: repositoryRoot,
            exclude: (name) => /(^|\/)(node_modules|dist|dist-pack|coverage)$/.test(name),
        }).filter((file) => !file.endsWith('.d.ts') && /from ['"]@angular\/core['"]/.test(readFileSync(path.join(repositoryRoot, file), 'utf8')));
        expect(angularFiles.length).toBeGreaterThan(1000);
        expect(angularFiles.filter((file) => !checked.has(path.join(repositoryRoot, file).replaceAll('\\', '/')))).toEqual([]);
    });
});
