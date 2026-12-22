import assert from 'node:assert/strict';
import path from 'node:path';
import { describe, it } from 'vitest';
import ts from 'typescript';
import { checkSignals } from './signal-checks.mjs';

const repositoryRoot = path.resolve(import.meta.dirname, '../../..');

// The expected findings are those of the original ESLint rules (angular-eslint 22.8.0) on the same code.

/** Compiles one source file against the real `@angular/core` and returns the checks' findings as `line:column rule`. */
function check(code) {
    // TypeScript passes root file names to the host with forward slashes, also on Windows.
    const fileName = path.join(repositoryRoot, 'src/main/webapp/app/signal-checks-test.ts').replaceAll('\\', '/');
    const options = {
        target: ts.ScriptTarget.ES2022,
        module: ts.ModuleKind.ES2022,
        moduleResolution: ts.ModuleResolutionKind.Bundler,
        strict: true,
        lib: ['lib.es2024.d.ts', 'lib.dom.d.ts'],
        noEmit: true,
    };
    const host = ts.createCompilerHost(options);
    const getSourceFile = host.getSourceFile;
    host.getSourceFile = (name, languageVersion) => (name === fileName ? ts.createSourceFile(name, code, languageVersion, true) : getSourceFile(name, languageVersion));
    const fileExists = host.fileExists;
    host.fileExists = (name) => name === fileName || fileExists(name);
    const program = ts.createProgram([fileName], options, host);
    const sourceFile = program.getSourceFile(fileName);
    const errors = program.getSemanticDiagnostics(sourceFile).map((diagnostic) => ts.flattenDiagnosticMessageText(diagnostic.messageText, '\n'));
    assert.deepEqual(
        errors.filter((error) => error.includes("Cannot find module '@angular/core'")),
        [],
        'the test needs @angular/core',
    );
    return checkSignals(program, sourceFile).map((finding) => {
        const { line, character } = sourceFile.getLineAndCharacterOfPosition(finding.start);
        return `${line + 1}:${character + 1} ${finding.rule}`;
    });
}

const header = `import { afterRenderEffect, computed, effect, input, linkedSignal, model, signal, Signal, untracked } from '@angular/core';\n`;

describe('no-uncalled-signals', () => {
    it('reports a signal used in a condition, a logical or binary operation, or as a function', () => {
        const findings = check(`${header}
const open = signal(false);
const count = computed(() => 1);
const flag = input(false);
const value = model(0);
const readOnly: Signal<number> = count;
if (open) {}
const a = open ? 1 : 0;
const b = !count;
const c = open && count;
const d = flag || false;
const e = value + 1;
while (readOnly) {}
const f = typeof open;
const g = open.name;
switch (true) { case open: break; }
`);
        assert.deepEqual(findings, [
            // `computed(() => 1)` itself reads no signal.
            '4:15 reactive-context-must-read-signal',
            '8:5 no-uncalled-signals',
            '9:11 no-uncalled-signals',
            '10:12 no-uncalled-signals',
            '11:11 no-uncalled-signals',
            '11:19 no-uncalled-signals',
            '12:11 no-uncalled-signals',
            '13:11 no-uncalled-signals',
            '14:8 no-uncalled-signals',
            '15:18 no-uncalled-signals',
            '16:11 no-uncalled-signals',
            '17:22 no-uncalled-signals',
        ]);
    });

    it('accepts signal reads, assignments and plain values', () => {
        const findings = check(`${header}
const open = signal(false);
let other = signal(true);
if (open()) {}
const a = open() ? 1 : 0;
other = open;
const b = (other = open);
const plain = { name: 'x' };
const c = !plain && plain.name;
delete (plain as { name?: string }).name;
`);
        assert.deepEqual(findings, []);
    });
});

