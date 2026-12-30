import { describe, expect, it } from 'vitest';

import { PolicyDocument, PolicyFile, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import {
    RowSource,
    classesOfTests,
    countKey,
    declaredTestClasses,
    editorPolicyOf,
    fileNameOf,
    joinArguments,
    nameFromPath,
    newPolicyDocument,
    policyFileName,
    policyPathFor,
    rowKey,
    sourcedRows,
    splitArguments,
    summarizeChanges,
    testClassOf,
    withAssignment,
    withImported,
    withRestoredEntry,
    withRows,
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

    it('takes over the accesses and helpers of an imported policy and keeps what belongs to the exercise', () => {
        const policy = editorPolicyOf({
            policyPath: 'SecurityPolicy.yaml',
            document: {
                policyPath: 'SecurityPolicy.yaml',
                languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ',
                supervisedPackage: 'de.example',
                testClasses: ['de.example.SortingTest', 'de.example.OldHelper'],
                packages: [{ packageName: 'java.text' }],
            },
            assignedTests: ['de.example.SortingTest'],
        });

        const imported = withImported(policy, {
            policyPath: '',
            languageConfiguration: 'JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ',
            supervisedPackage: 'de.other',
            testClasses: ['de.example.SortingTest', 'de.example.Helper', 'de.example.MathTest#adds'],
            packages: [{ packageName: 'java.util' }],
            testBehavior: { timeout: { limit: '2 SECONDS' } },
        });

        expect(imported.working).toEqual({
            policyPath: 'SecurityPolicy.yaml',
            languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ',
            supervisedPackage: 'de.example',
            testClasses: ['de.example.SortingTest', 'de.example.Helper'],
            files: [],
            network: [],
            commands: [],
            threads: [],
            packages: [{ packageName: 'java.util' }],
            testBehavior: { timeout: { limit: '2 SECONDS' } },
        });
        expect(imported.tests).toEqual(['de.example.SortingTest']);
        expect(imported.extraClasses).toEqual(['de.example.Helper']);
        // One package was replaced by another, and one helper by another.
        expect(summarizeChanges(imported)).toMatchObject({ restrictions: 2, testClasses: 2, testCases: 0, behavior: 1 });
    });
});
