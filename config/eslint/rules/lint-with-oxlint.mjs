/**
 * Test helper: lints code as if it were at a given path of the repository, with the repository's oxlint.config.mts, so a spec checks
 * the rules that the configuration applies to that path, after all overrides.
 *
 * The cases are written to a temporary copy of the paths, next to a copy of the configuration. Cases at the same path go to
 * separate runs of Oxlint; every run lints all the paths it has.
 */
import { spawnSync } from 'node:child_process';
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import localRules from './index.mjs';

const repositoryRoot = path.resolve(import.meta.dirname, '../../..');
const oxlintBin = path.join(repositoryRoot, 'node_modules/oxlint/bin/oxlint');

/** `eslint(no-restricted-imports)` and `localRules(sharing-module-boundary)` as ESLint names them. */
function ruleIdOf(code) {
    const match = code.match(/^(.+?)\((.+)\)$/);
    if (!match) {
        return code;
    }
    const [, plugin, rule] = match;
    return plugin === 'eslint' ? rule : `${plugin}/${rule}`;
}

/** The message id of a local rule whose message the text is, with its `{{placeholders}}` filled in. */
function messageIdOf(ruleId, text) {
    const messages = localRules.rules[ruleId.replace(/^localRules\//, '')]?.meta?.messages ?? {};
    const escape = (part) => part.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    return Object.entries(messages).find(([, template]) =>
        new RegExp(
            `^${template
                .split(/\{\{\s*\w+\s*\}\}/)
                .map(escape)
                .join('[\\s\\S]*')}$`,
        ).test(text),
    )?.[0];
}

function runOxlint(cases) {
    const root = mkdtempSync(path.join(tmpdir(), 'artemis-oxlint-'));
    try {
        copyFileSync(path.join(repositoryRoot, 'oxlint.config.mts'), path.join(root, 'oxlint.config.mts'));
        for (const linked of ['config', 'supporting_scripts', 'node_modules']) {
            symlinkSync(path.join(repositoryRoot, linked), path.join(root, linked));
        }
        for (const { filePath, source } of cases) {
            mkdirSync(path.join(root, path.dirname(filePath)), { recursive: true });
            writeFileSync(path.join(root, filePath), source);
        }
        const roots = [...new Set(cases.map(({ filePath }) => filePath.split('/')[0]))];
        const result = spawnSync(process.execPath, [oxlintBin, '-c', 'oxlint.config.mts', '-f', 'json', ...roots], { cwd: root, encoding: 'utf8' });
        if (result.status !== 0 && result.status !== 1) {
            throw new Error(`Oxlint failed (${result.status}): ${result.stderr || result.stdout}`);
        }
        const { diagnostics } = JSON.parse(result.stdout);
        // A diagnostic without a rule, such as a parse error or an unused disable directive, means that the case does not test what it
        // says: a spec that filters by rule would read it as no finding.
        const withoutRule = diagnostics.filter((diagnostic) => !diagnostic.code);
        if (withoutRule.length > 0) {
            const sources = new Map(cases.map(({ filePath, source }) => [filePath, source]));
            const details = withoutRule.map((diagnostic) => `${diagnostic.filename}: ${diagnostic.message}\n${sources.get(diagnostic.filename)}`);
            throw new Error(`Oxlint reported problems that belong to no rule:\n${details.join('\n')}`);
        }
        const byFile = new Map();
        for (const diagnostic of diagnostics) {
            const ruleId = ruleIdOf(diagnostic.code);
            const message = diagnostic.help ? `${diagnostic.message} ${diagnostic.help}` : diagnostic.message;
            const entry = {
                ruleId,
                severity: diagnostic.severity === 'error' ? 2 : 1,
                message,
                messageId: messageIdOf(ruleId, diagnostic.message),
                line: diagnostic.labels?.[0]?.span.line,
            };
            byFile.set(diagnostic.filename, [...(byFile.get(diagnostic.filename) ?? []), entry]);
        }
        return cases.map(({ filePath }) => byFile.get(filePath) ?? []);
    } finally {
        rmSync(root, { recursive: true, force: true });
    }
}

/**
 * Lints every case and returns its diagnostics, in the order of the cases. Throws when Oxlint reports a problem that belongs to no rule,
 * such as a parse error.
 *
 * @param {{ filePath: string, source: string }[]} cases the code and the repository path it is linted at
 * @returns {{ ruleId: string, severity: number, message: string, messageId?: string, line: number }[][]}
 */
export function lintWithOxlint(cases) {
    const results = new Array(cases.length);
    let pending = cases.map((testCase, index) => ({ ...testCase, index }));
    while (pending.length > 0) {
        const batch = [];
        const paths = new Set();
        const rest = [];
        for (const testCase of pending) {
            (paths.has(testCase.filePath) ? rest : batch).push(testCase);
            paths.add(testCase.filePath);
        }
        runOxlint(batch).forEach((diagnostics, position) => (results[batch[position].index] = diagnostics));
        pending = rest;
    }
    return results;
}
