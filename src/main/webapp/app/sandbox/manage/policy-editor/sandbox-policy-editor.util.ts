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
    /**
     * The test cases the unsaved changes remove while a newer commit assigns their whole class, e.g. pkg.T#a while it assigns pkg.T. The policy cannot hold
     * both, so the instructor decides which one applies; until then the changes cannot be saved. Absent if there is no such conflict.
     */
    assignmentConflicts?: AssignmentConflict[];
}

/** Test cases the unsaved changes remove while a newer commit assigns their whole class, see {@link EditorPolicy.assignmentConflicts}. */
export interface AssignmentConflict {
    /** The test class the newer commit assigns as a whole, e.g. pkg.T. */
    testClass: string;
    /** The test cases of the class the unsaved changes remove, e.g. pkg.T#a. */
    removedTestCases: string[];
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

/**
 * @returns the policy with other tests and extra classes; its document declares their classes. A conflict ends once the tests no longer assign its class as
 * a whole, e.g. because the instructor chose single test cases of it.
 */
export function withAssignment(policy: EditorPolicy, tests: readonly string[], extraClasses: readonly string[]): EditorPolicy {
    const working = policy.working ? cloneWith(policy.working, { testClasses: declaredTestClasses(policy.working.testClasses ?? [], tests, extraClasses) }) : undefined;
    const conflicts = policy.assignmentConflicts?.filter((conflict) => tests.includes(conflict.testClass));
    return cloneWith(policy, { tests: [...tests], extraClasses: [...extraClasses], working, assignmentConflicts: conflicts?.length ? conflicts : undefined });
}

/** @returns the policy that keeps the whole class of the conflict assigned, so the test cases the unsaved changes removed stay assigned */
export function withWholeClassKept(policy: EditorPolicy, testClass: string): EditorPolicy {
    const conflicts = policy.assignmentConflicts?.filter((conflict) => conflict.testClass !== testClass);
    return cloneWith(policy, { assignmentConflicts: conflicts?.length ? conflicts : undefined });
}

/**
 * Keeps the removal of a conflict: the class is assigned through its other test cases instead of as a whole, so the removed ones no longer use the policy.
 *
 * @param testCases the test cases of the class that can use a policy, from the test structure, e.g. pkg.T#a and pkg.T#b
 * @returns the tests of the policy afterwards
 */
export function withRemovalKept(tests: readonly string[], conflict: AssignmentConflict, testCases: readonly string[]): string[] {
    const kept = testCases.filter((entry) => !conflict.removedTestCases.includes(entry));
    return [...tests.filter((entry) => entry !== conflict.testClass), ...kept.filter((entry) => !tests.includes(entry))];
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
        return { restrictions: 0, restrictionsByKind, testCases: 0, testClasses: 0, renamed: 0, isNew, total: 0 };
    }
    const working = policy.working;
    for (const kind of RESOURCE_KINDS) {
        restrictionsByKind[kind] = countRowChanges(kind, policy.base, working);
    }
    const restrictions = RESOURCE_KINDS.reduce((sum, kind) => sum + restrictionsByKind[kind], 0);
    const tests = listChanges(policy.baseTests, policy.tests);
    const testClasses = listChanges(policy.baseExtraClasses, policy.extraClasses);
    const renamed = isNew || policy.name === committedName(policy) ? 0 : 1;
    // A removed test case whose whole class a newer commit assigns is an unsaved change until the instructor decides, even though the tests do not show it.
    const conflicts = (policy.assignmentConflicts ?? []).reduce((sum, conflict) => sum + conflict.removedTestCases.length, 0);
    const testCases = tests.added.length + tests.removed.length + conflicts;
    const classChanges = testClasses.added.length + testClasses.removed.length;
    return { restrictions, restrictionsByKind, testCases, testClasses: classChanges, renamed, isNew, total: restrictions + testCases + classChanges + renamed + (isNew ? 1 : 0) };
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

/**
 * Applies the unsaved changes made on top of one commit to the policy of a newer commit, so a reload keeps them: rows added, changed or removed by key, and
 * the tests and extra classes that were assigned or released. Where the newer commit changed the same thing, the unsaved change wins, and a whole test class
 * replaces the entries of its test cases. A test case the unsaved changes remove while the newer commit assigns its whole class is kept as an assignment
 * conflict, see {@link EditorPolicy.assignmentConflicts}. If the newer file cannot be edited here, the result is that read-only policy; the caller keeps the
 * unsaved changes as a new policy.
 */
export function rebasePolicy(policy: EditorPolicy, file: PolicyFile): EditorPolicy {
    const fresh = editorPolicyOf(file);
    if (!policy.base || !policy.working || !fresh.base) {
        return fresh;
    }
    const oldBase = policy.base;
    const working = policy.working;
    let result = deepClone(fresh.base);
    for (const kind of RESOURCE_KINDS) {
        const before = new Map(rowsOf(oldBase, kind).map((row) => [rowKey(kind, row), row]));
        const after = new Map(rowsOf(working, kind).map((row) => [rowKey(kind, row), row]));
        const rows = new Map(rowsOf(result, kind).map((row) => [rowKey(kind, row), row]));
        after.forEach((row, key) => {
            const committed = before.get(key);
            const current = rows.get(key);
            if (committed !== undefined && current !== undefined && !isSameValue(committed, row)) {
                // A row both the newer commit and the unsaved changes changed, e.g. one revoking Delete and the other granting Create, keeps the change of
                // each: only the fields changed here replace those of the newer commit.
                rows.set(key, withChangedFields(current, committed, row));
            } else if (committed === undefined || !isSameValue(committed, row)) {
                rows.set(key, row);
            }
        });
        before.forEach((_, key) => {
            if (!after.has(key)) {
                rows.delete(key);
            }
        });
        result = withRows(result, kind, [...rows.values()]);
    }
    // The test cases of a conflict of an earlier reload are still removed, e.g. once a newer commit assigns them one by one again.
    const testChanges = listChanges(policy.baseTests, policy.tests);
    const conflicting = (policy.assignmentConflicts ?? []).flatMap((conflict) => conflict.removedTestCases).filter((entry) => !testChanges.removed.includes(entry));
    const changes = { added: testChanges.added, removed: [...testChanges.removed, ...conflicting] };
    const tests = withoutCoveredTestCases(applyTestChanges(fresh.baseTests, changes));
    const extraClasses = applyListChanges(fresh.baseExtraClasses, listChanges(policy.baseExtraClasses, policy.extraClasses));
    const assignmentConflicts = conflictsOf(changes, tests);
    const rebased = cloneWith(fresh, {
        working: cloneWith(result, { policyPath: working.policyPath }),
        name: policy.name,
        assignmentConflicts: assignmentConflicts.length ? assignmentConflicts : undefined,
    });
    return withAssignment(rebased, tests, extraClasses);
}

/** @returns the row of the newer commit with the fields the unsaved changes changed since the committed row they started from */
function withChangedFields<T extends object>(current: T, committed: T, changed: T): T {
    const merged = deepClone(current) as Record<string, unknown>;
    const before = committed as Record<string, unknown>;
    const after = changed as Record<string, unknown>;
    for (const field of new Set([...Object.keys(before), ...Object.keys(after)])) {
        if (!isSameValue(before[field], after[field])) {
            if (after[field] === undefined) {
                delete merged[field];
            } else {
                merged[field] = deepClone(after[field]);
            }
        }
    }
    return merged as T;
}

/**
 * The test cases the unsaved changes remove while the rebased tests assign their whole class, e.g. pkg.T#a after a newer commit assigned pkg.T instead of
 * pkg.T#a and pkg.T#b. A class the instructor assigned as a whole is no conflict.
 */
function conflictsOf(changes: { added: string[]; removed: string[] }, tests: readonly string[]): AssignmentConflict[] {
    const byClass = new Map<string, string[]>();
    for (const entry of changes.removed.filter((removed) => removed.includes(TEST_CASE_SEPARATOR))) {
        const testClass = testClassOf(entry);
        if (tests.includes(testClass) && !changes.added.includes(testClass)) {
            byClass.set(testClass, [...(byClass.get(testClass) ?? []), entry]);
        }
    }
    return [...byClass.entries()].map(([testClass, removedTestCases]) => ({ testClass, removedTestCases }));
}

/** @returns the entries without the test cases of a class that is assigned as a whole, which the server refuses together with it */
function withoutCoveredTestCases(tests: readonly string[]): string[] {
    return tests.filter((entry) => !entry.includes(TEST_CASE_SEPARATOR) || !tests.includes(testClassOf(entry)));
}

/**
 * Applies released and assigned tests like {@link applyListChanges}. Releasing a whole class also releases its test cases, also those that the newer commit
 * assigns one by one instead of the class, e.g. {@code pkg.T#first} and {@code pkg.T#second} instead of {@code pkg.T}, so the release is not lost.
 */
function applyTestChanges(tests: readonly string[], changes: { added: string[]; removed: string[] }): string[] {
    const releasedClasses = new Set(changes.removed.filter((entry) => !entry.includes(TEST_CASE_SEPARATOR)));
    const withoutReleasedTestCases = tests.filter((entry) => !entry.includes(TEST_CASE_SEPARATOR) || !releasedClasses.has(testClassOf(entry)));
    return applyListChanges(withoutReleasedTestCases, changes);
}

function applyListChanges(list: readonly string[], changes: { added: string[]; removed: string[] }): string[] {
    const result = list.filter((entry) => !changes.removed.includes(entry));
    changes.added.filter((entry) => !result.includes(entry)).forEach((entry) => result.push(entry));
    return result;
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

/** One line of a side of the diff. */
interface DiffLine {
    number: number;
    text: string;
}

/** One row of the side-by-side diff of the review. */
export type DiffRow =
    | { kind: 'same'; left: DiffLine; right: DiffLine }
    | { kind: 'removed'; left: DiffLine }
    | { kind: 'added'; right: DiffLine }
    | { kind: 'changed'; left: DiffLine; right: DiffLine }
    | { kind: 'collapsed'; count: number };

/** The number of unchanged lines kept around each change; longer unchanged runs collapse. */
const DIFF_CONTEXT = 1;

/**
 * The most cells of the table of the longest common subsequence, which bounds the memory. A larger changed part is compared line by line at the same
 * positions instead, so an edit that keeps the number of lines still shows exactly; one that inserts or removes lines in it shows the lines after it as changed.
 */
const MAX_DIFF_CELLS = 1_000_000;

/**
 * Computes a side-by-side line diff. The unchanged lines at the start and the end are matched first; the part between them is diffed with the longest
 * common subsequence if its table stays within {@link MAX_DIFF_CELLS}, so even a large policy with a small edit needs little memory. A removed line directly
 * followed by an added one is shown as changed, in one row. Unchanged runs are collapsed except for {@link DIFF_CONTEXT} lines next to a change.
 */
export function diffLines(before: string, after: string): DiffRow[] {
    const left = splitLines(before);
    const right = splitLines(after);
    let start = 0;
    while (start < left.length && start < right.length && left[start] === right[start]) {
        start++;
    }
    let leftEnd = left.length;
    let rightEnd = right.length;
    while (leftEnd > start && rightEnd > start && left[leftEnd - 1] === right[rightEnd - 1]) {
        leftEnd--;
        rightEnd--;
    }
    const rows: DiffRow[] = [];
    for (let index = 0; index < start; index++) {
        rows.push({ kind: 'same', left: { number: index + 1, text: left[index] }, right: { number: index + 1, text: right[index] } });
    }
    diffMiddle(left.slice(start, leftEnd), right.slice(start, rightEnd), start, rows);
    for (let offset = 0; offset < left.length - leftEnd; offset++) {
        const i = leftEnd + offset;
        const j = rightEnd + offset;
        rows.push({ kind: 'same', left: { number: i + 1, text: left[i] }, right: { number: j + 1, text: right[j] } });
    }
    return collapseUnchanged(pairChanges(rows));
}

/** Appends the rows of the changed part between the unchanged start and end; both sides of it begin at the line index {@code start}. */
function diffMiddle(left: string[], right: string[], start: number, rows: DiffRow[]): void {
    if ((left.length + 1) * (right.length + 1) > MAX_DIFF_CELLS) {
        diffByPosition(left, right, start, rows);
    } else {
        diffByCommonLines(left, right, start, rows);
    }
}

/** Compares the lines position by position, for a change too large for the table of {@link diffByCommonLines}. */
function diffByPosition(left: string[], right: string[], start: number, rows: DiffRow[]): void {
    for (let k = 0; k < Math.max(left.length, right.length); k++) {
        if (k < left.length && k < right.length && left[k] === right[k]) {
            rows.push({ kind: 'same', left: { number: start + k + 1, text: left[k] }, right: { number: start + k + 1, text: right[k] } });
            continue;
        }
        if (k < left.length) {
            rows.push({ kind: 'removed', left: { number: start + k + 1, text: left[k] } });
        }
        if (k < right.length) {
            rows.push({ kind: 'added', right: { number: start + k + 1, text: right[k] } });
        }
    }
}

/** Keeps the longest common subsequence of lines and marks the others as removed or added. */
function diffByCommonLines(left: string[], right: string[], start: number, rows: DiffRow[]): void {
    const width = right.length + 1;
    const lengths = new Uint32Array((left.length + 1) * width);
    for (let i = left.length - 1; i >= 0; i--) {
        for (let j = right.length - 1; j >= 0; j--) {
            lengths[i * width + j] = left[i] === right[j] ? lengths[(i + 1) * width + j + 1] + 1 : Math.max(lengths[(i + 1) * width + j], lengths[i * width + j + 1]);
        }
    }
    let i = 0;
    let j = 0;
    while (i < left.length || j < right.length) {
        if (i < left.length && j < right.length && left[i] === right[j]) {
            rows.push({ kind: 'same', left: { number: start + i + 1, text: left[i] }, right: { number: start + j + 1, text: right[j] } });
            i++;
            j++;
        } else if (j < right.length && (i === left.length || lengths[i * width + j + 1] >= lengths[(i + 1) * width + j])) {
            rows.push({ kind: 'added', right: { number: start + j + 1, text: right[j] } });
            j++;
        } else {
            rows.push({ kind: 'removed', left: { number: start + i + 1, text: left[i] } });
            i++;
        }
    }
}

function splitLines(text: string): string[] {
    if (!text) {
        return [];
    }
    const lines = text.split('\n');
    return lines.at(-1) === '' ? lines.slice(0, -1) : lines;
}

/** Pairs the removed and the added lines of each run of changes, line by line, so a changed line shows in one row. */
function pairChanges(rows: DiffRow[]): DiffRow[] {
    const result: DiffRow[] = [];
    let index = 0;
    while (index < rows.length) {
        const removed: DiffLine[] = [];
        const added: DiffLine[] = [];
        while (index < rows.length && (rows[index].kind === 'removed' || rows[index].kind === 'added')) {
            const row = rows[index];
            if (row.kind === 'removed') {
                removed.push(row.left);
            } else if (row.kind === 'added') {
                added.push(row.right);
            }
            index++;
        }
        const paired = Math.min(removed.length, added.length);
        for (let k = 0; k < paired; k++) {
            result.push({ kind: 'changed', left: removed[k], right: added[k] });
        }
        removed.slice(paired).forEach((line) => result.push({ kind: 'removed', left: line }));
        added.slice(paired).forEach((line) => result.push({ kind: 'added', right: line }));
        if (!removed.length && !added.length) {
            result.push(rows[index]);
            index++;
        }
    }
    return result;
}

function collapseUnchanged(rows: DiffRow[]): DiffRow[] {
    const isChange = rows.map((row) => row.kind !== 'same');
    const keep = rows.map((_, index) => {
        for (let offset = -DIFF_CONTEXT; offset <= DIFF_CONTEXT; offset++) {
            if (isChange[index + offset]) {
                return true;
            }
        }
        return false;
    });
    const result: DiffRow[] = [];
    let collapsed = 0;
    rows.forEach((row, index) => {
        if (keep[index]) {
            if (collapsed) {
                result.push({ kind: 'collapsed', count: collapsed });
                collapsed = 0;
            }
            result.push(row);
        } else {
            collapsed++;
        }
    });
    if (collapsed) {
        result.push({ kind: 'collapsed', count: collapsed });
    }
    return result;
}

/** @returns how many lines a diff adds and removes; a changed line counts once for each */
export function diffStats(rows: DiffRow[]): { added: number; removed: number } {
    let added = 0;
    let removed = 0;
    for (const row of rows) {
        if (row.kind === 'added' || row.kind === 'changed') {
            added++;
        }
        if (row.kind === 'removed' || row.kind === 'changed') {
            removed++;
        }
    }
    return { added, removed };
}

/** @returns the 1-based numbers of the lines of the new text that a change added or changed */
export function changedLineNumbers(before: string | undefined, after: string): Set<number> {
    if (before === undefined) {
        return new Set(splitLines(after).map((_, index) => index + 1));
    }
    if (before === after) {
        return new Set<number>();
    }
    const numbers = new Set<number>();
    for (const row of diffLines(before, after)) {
        if (row.kind === 'added' || row.kind === 'changed') {
            numbers.add(row.right.number);
        }
    }
    return numbers;
}
