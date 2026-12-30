import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import {
    CommandPermission,
    FilePermission,
    NetworkPermission,
    PackagePermission,
    PolicyDocument,
    PolicyFile,
    ThreadPermission,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { countBehaviorChanges } from 'app/sandbox/manage/policy-editor/sandbox-test-behavior.util';

/**
 * Pure helpers of the policy editor: identifying permission rows, telling committed rows from unsaved ones, and counting and summarizing the unsaved
 * changes. Nothing here talks to the server.
 */

/** The key of a text that names a count: `<key>.one` for exactly one, `<key>.other` otherwise. The text receives the count as `count`. */
export function countKey(key: string, count: number): string {
    return `${key}.${count === 1 ? 'one' : 'other'}`;
}

/** The categories of the Allow Resource Access box, in the order of its tabs. */
export type ResourceKind = 'files' | 'network' | 'commands' | 'threads' | 'packages';

export const RESOURCE_KINDS: readonly ResourceKind[] = ['files', 'network', 'commands', 'threads', 'packages'];

/** The row type of each category. */
export interface ResourceRowByKind {
    files: FilePermission;
    network: NetworkPermission;
    commands: CommandPermission;
    threads: ThreadPermission;
    packages: PackagePermission;
}

export type ResourceRow = ResourceRowByKind[ResourceKind];

/** Where a row comes from, as the Source column shows it: the committed policy, or an unsaved change. */
export enum RowSource {
    COMMITTED = 'COMMITTED',
    /** Added since the last commit. */
    NEW = 'NEW',
    /** Committed with other permissions; the committed ones are enforced until the commit. */
    CHANGED = 'CHANGED',
    /** Deleted since the last commit; still enforced until the commit. */
    REMOVED = 'REMOVED',
}

/** A row of a category with its source and its identity. */
export interface SourcedRow<K extends ResourceKind = ResourceKind> {
    key: string;
    row: ResourceRowByKind[K];
    source: RowSource;
}

/** A policy in the editor: what is committed and what the unsaved changes make of it. */
export interface EditorPolicy {
    /** A stable id for tracking the policy in the client; the committed path for committed policies. */
    id: string;
    /** The policy as loaded; absent for a new policy. */
    file?: PolicyFile;
    /** The committed document; absent for a new or a read-only policy. */
    base?: PolicyDocument;
    /** The document with the unsaved changes; absent for a read-only policy. Its test classes are the classes of the tests plus the extra classes. */
    working?: PolicyDocument;
    /** The committed tests of the policy, see {@link PolicyFile.assignedTests}. */
    baseTests: string[];
    /** The tests with the unsaved changes. */
    tests: string[];
    /** The committed test classes that no assigned test needs, e.g. helpers. */
    baseExtraClasses: string[];
    /** The extra test classes with the unsaved changes. */
    extraClasses: string[];
    /** The name with the unsaved changes; it determines the file name. */
    name: string;
}

/** The unsaved changes of a policy, by kind, as the save bar lists them. */
export interface PolicyChangeSummary {
    /** Rows added, changed or removed in Allow Resource Access. */
    restrictions: number;
    /** The rows changed per category. */
    restrictionsByKind: Record<ResourceKind, number>;
    /** Tests assigned or released. */
    testCases: number;
    /** Extra test classes declared or removed. */
    testClasses: number;
    /** Test behavior settings added, changed or removed. */
    behavior: number;
    /** 1 if the name changed, which renames the file of a committed policy; 0 otherwise. */
    renamed: number;
    /** Whether the policy is not committed yet; it counts once for itself. */
    isNew: boolean;
    total: number;
}

/** The file extension of new policies, like the one Artemis generates. */
const POLICY_EXTENSION = '.yaml';

/** An argument that is written without quotes. */
const PLAIN_ARGUMENT = /^[^\s"\\]+$/;

/** Puts a backslash before the quote or backslash that the expression matched. */
const ESCAPED_CHARACTER = String.raw`\$1`;

/**
 * Writes the arguments of a command for the field: separated by spaces, and in double quotes if an argument is empty or contains a space, a quote or a
 * backslash, which a backslash escapes. {@link splitArguments} reads it back to the same arguments.
 */
export function joinArguments(argumentList: readonly string[]): string {
    return argumentList.map((argument) => (PLAIN_ARGUMENT.test(argument) ? argument : `"${argument.replace(/(["\\])/g, ESCAPED_CHARACTER)}"`)).join(' ');
}

/** A character that a backslash in the arguments field escapes: a quote, a backslash or a space. */
const ESCAPED_IN_ARGUMENTS = /["\\\s]/;

/**
 * Splits the field into the arguments, which Ares compares exactly and in this order: spaces separate them unless they are in double quotes, and a
 * backslash takes a following quote, backslash or space literally. Before any other character it is a backslash of the argument, e.g. in {@code \d+}.
 *
 * @returns the arguments; undefined if a quote is not closed
 */
export function splitArguments(text: string): string[] | undefined {
    const argumentList: string[] = [];
    let current = '';
    let started = false;
    let quoted = false;
    for (let index = 0; index < text.length; index++) {
        const character = text[index];
        if (character === '\\' && index + 1 < text.length && ESCAPED_IN_ARGUMENTS.test(text[index + 1])) {
            current += text[++index];
            started = true;
        } else if (character === '"') {
            quoted = !quoted;
            started = true;
        } else if (!quoted && /\s/.test(character)) {
            if (started) {
                argumentList.push(current);
            }
            current = '';
            started = false;
        } else {
            current += character;
            started = true;
        }
    }
    if (quoted) {
        return undefined;
    }
    if (started) {
        argumentList.push(current);
    }
    return argumentList;
}

/** Separates the test class from the test case in an entry of an assignment. */
export const TEST_CASE_SEPARATOR = '#';

/** @returns the identity of a row within its category; two rows with the same key cannot both exist. */
export function rowKey<K extends ResourceKind>(kind: K, row: ResourceRowByKind[K]): string {
    switch (kind) {
        case 'files':
            return (row as FilePermission).path;
        case 'network': {
            const endpoint = row as NetworkPermission;
            return `${endpoint.host}:${endpoint.port}`;
        }
        case 'commands': {
            const command = row as CommandPermission;
            return joinArguments([command.command, ...(command.arguments ?? [])]);
        }
        case 'threads':
            return (row as ThreadPermission).threadClass;
        case 'packages':
            return (row as PackagePermission).packageName;
        default:
            return '';
    }
}

/** @returns the rows of a category of a document; empty if there are none */
export function rowsOf<K extends ResourceKind>(document: PolicyDocument | undefined, kind: K): ResourceRowByKind[K][] {
    return ((document?.[kind] as ResourceRowByKind[K][] | undefined) ?? []).slice();
}

/** @returns a copy of the document with the rows of a category replaced; the rows must be of that category */
export function withRows(document: PolicyDocument, kind: ResourceKind, rows: readonly ResourceRow[]): PolicyDocument {
    const copy = deepClone(document);
    const cloned = deepClone([...rows]);
    switch (kind) {
        case 'files':
            copy.files = cloned as FilePermission[];
            break;
        case 'network':
            copy.network = cloned as NetworkPermission[];
            break;
        case 'commands':
            copy.commands = cloned as CommandPermission[];
            break;
        case 'threads':
            copy.threads = cloned as ThreadPermission[];
            break;
        case 'packages':
            copy.packages = cloned as PackagePermission[];
            break;
        default:
            break;
    }
    return copy;
}

/** Compares two values of the policy model, ignoring absent and empty fields like the server, which omits them. */
function isSameValue(first: unknown, second: unknown): boolean {
    return JSON.stringify(normalized(first)) === JSON.stringify(normalized(second));
}

function normalized(value: unknown): unknown {
    if (Array.isArray(value)) {
        return value.map(normalized);
    }
    if (value !== null && typeof value === 'object') {
        const result: Record<string, unknown> = {};
        for (const key of Object.keys(value).sort((first, second) => first.localeCompare(second))) {
            const entry = normalized((value as Record<string, unknown>)[key]);
            const isEmpty = entry === undefined || entry === null || (Array.isArray(entry) && entry.length === 0) || entry === '';
            if (!isEmpty) {
                result[key] = entry;
            }
        }
        return Object.keys(result).length ? result : undefined;
    }
    return value;
}

/**
 * The rows a category shows: the rows of the working document, each tagged new, changed or committed, then the committed rows the unsaved changes deleted,
 * so they can be restored.
 */
export function sourcedRows<K extends ResourceKind>(kind: K, base: PolicyDocument | undefined, working: PolicyDocument): SourcedRow<K>[] {
    const committed = new Map(rowsOf(base, kind).map((row) => [rowKey(kind, row), row]));
    const workingRows = rowsOf(working, kind);
    const workingKeys = new Set(workingRows.map((row) => rowKey(kind, row)));
    const ownRows: SourcedRow<K>[] = workingRows.map((row) => {
        const key = rowKey(kind, row);
        return { key, row, source: rowSource(committed.get(key), row) };
    });
    const removedRows: SourcedRow<K>[] = [...committed.entries()].filter(([key]) => !workingKeys.has(key)).map(([key, row]) => ({ key, row, source: RowSource.REMOVED }));
    return [...ownRows, ...removedRows];
}

/** @returns whether a row of the working document is new, changed or as committed */
function rowSource(committedRow: unknown, row: unknown): RowSource {
    if (committedRow === undefined) {
        return RowSource.NEW;
    }
    return isSameValue(committedRow, row) ? RowSource.COMMITTED : RowSource.CHANGED;
}

/** @returns how many rows of a category were added, changed or removed */
export function countRowChanges(kind: ResourceKind, base: PolicyDocument | undefined, working: PolicyDocument): number {
    const before = new Map(rowsOf(base, kind).map((row) => [rowKey(kind, row), row]));
    const after = new Map(rowsOf(working, kind).map((row) => [rowKey(kind, row), row]));
    let changes = 0;
    after.forEach((row, key) => {
        if (!before.has(key) || !isSameValue(before.get(key), row)) {
            changes++;
        }
    });
    before.forEach((_, key) => {
        if (!after.has(key)) {
            changes++;
        }
    });
    return changes;
}

/** @returns the entries that were added to and removed from a list */
export function listChanges(before: readonly string[], after: readonly string[]): { added: string[]; removed: string[] } {
    return { added: after.filter((entry) => !before.includes(entry)), removed: before.filter((entry) => !after.includes(entry)) };
}

/** @returns the fully qualified name of the test class of an entry of an assignment */
export function testClassOf(entry: string): string {
    const separator = entry.indexOf(TEST_CASE_SEPARATOR);
    return separator < 0 ? entry : entry.substring(0, separator);
}

/**
 * Assigns an entry again that was removed, without letting a whole test class and one of its test cases be assigned together.
 *
 * @returns the entries with the restored one
 */
export function withRestoredEntry(tests: readonly string[], entry: string): string[] {
    const testClass = testClassOf(entry);
    if (entry === testClass) {
        // A whole class stands for all of its test cases, so it replaces the entries of single ones; the server refuses both at once.
        return [...tests.filter((existing) => testClassOf(existing) !== testClass), entry];
    }
    return tests.includes(entry) || tests.includes(testClass) ? [...tests] : [...tests, entry];
}

/** @returns the test classes of the entries, each once, in their order */
export function classesOfTests(entries: readonly string[]): string[] {
    return [...new Set(entries.map(testClassOf))];
}

/**
 * The test classes a policy declares: the classes of its tests and its extra classes. Classes the committed document lists keep their position, so an
 * unchanged policy renders unchanged; new ones follow in alphabetical order.
 */
export function declaredTestClasses(previous: readonly string[], tests: readonly string[], extraClasses: readonly string[]): string[] {
    const declared = new Set([...classesOfTests(tests), ...extraClasses]);
    // A declaration of single test cases, e.g. pkg.Test#first, stays as it is while its class is still declared in no other way.
    const kept = previous.filter((testClass) => declared.has(testClass) || (testClass.includes(TEST_CASE_SEPARATOR) && declared.has(testClassOf(testClass))));
    const added = [...declared].filter((testClass) => !kept.includes(testClass)).sort((first, second) => first.localeCompare(second));
    return [...kept, ...added];
}

/** @returns the policy with other tests and extra classes; its document declares their classes */
export function withAssignment(policy: EditorPolicy, tests: readonly string[], extraClasses: readonly string[]): EditorPolicy {
    const working = policy.working ? cloneWith(policy.working, { testClasses: declaredTestClasses(policy.working.testClasses ?? [], tests, extraClasses) }) : undefined;
    return cloneWith(policy, { tests: [...tests], extraClasses: [...extraClasses], working });
}

/**
 * @returns the policy with the allowed resource accesses, the test behavior and the helper classes of an imported document. Its name, its assigned tests and the settings of the
 *          supervised code belong to the exercise, so they stay.
 */
export function withImported(policy: EditorPolicy, imported: PolicyDocument): EditorPolicy {
    if (!policy.working) {
        return policy;
    }
    const allowed = RESOURCE_KINDS.reduce((document, kind) => withRows(document, kind, rowsOf(imported, kind)), policy.working);
    const working = cloneWith(allowed, { testBehavior: imported.testBehavior });
    const classes = classesOfTests(policy.tests);
    const helpers = (imported.testClasses ?? []).filter((testClass) => !testClass.includes(TEST_CASE_SEPARATOR) && !classes.includes(testClass));
    return withAssignment(cloneWith(policy, { working }), policy.tests, helpers);
}

/** @returns the name shown for a committed policy */
function committedName(policy: EditorPolicy): string | undefined {
    return policy.file ? nameFromPath(policy.file.policyPath) : undefined;
}

/** Summarizes the unsaved changes of a policy; a read-only policy has none. */
export function summarizeChanges(policy: EditorPolicy): PolicyChangeSummary {
    const restrictionsByKind = { files: 0, network: 0, commands: 0, threads: 0, packages: 0 };
    const isNew = isNewPolicy(policy);
    if (!policy.working) {
        return { restrictions: 0, restrictionsByKind, testCases: 0, testClasses: 0, behavior: 0, renamed: 0, isNew, total: 0 };
    }
    const working = policy.working;
    for (const kind of RESOURCE_KINDS) {
        restrictionsByKind[kind] = countRowChanges(kind, policy.base, working);
    }
    const restrictions = RESOURCE_KINDS.reduce((sum, kind) => sum + restrictionsByKind[kind], 0);
    const tests = listChanges(policy.baseTests, policy.tests);
    const testClasses = listChanges(policy.baseExtraClasses, policy.extraClasses);
    const renamed = isNew || policy.name === committedName(policy) ? 0 : 1;
    const testCases = tests.added.length + tests.removed.length;
    const classChanges = testClasses.added.length + testClasses.removed.length;
    const behavior = countBehaviorChanges(policy.base?.testBehavior, working.testBehavior);
    const total = restrictions + testCases + classChanges + behavior + renamed + (isNew ? 1 : 0);
    return { restrictions, restrictionsByKind, testCases, testClasses: classChanges, behavior, renamed, isNew, total };
}

/** @returns whether the policy is not committed yet */
export function isNewPolicy(policy: EditorPolicy): boolean {
    return !policy.file;
}

/** @returns the policy as the editor starts it from a loaded file, without unsaved changes */
export function editorPolicyOf(file: PolicyFile): EditorPolicy {
    const tests = file.assignedTests ?? [];
    const classes = classesOfTests(tests);
    const extraClasses = (file.document?.testClasses ?? []).filter((testClass) => !testClass.includes(TEST_CASE_SEPARATOR) && !classes.includes(testClass));
    return {
        id: file.policyPath,
        file,
        base: file.document ? deepClone(file.document) : undefined,
        working: file.document ? deepClone(file.document) : undefined,
        baseTests: [...tests],
        tests: [...tests],
        baseExtraClasses: [...extraClasses],
        extraClasses: [...extraClasses],
        name: nameFromPath(file.policyPath),
    };
}

/** @returns whether a policy file holds the same content and is used by the same tests, so unsaved changes made to the one also apply to the other */
export function isSamePolicyFile(first: PolicyFile, second: PolicyFile | undefined): boolean {
    const tests = listChanges(first.assignedTests ?? [], second?.assignedTests ?? []);
    return second !== undefined && first.content !== undefined && first.content === second.content && !tests.added.length && !tests.removed.length;
}

/**
 * The end of every language configuration that checks the calls into the libraries students use while the tests run, which needs the Ares agent; like the
 * server, the editor counts each of them as scanning the libraries.
 */
const INSTRUMENTATION = '_INSTRUMENTATION';
/** The part of a language configuration that decides whether the libraries are scanned. */
const ANALYSIS_AND_WEAVING = /_(ARCHUNIT|WALA)_AND_(ASPECTJ|INSTRUMENTATION)$/;

/** @returns whether a policy scans the libraries students use */
export function scansLibraries(document: PolicyDocument | undefined): boolean {
    return document?.languageConfiguration?.endsWith(INSTRUMENTATION) ?? false;
}

/** @returns the document with library scanning switched on or off; one that already is as requested keeps its language configuration */
export function withScanning(document: PolicyDocument, on: boolean): PolicyDocument {
    if (scansLibraries(document) === on) {
        return document;
    }
    const languageConfiguration = document.languageConfiguration?.replace(ANALYSIS_AND_WEAVING, on ? '_WALA_AND_INSTRUMENTATION' : '_ARCHUNIT_AND_ASPECTJ');
    return cloneWith(document, { languageConfiguration });
}

/** @returns the file name of a new policy: its name in PascalCase with the YAML extension, e.g. {@code StressTests.yaml} for "Stress tests" */
export function policyFileName(name: string): string {
    const words = name
        .normalize('NFKD')
        .replace(/[^A-Za-z0-9 _-]/g, '')
        .split(/[\s_-]+/)
        .filter((word) => word.length > 0);
    if (!words.length) {
        return '';
    }
    return words.map((word) => word.charAt(0).toUpperCase() + word.slice(1)).join('') + POLICY_EXTENSION;
}

/** @returns a repository path without {@code .} parts and repeated separators, e.g. {@code test/A.yaml} for {@code ./test//A.yaml}, as the server names files */
export function normalizedPolicyPath(path: string): string {
    return path
        .split('/')
        .filter((part) => part !== '' && part !== '.')
        .join('/');
}

/**
 * @returns the path of a policy with a name: a committed policy keeps its path while its name is unchanged and is otherwise renamed in its directory; a
 *          new policy goes next to the first existing policy, or to the repository root
 */
export function policyPathFor(name: string, committedPath: string | undefined, existingPaths: readonly string[]): string {
    if (committedPath && name === nameFromPath(committedPath)) {
        return committedPath;
    }
    const fileName = policyFileName(name);
    if (!fileName) {
        return '';
    }
    const sibling = committedPath ?? existingPaths[0] ?? '';
    const slash = sibling.lastIndexOf('/');
    return slash >= 0 ? sibling.substring(0, slash + 1) + fileName : fileName;
}

/**
 * @returns the name shown for a committed policy, derived from its file name, e.g. "Security Policy" for {@code SecurityPolicy.yaml} and "Security Policy 2" for
 *          {@code SecurityPolicy2.yaml}, the file name of the second policy the editor adds
 */
export function nameFromPath(policyPath: string): string {
    const fileName = policyPath.substring(policyPath.lastIndexOf('/') + 1).replace(/\.ya?ml$/i, '');
    return fileName
        .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
        .replace(/([a-z])(\d)/g, '$1 $2')
        .replace(/[_-]+/g, ' ');
}

/** @returns the file name of a policy path */
export function fileNameOf(policyPath: string): string {
    return policyPath.substring(policyPath.lastIndexOf('/') + 1);
}

/**
 * Creates the document of a new policy.
 *
 * @param template  the document that shares the settings of the supervised code, usually the first committed policy
 * @param policyPath the path of the new policy
 * @param permitted the document whose allowed resource accesses the new policy starts with, usually the first policy as the editor shows it: test cases
 *                  moved to the new policy keep what they used before, and the instructor removes what they do not need; nothing is permitted without it
 */
export function newPolicyDocument(template: PolicyDocument | undefined, policyPath: string, permitted?: PolicyDocument): PolicyDocument {
    const empty: PolicyDocument = {
        policyPath,
        languageConfiguration: template?.languageConfiguration,
        supervisedPackage: template?.supervisedPackage,
        mainClass: template?.mainClass,
        testClasses: [],
    };
    return RESOURCE_KINDS.reduce((document, kind) => {
        const rows = rowsOf(permitted, kind);
        return rows.length ? withRows(document, kind, rows) : document;
    }, empty);
}