describe('reactive-context-must-read-signal', () => {
    it('reports a reactive context that reads no signal', () => {
        const findings = check(`${header}
const a = computed(() => 42);
const b = computed(() => Math.max(1, 2));
effect(() => { console.log('no signal'); });
const c = linkedSignal({ source: () => 1, computation: (value) => value * 2 });
afterRenderEffect({ read: () => [1, 2].map((x) => x * 2) });
const d = computed(function () { return 'x'.toUpperCase(); });
`);
        assert.deepEqual(findings, [
            '3:11 reactive-context-must-read-signal',
            '4:11 reactive-context-must-read-signal',
            '5:1 reactive-context-must-read-signal',
            '6:11 reactive-context-must-read-signal',
            '7:1 reactive-context-must-read-signal',
            '8:11 reactive-context-must-read-signal',
        ]);
    });

    it('stays silent when a signal is read or when the context could read one', () => {
        const findings = check(`${header}
const count = signal(0);
declare function helper(): number;
declare const anything: any;
class Store {
    readonly total = signal(1);
    get double() { return this.total() * 2; }
    transform = (x: number) => x;
    readonly fromSignal = computed(() => this.total() + 1);
    readonly fromGetter = computed(() => this.double);
    readonly fromDestructuredGetter = computed(() => { const { double } = this; return double; });
    readonly fromCallback = computed(() => [1].map(this.transform));
}
const a = computed(() => count() + 1);
const b = computed(() => helper());
const c = computed(() => anything());
const d = computed(() => untracked(count));
const e = linkedSignal({ source: count, computation: (value) => value });
const f = computed(helper);
const g = computed(() => [count].map((s) => s()));
const h = computed(() => (() => 1).call(undefined));
effect(() => { void count(); });
`);
        assert.deepEqual(findings, []);
    });

    it('treats a reactive context inside another one as a call the outer one cannot see into', () => {
        const findings = check(`${header}
effect(() => {
    const inner = computed(() => 1);
});
`);
        assert.deepEqual(findings, ['4:19 reactive-context-must-read-signal']);
    });
});

describe('reactive context callee', () => {
    it('sees through parentheses around the callee, as the original does on the ESLint tree', () => {
        assert.deepEqual(check(`${header}const a = (computed)(() => 1);\n`), ['2:11 reactive-context-must-read-signal']);
    });
});

describe('signal-checks-disable-next-line', () => {
    it('suppresses the named rule on the next line and reports a comment that suppresses nothing', () => {
        const findings = check(`${header}
const open = signal(false);
// signal-checks-disable-next-line @angular-eslint/no-uncalled-signals -- the reason
const a = open ? 1 : 0;
// signal-checks-disable-next-line @angular-eslint/reactive-context-must-read-signal
const b = open ? 1 : 0;
// signal-checks-disable-next-line @angular-eslint/no-uncalled-signals, @angular-eslint/reactive-context-must-read-signal
const c = computed(() => (open ? 1 : 0));
`);
        assert.deepEqual(findings, ['7:11 no-uncalled-signals', '6:1 unused-disable-directive']);
    });

    it('takes the rule names only from before the reason, and suppresses nothing without one', () => {
        const findings = check(`${header}
const open = signal(false);
// signal-checks-disable-next-line -- @angular-eslint/no-uncalled-signals
const a = open ? 1 : 0;
// signal-checks-disable-next-line
const b = open ? 1 : 0;
`);
        assert.deepEqual(findings, ['5:11 no-uncalled-signals', '7:11 no-uncalled-signals', '4:1 unused-disable-directive', '6:1 unused-disable-directive']);
    });

    it('accepts a directive at the end of a line of code', () => {
        const findings = check(`${header}
const open = signal(false);
void 0; // signal-checks-disable-next-line @angular-eslint/no-uncalled-signals -- the reason
const a = open ? 1 : 0;
`);
        assert.deepEqual(findings, []);
    });

    it('ignores directive text in strings and template literals', () => {
        const findings = check(`${header}
const open = signal(false);
const inTemplate = \`\${0}
// signal-checks-disable-next-line @angular-eslint/no-uncalled-signals
\${open ? 1 : 0}\`;
const inString = '// signal-checks-disable-next-line @angular-eslint/no-uncalled-signals';
const unrelated = 0;
`);
        assert.deepEqual(findings, ['6:3 no-uncalled-signals']);
    });
});
