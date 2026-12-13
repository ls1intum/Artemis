/**
 * Type-checks the client like `tsc --noEmit --project <tsconfig>` and runs the Angular signal checks of signal-checks.mjs on the same
 * program: the two rules need type information, and building the program once for both saves a second one in the linter.
 *
 *   node supporting_scripts/client/type-check/type-check-client.mjs [--project <tsconfig>]
 *
 * The default project is config/client/tsconfig.check.json: the application, its tests, the sources of TUM AET UI and the app of its
 * consumer test. The exit code is 1 when there is a type error or a signal finding.
 */
import path from 'node:path';
import { parseArgs } from 'node:util';
import ts from 'typescript';
import { checkSignals, UNUSED_DISABLE_DIRECTIVE } from './signal-checks.mjs';

const DEFAULT_PROJECT = 'config/client/tsconfig.check.json';

/**
 * Builds the program of a tsconfig and returns its type errors and signal findings as TypeScript diagnostics.
 *
 * @param {string} project path of the tsconfig
 * @returns {{ diagnostics: ts.Diagnostic[], fileCount: number }}
 */
export function typeCheck(project) {
    const configDiagnostics = [];
    const parsed = ts.getParsedCommandLineOfConfigFile(
        project,
        { noEmit: true },
        { ...ts.sys, onUnRecoverableConfigFileDiagnostic: (diagnostic) => configDiagnostics.push(diagnostic) },
    );
    if (!parsed) {
        return { diagnostics: configDiagnostics, fileCount: 0 };
    }
    const program = ts.createProgram({
        rootNames: parsed.fileNames,
        options: parsed.options,
        projectReferences: parsed.projectReferences,
        // `parsed.errors` and the syntax errors in the tsconfig, which TypeScript recovers from; getPreEmitDiagnostics reports them, as tsc does.
        configFileParsingDiagnostics: ts.getConfigFileParsingDiagnostics(parsed),
    });
    const diagnostics = [...ts.getPreEmitDiagnostics(program)];
    let fileCount = 0;
    for (const sourceFile of program.getSourceFiles()) {
        if (sourceFile.isDeclarationFile || program.isSourceFileFromExternalLibrary(sourceFile) || sourceFile.fileName.includes('/node_modules/')) {
            continue;
        }
        fileCount++;
        for (const finding of checkSignals(program, sourceFile)) {
            diagnostics.push({
                category: ts.DiagnosticCategory.Error,
                code: 0,
                file: sourceFile,
                start: finding.start,
                length: 1,
                messageText: finding.rule === UNUSED_DISABLE_DIRECTIVE.rule ? finding.message : `${finding.message} (@angular-eslint/${finding.rule})`,
                source: 'signal-checks',
            });
        }
    }
    return { diagnostics, fileCount };
}

function main() {
    const { values } = parseArgs({ options: { project: { type: 'string', short: 'p', default: DEFAULT_PROJECT } } });
    const started = performance.now();
    const { diagnostics, fileCount } = typeCheck(values.project);
    const host = { getCanonicalFileName: (fileName) => fileName, getCurrentDirectory: () => process.cwd(), getNewLine: () => '\n' };
    if (diagnostics.length > 0) {
        const format = process.stdout.isTTY ? ts.formatDiagnosticsWithColorAndContext : ts.formatDiagnostics;
        process.stdout.write(format(diagnostics, host));
    }
    const seconds = ((performance.now() - started) / 1000).toFixed(1);
    console.log(`${path.relative(process.cwd(), path.resolve(values.project))}: ${fileCount} files, ${diagnostics.length} problems, ${seconds} s`);
    process.exitCode = diagnostics.length > 0 ? 1 : 0;
}

if (import.meta.main) {
    main();
}
