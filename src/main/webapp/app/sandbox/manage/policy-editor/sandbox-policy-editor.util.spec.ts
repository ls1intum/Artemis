import { describe, expect, it } from 'vitest';

import { PolicyDocument, PolicyFile, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import {
    RowSource,
    changedLineNumbers,
    classesOfTests,
    countKey,
    declaredTestClasses,
    diffLines,
    diffStats,
    editorPolicyOf,
    fileNameOf,
    joinArguments,
    nameFromPath,
    newPolicyDocument,
    normalizedPolicyPath,
    policyFileName,
    policyPathFor,
    rebasePolicy,
    rowKey,
    sourcedRows,
    splitArguments,
    summarizeChanges,
    testClassOf,
    withAssignment,
    withRemovalKept,
    withRestoredEntry,
    withRows,
    withWholeClassKept,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

const DOCUMENT: PolicyDocument = {
    policyPath: 'SecurityPolicy.yaml',
    languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ',
    supervisedPackage: 'de.example',
    mainClass: 'de.example.Main',
    testClasses: ['de.example.SortingTest', 'de.example.Helper'],
    files: [
        { path: 'data/input.txt', read: true, overwrite: false, create: false, execute: false, delete: false },
        { path: 'logs/', read: false, overwrite: true, create: true, execute: false, delete: false },
    ],
    threads: [{ threadClass: 'java.lang.Thread', maxThreads: 1 }],
};

const FILE: PolicyFile = {
    policyPath: 'SecurityPolicy.yaml',
    content: 'thisPolicyFileCompliesToThePolicyVersion: 1\n',
    document: DOCUMENT,
    assignedTests: ['de.example.SortingTest'],
};

describe('sandbox-policy-editor.util', () => {
    it('names a count of exactly one in the singular and every other count in the plural', () => {
        expect([0, 1, 2].map((count) => countKey('changes', count))).toEqual(['changes.other', 'changes.one', 'changes.other']);
    });

    it('tags each row as committed, new, changed or removed', () => {
        const working = withRows(DOCUMENT, 'files', [
            { path: 'data/input.txt', read: true, overwrite: true, create: false, execute: false, delete: false },
            { path: 'tmp/', read: true, overwrite: false, create: false, execute: false, delete: false },
        ]);

        expect(sourcedRows('files', DOCUMENT, working).map((row) => [row.key, row.source])).toEqual([
            ['data/input.txt', RowSource.CHANGED],
            ['tmp/', RowSource.NEW],
            ['logs/', RowSource.REMOVED],
        ]);
        expect(sourcedRows('threads', DOCUMENT, DOCUMENT).map((row) => row.source)).toEqual([RowSource.COMMITTED]);
        // Every row of a new policy is new.
        expect(sourcedRows('threads', undefined, DOCUMENT).map((row) => row.source)).toEqual([RowSource.NEW]);
        // The document the rows were replaced in stays as it was.
        expect(DOCUMENT.files).toHaveLength(2);
    });

    it('identifies a row by what it permits access to', () => {
        expect(rowKey('files', { path: 'data/', read: true, overwrite: false, create: false, execute: false, delete: false })).toBe('data/');
        expect(rowKey('network', { host: 'localhost', port: 8080, open: true, send: false, receive: false })).toBe('localhost:8080');
        expect(rowKey('commands', { command: 'echo', arguments: ['hello world', 'x'] })).toBe('echo "hello world" x');
        expect(rowKey('commands', { command: 'ls' })).toBe('ls');
        expect(rowKey('threads', { threadClass: 'java.lang.Thread', maxThreads: 2 })).toBe('java.lang.Thread');
        expect(rowKey('packages', { packageName: 'org.apache.commons' })).toBe('org.apache.commons');
    });

    it('writes the arguments of a command so that they read back the same', () => {
        const argumentList = ['-n', 'hello world', 'say "hi"', String.raw`C:\temp`, '', String.raw`\d+`];

        const text = joinArguments(argumentList);

        expect(text).toBe(String.raw`-n "hello world" "say \"hi\"" "C:\\temp" "" "\\d+"`);
        expect(splitArguments(text)).toEqual(argumentList);
        expect(splitArguments('  one   two  ')).toEqual(['one', 'two']);
        expect(splitArguments(String.raw`a\ b`)).toEqual(['a b']);
        // A backslash before any other character belongs to the argument.
        expect(splitArguments(String.raw`grep \d+`)).toEqual(['grep', String.raw`\d+`]);
        expect(splitArguments('')).toEqual([]);
        expect(splitArguments('"open')).toBeUndefined();
    });

    it('reads a committed policy with its tests and the classes no test needs', () => {
        const policy = editorPolicyOf(FILE);

        expect(policy.id).toBe('SecurityPolicy.yaml');
        expect(policy.name).toBe('Security Policy');
        expect(policy.tests).toEqual(['de.example.SortingTest']);
        expect(policy.extraClasses).toEqual(['de.example.Helper']);
        expect(summarizeChanges(policy).total).toBe(0);
        // A declaration of single test cases is no extra class.
        const singleCases = editorPolicyOf({ ...FILE, document: { ...DOCUMENT, testClasses: ['de.example.SortingTest#first'] }, assignedTests: [] });
        expect(singleCases.extraClasses).toEqual([]);
    });

    it('reads a policy without a document and without tests as read-only, with no changes to count', () => {
        const policy = editorPolicyOf({ policyPath: 'policies/Broken.yaml', readOnlyReason: 'YAML_ERROR' });

        expect(policy.working).toBeUndefined();
        expect(policy.tests).toEqual([]);
        expect(policy.name).toBe('Broken');
        expect(summarizeChanges(policy)).toEqual(expect.objectContaining({ total: 0, isNew: false }));
    });

    it('declares the classes of the assigned tests and the extra classes, keeping the committed order', () => {
        expect(declaredTestClasses(['de.b.B', 'de.a.A'], ['de.a.A#test', 'de.c.C'], ['de.b.B'])).toEqual(['de.b.B', 'de.a.A', 'de.c.C']);
        expect(classesOfTests(['de.a.A#one', 'de.a.A#two', 'de.b.B'])).toEqual(['de.a.A', 'de.b.B']);
        // A declaration of single test cases stays while its class is declared.
        expect(declaredTestClasses(['de.a.A#one'], ['de.a.A#one', 'de.b.B'], [])).toEqual(['de.a.A#one', 'de.a.A', 'de.b.B']);
        expect(declaredTestClasses(['de.a.A#one'], ['de.b.B'], [])).toEqual(['de.b.B']);
        expect(testClassOf('de.a.A#one')).toBe('de.a.A');
        expect(testClassOf('de.a.A')).toBe('de.a.A');
    });

    it('counts every kind of unsaved change', () => {
        const policy = editorPolicyOf(FILE);
        const assigned = withAssignment(policy, ['de.example.SortingTest#testBubbleSort', 'de.example.StressTest'], []);
        const changed = { ...assigned, name: 'Stress Tests', working: withRows(assigned.working!, 'packages', [{ packageName: 'org.apache.commons' }]) };

        const summary = summarizeChanges(changed);

        expect(summary.restrictions).toBe(1);
        expect(summary.restrictionsByKind.packages).toBe(1);
        expect(summary.testCases).toBe(3);
        expect(summary.testClasses).toBe(1);
        expect(summary.renamed).toBe(1);
        expect(summary.isNew).toBe(false);
        expect(summary.total).toBe(6);
        expect(changed.working.testClasses).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        // The assignment leaves the policy it started from unchanged.
        expect(policy.tests).toEqual(['de.example.SortingTest']);
    });

    it('counts a new policy once for itself, besides its rows and tests', () => {
        const document = newPolicyDocument(DOCUMENT, 'StressTests.yaml');
        const policy = withAssignment(
            {
                id: 'new-1',
                working: withRows(document, 'threads', [{ threadClass: 'java.lang.Thread', maxThreads: 4 }]),
                baseTests: [],
                tests: [],
                baseExtraClasses: [],
                extraClasses: [],
                name: 'Stress Tests',
            },
            ['de.example.StressTest'],
            [],
        );

        const summary = summarizeChanges(policy);

        expect(summary).toEqual(expect.objectContaining({ isNew: true, restrictions: 1, testCases: 1, renamed: 0, total: 3 }));
    });

    it('starts a new policy with the settings of the supervised code and nothing permitted', () => {
        expect(newPolicyDocument(DOCUMENT, 'policies/Stress.yaml')).toEqual({
            policyPath: 'policies/Stress.yaml',
            languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ',
            supervisedPackage: 'de.example',
            mainClass: 'de.example.Main',
            testClasses: [],
        });
        expect(newPolicyDocument(undefined, 'Stress.yaml')).toEqual(expect.objectContaining({ policyPath: 'Stress.yaml', testClasses: [], supervisedPackage: undefined }));
    });

    it('starts a new policy with the resource accesses of another policy, as copies', () => {
        const document = newPolicyDocument(DOCUMENT, 'Stress.yaml', DOCUMENT);

        expect(document).toEqual(expect.objectContaining({ policyPath: 'Stress.yaml', testClasses: [], files: DOCUMENT.files, threads: DOCUMENT.threads }));
        expect(document.network).toBeUndefined();
        // Changing a row of the new policy leaves the policy it started from unchanged.
        document.files![0].read = false;
        expect(DOCUMENT.files![0].read).toBe(true);
    });

    it('restores an entry without assigning a whole class together with one of its test cases', () => {
        expect(withRestoredEntry(['de.a.A#one', 'de.a.A#two', 'de.b.B'], 'de.a.A')).toEqual(['de.b.B', 'de.a.A']);
        expect(withRestoredEntry(['de.a.A'], 'de.a.A#one')).toEqual(['de.a.A']);
        expect(withRestoredEntry(['de.a.A#one'], 'de.a.A#one')).toEqual(['de.a.A#one']);
        expect(withRestoredEntry(['de.a.A#two'], 'de.a.A#one')).toEqual(['de.a.A#two', 'de.a.A#one']);
    });

    it('derives file names and paths from names', () => {
        expect(policyFileName('Stress tests')).toBe('StressTests.yaml');
        expect(policyFileName('stress_tests-v2')).toBe('StressTestsV2.yaml');
        expect(policyFileName('  ')).toBe('');
        expect(nameFromPath('policies/StressTests.yaml')).toBe('Stress Tests');
        expect(nameFromPath('own_tests.yml')).toBe('own tests');
        // The name of a numbered policy survives the round trip through its file name, also after reloading the editor.
        expect(nameFromPath(policyFileName('Security Policy 2'))).toBe('Security Policy 2');
        expect(nameFromPath('StressTestsV2.yaml')).toBe('Stress Tests V2');
        expect(nameFromPath('Java17Tests.yaml')).toBe('Java 17 Tests');
        expect(fileNameOf('policies/StressTests.yaml')).toBe('StressTests.yaml');
        expect(fileNameOf('StressTests.yaml')).toBe('StressTests.yaml');
        expect(policyPathFor('Security Policy', 'policies/SecurityPolicy.yaml', [])).toBe('policies/SecurityPolicy.yaml');
        expect(policyPathFor('Stress', 'policies/SecurityPolicy.yaml', [])).toBe('policies/Stress.yaml');
        expect(policyPathFor('Stress', undefined, ['test/SecurityPolicy.yaml'])).toBe('test/Stress.yaml');
        expect(policyPathFor('Stress', undefined, [])).toBe('Stress.yaml');
        expect(policyPathFor('', undefined, ['test/SecurityPolicy.yaml'])).toBe('');
    });

    it('reads the server answer with every field of a row set', () => {
        const loaded = toLoadedPolicies({
            lastCommit: { hash: 'abc' },
            policies: [
                {
                    policyPath: 'SecurityPolicy.yaml',
                    document: {
                        policyPath: 'SecurityPolicy.yaml',
                        files: [{ path: 'data/', read: true }],
                        network: [{ host: 'localhost' }],
                        commands: [{ command: 'ls' }],
                        threads: [{ threadClass: 'java.lang.Thread' }],
                        packages: [{}],
                    },
                },
                {},
            ],
            newPolicyTemplate: { supervisedPackage: 'de.example' },
        });

        const document = loaded.policies![0].document!;
        expect(document.files).toEqual([{ path: 'data/', read: true, overwrite: false, create: false, execute: false, delete: false }]);
        expect(document.network).toEqual([{ host: 'localhost', port: 0, open: false, send: false, receive: false }]);
        expect(document.commands).toEqual([{ command: 'ls', arguments: [] }]);
        expect(document.threads).toEqual([{ threadClass: 'java.lang.Thread', maxThreads: 0 }]);
        expect(document.packages).toEqual([{ packageName: '' }]);
        expect(loaded.policies![1]).toEqual({ policyPath: '', document: undefined });
        expect(loaded.newPolicyTemplate).toEqual(expect.objectContaining({ policyPath: '', supervisedPackage: 'de.example' }));
        expect(loaded.lastCommit).toEqual({ hash: 'abc' });
    });

    it('keeps the unsaved changes when rebasing onto a newer commit', () => {
        const policy = withAssignment(editorPolicyOf(FILE), ['de.example.SortingTest', 'de.example.StressTest'], ['de.example.Helper']);
        const edited = { ...policy, working: withRows(policy.working!, 'packages', [{ packageName: 'org.apache.commons' }]) };
        const newer: PolicyFile = {
            ...FILE,
            document: {
                ...DOCUMENT,
                supervisedPackage: 'de.other',
                threads: [],
                files: [...DOCUMENT.files!, { path: 'new/', read: true, overwrite: false, create: false, execute: false, delete: false }],
            },
        };

        const rebased = rebasePolicy(edited, newer);

        // The newer commit wins where the unsaved changes changed nothing, and the unsaved changes win where they did.
        expect(rebased.working?.supervisedPackage).toBe('de.other');
        expect(rebased.working?.threads).toEqual([]);
        expect(rebased.working?.files?.map((file) => file.path)).toEqual(['data/input.txt', 'logs/', 'new/']);
        expect(rebased.working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(rebased.tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        expect(rebased.baseTests).toEqual(['de.example.SortingTest']);
        expect(rebased.base?.supervisedPackage).toBe('de.other');
        expect(summarizeChanges(rebased).total).toBe(2);
    });

    it('applies a removed and a changed row of the unsaved changes to the newer commit', () => {
        const policy = editorPolicyOf(FILE);
        const edited = {
            ...policy,
            working: withRows(policy.working!, 'files', [{ path: 'data/input.txt', read: true, overwrite: true, create: false, execute: false, delete: false }]),
        };

        const rebased = rebasePolicy(edited, { ...FILE, document: { ...DOCUMENT, threads: [{ threadClass: 'java.lang.Thread', maxThreads: 3 }] } });

        expect(rebased.working?.files).toEqual([{ path: 'data/input.txt', read: true, overwrite: true, create: false, execute: false, delete: false }]);
        expect(rebased.working?.threads).toEqual([{ threadClass: 'java.lang.Thread', maxThreads: 3 }]);
    });

    it('names a path like the server, without . parts and repeated separators', () => {
        expect(normalizedPolicyPath('./test/Policy2.yaml')).toBe('test/Policy2.yaml');
        expect(normalizedPolicyPath('test/./policies//A.yaml')).toBe('test/policies/A.yaml');
        expect(normalizedPolicyPath('A.yaml')).toBe('A.yaml');
    });

    it('keeps the change of the newer commit to a row whose other permission the unsaved changes changed', () => {
        const policy = editorPolicyOf(FILE);
        // The unsaved changes grant Delete on logs/ while the newer commit revokes Create on it.
        const edited = {
            ...policy,
            working: withRows(policy.working!, 'files', [DOCUMENT.files![0], { path: 'logs/', read: false, overwrite: true, create: true, execute: false, delete: true }]),
        };
        const newer: PolicyFile = {
            ...FILE,
            document: { ...DOCUMENT, files: [DOCUMENT.files![0], { path: 'logs/', read: false, overwrite: true, create: false, execute: false, delete: false }] },
        };

        const rebased = rebasePolicy(edited, newer);

        expect(rebased.working?.files?.[1]).toEqual({ path: 'logs/', read: false, overwrite: true, create: false, execute: false, delete: true });
        expect(summarizeChanges(rebased).total).toBe(1);
    });

    it('returns the newer policy as it is when it or the unsaved one cannot be edited', () => {
        const policy = withAssignment(editorPolicyOf(FILE), ['de.example.StressTest'], []);
        const broken: PolicyFile = { policyPath: FILE.policyPath, content: 'policy: [', readOnlyReason: 'YAML_ERROR' };

        expect(rebasePolicy(policy, broken).working).toBeUndefined();
        expect(rebasePolicy(editorPolicyOf(broken), FILE).tests).toEqual(['de.example.SortingTest']);
    });

    it('lets a whole class assigned by the newer commit replace the test cases assigned in the unsaved changes', () => {
        const policy = withAssignment(editorPolicyOf(FILE), ['de.example.SortingTest', 'de.example.StressTest#second'], []);
        const newer: PolicyFile = { ...FILE, assignedTests: ['de.example.SortingTest', 'de.example.StressTest'] };

        expect(rebasePolicy(policy, newer).tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
    });

    it('keeps the release of a whole class when the newer commit assigns its test cases one by one', () => {
        const policy = editorPolicyOf({ ...FILE, assignedTests: ['de.example.SortingTest', 'de.example.StressTest'] });
        const released = withAssignment(policy, ['de.example.StressTest'], []);
        const newer: PolicyFile = { ...FILE, assignedTests: ['de.example.SortingTest#first', 'de.example.SortingTest#second', 'de.example.StressTest'] };

        const rebased = rebasePolicy(released, newer);

        expect(rebased.tests).toEqual(['de.example.StressTest']);
        expect(summarizeChanges(rebased).testCases).toBe(2);
        // A test case kept in the unsaved changes stays, and the newer commit still assigning the whole class is released as before.
        const narrowed = withAssignment(policy, ['de.example.SortingTest#first', 'de.example.StressTest'], []);
        expect(rebasePolicy(narrowed, newer).tests).toEqual(['de.example.StressTest', 'de.example.SortingTest#first']);
        expect(rebasePolicy(released, { ...FILE, assignedTests: ['de.example.SortingTest', 'de.example.StressTest'] }).tests).toEqual(['de.example.StressTest']);
    });

    it('keeps a test case removed while the newer commit assigns its whole class as an assignment conflict until the instructor decides', () => {
        const policy = editorPolicyOf({ ...FILE, assignedTests: ['de.example.SortingTest#first', 'de.example.SortingTest#second'] });
        const removed = withAssignment(policy, ['de.example.SortingTest#second'], policy.extraClasses);
        const newer: PolicyFile = { ...FILE, assignedTests: ['de.example.SortingTest'] };

        const rebased = rebasePolicy(removed, newer);

        const conflict = { testClass: 'de.example.SortingTest', removedTestCases: ['de.example.SortingTest#first'] };
        expect(rebased.tests).toEqual(['de.example.SortingTest']);
        expect(rebased.assignmentConflicts).toEqual([conflict]);
        // The removal is still an unsaved change, although the whole class assigns the test case again.
        expect(summarizeChanges(rebased).total).toBe(1);
        // Another reload keeps the conflict while the class is assigned as a whole, and removes the test case again once it is assigned on its own.
        expect(rebasePolicy(rebased, { ...FILE, assignedTests: ['de.example.SortingTest', 'de.example.StressTest'] }).assignmentConflicts).toEqual([conflict]);
        const split = rebasePolicy(rebased, { ...FILE, assignedTests: ['de.example.SortingTest#first', 'de.example.SortingTest#second'] });
        expect(split.tests).toEqual(['de.example.SortingTest#second']);
        expect(split.assignmentConflicts).toBeUndefined();
        // A class the instructor assigned as a whole after removing one of its test cases is no conflict.
        const wholeAgain = withAssignment(removed, ['de.example.SortingTest'], policy.extraClasses);
        expect(rebasePolicy(wholeAgain, newer).assignmentConflicts).toBeUndefined();

        // Keeping the whole class ends the conflict without changing the tests.
        const keptClass = withWholeClassKept(rebased, 'de.example.SortingTest');
        expect(keptClass.assignmentConflicts).toBeUndefined();
        expect(summarizeChanges(keptClass).total).toBe(0);
        expect(
            withWholeClassKept({ ...rebased, assignmentConflicts: [conflict, { testClass: 'de.example.StressTest', removedTestCases: [] }] }, 'de.example.SortingTest')
                .assignmentConflicts,
        ).toEqual([{ testClass: 'de.example.StressTest', removedTestCases: [] }]);
        // Keeping the removal assigns the other test cases of the class one by one, which ends the conflict as well.
        const tests = withRemovalKept(rebased.tests, conflict, ['de.example.SortingTest#first', 'de.example.SortingTest#second', 'de.example.SortingTest#third']);
        expect(tests).toEqual(['de.example.SortingTest#second', 'de.example.SortingTest#third']);
        expect(withAssignment(rebased, tests, rebased.extraClasses).assignmentConflicts).toBeUndefined();
    });

    it('diffs two files side by side and collapses unchanged lines', () => {
        const before = 'a\nb\nc\nd\ne\nf\n';
        const after = 'a\nb\nc\nd\nE\nf\ng\n';

        const rows = diffLines(before, after);

        expect(rows[0]).toEqual({ kind: 'collapsed', count: 3 });
        expect(rows.find((row) => row.kind === 'changed')).toEqual({ kind: 'changed', left: { number: 5, text: 'e' }, right: { number: 5, text: 'E' } });
        expect(diffStats(rows)).toEqual({ added: 2, removed: 1 });
        expect(diffLines('', 'a\n')).toEqual([{ kind: 'added', right: { number: 1, text: 'a' } }]);
        expect(diffLines('a\nb\n', 'b\n')).toEqual([
            { kind: 'removed', left: { number: 1, text: 'a' } },
            { kind: 'same', left: { number: 2, text: 'b' }, right: { number: 1, text: 'b' } },
        ]);
    });

    it('diffs a large policy with a small edit and bounds a large changed part', () => {
        const lines = Array.from({ length: 10_000 }, (_, index) => `  - "entry${index}"`);
        const edited = lines.map((line, index) => (index === 5_000 ? '  - "changed"' : line));

        const rows = diffLines(lines.join('\n'), edited.join('\n'));
        expect(rows.filter((row) => row.kind === 'changed')).toEqual([
            { kind: 'changed', left: { number: 5_001, text: '  - "entry5000"' }, right: { number: 5_001, text: '  - "changed"' } },
        ]);
        expect(diffStats(rows)).toEqual({ added: 1, removed: 1 });

        const replaced = diffLines(lines.join('\n'), lines.map((line) => line + '!').join('\n'));
        expect(diffStats(replaced)).toEqual({ added: 10_000, removed: 10_000 });

        // Beyond the bound, the lines are compared at the same positions, so two edits of the first and the last line count as two changed lines.
        const ends = lines.map((line, index) => (index === 0 || index === lines.length - 1 ? line + '!' : line));
        const endsAndMiddle = ends.map((line, index) => (index === 5_000 ? line + '?' : line));
        expect(diffStats(diffLines(lines.join('\n'), endsAndMiddle.join('\n')))).toEqual({ added: 3, removed: 3 });
        // A changed part of different lengths beyond the bound shows the extra lines as added.
        const longer = [...lines.slice(0, 1), ...lines.slice(1, -1).map((line) => line + '!'), 'extra', ...lines.slice(-1)];
        expect(diffStats(diffLines(lines.join('\n'), longer.join('\n')))).toEqual({ added: 9_999, removed: 9_998 });
    });

    it('names the lines of the new text that a change added or changed', () => {
        expect(changedLineNumbers(undefined, 'a\nb\n')).toEqual(new Set([1, 2]));
        expect(changedLineNumbers('a\nb\n', 'a\nb\n')).toEqual(new Set());
        expect(changedLineNumbers('a\nb\n', 'a\nB\nc\n')).toEqual(new Set([2, 3]));
    });
});
