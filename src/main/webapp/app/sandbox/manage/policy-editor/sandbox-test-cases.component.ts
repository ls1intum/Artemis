import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, input, output, signal, untracked } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { SandboxAddTestCasesDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-add-test-cases-dialog.component';
import { SandboxConfirmDialogComponent, SandboxTranslatable } from 'app/sandbox/manage/policy-editor/sandbox-confirm-dialog.component';
import { SandboxHelpComponent } from 'app/sandbox/manage/policy-editor/sandbox-help.component';
import {
    AssignmentConflict,
    EditorPolicy,
    TEST_CASE_SEPARATOR,
    classesOfTests,
    countKey,
    testClassOf,
    withRemovalKept,
    withRestoredEntry,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

/** Whether an entry is assigned, newly assigned or released since the commit. */
type EntryState = 'committed' | 'new' | 'removed';

/** A test class with the entries the Assigned column lists for it. */
interface ClassEntries {
    qualifiedName: string;
    simpleName: string;
    /** The state of the entry of the whole class; absent if only single test cases are listed. */
    whole?: EntryState;
    testCases: { name: string; entry: string; state: EntryState }[];
    /** The translation key of the number of its listed test cases. */
    testCaseCountKey?: string;
}

/** A package of the Assigned column. */
interface PackageEntries {
    packageName: string;
    classes: ClassEntries[];
}

/** A conflict of the Assigned column, see {@link EditorPolicy.assignmentConflicts}. */
interface ConflictView {
    conflict: AssignmentConflict;
    /** The names of the removed test cases, e.g. "first, second". */
    removedNames: string;
    /** The test cases of the class that can use a policy; undefined while the test structure loads, empty if it does not know them. */
    testCases?: string[];
    /** Why the removal cannot be kept, as a translation key and its parameters; undefined if it can. */
    blocked?: SandboxTranslatable;
}

/** A class of the Declared column. */
interface DeclaredClass {
    qualifiedName: string;
    simpleName: string;
    packageName: string;
    /** Declared because test cases of it are assigned. */
    fromTests: boolean;
    state: EntryState;
}

const PREFIX = 'artemisApp.sandbox.editor.tests';

/**
 * The content of the Assign Test Cases box of a security policy: on the left the test cases that run under the policy, on the right the classes the policy
 * declares as test code, i.e. the classes of those test cases and helpers without tests. Released entries stay visible until the policies are saved and can
 * be restored.
 */
@Component({
    selector: 'jhi-sandbox-test-cases',
    templateUrl: './sandbox-test-cases.component.html',
    styleUrl: './sandbox-policy-editor.css',
    imports: [
        NgTemplateOutlet,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxAddTestCasesDialogComponent,
        SandboxConfirmDialogComponent,
        SandboxHelpComponent,
    ],
})
export class SandboxTestCasesComponent {
    protected readonly faPlus = faPlus;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faXmark = faXmark;

    readonly policy = input.required<EditorPolicy>();
    /** The file of the policy, which the dialogs name. */
    readonly policyFile = input('');
    /** The label of the policy that captures each entry of the other policies. */
    readonly otherTests = input<Map<string, string>>(new Map());
    /** The test structure; undefined until loaded. */
    readonly structure = input<SandboxTestStructure | undefined>(undefined);
    /** Whether loading the test structure failed; the test cases then offer to load it again. */
    readonly structureFailed = input(false);
    readonly disabled = input(false);

    readonly assignmentChange = output<{ tests: string[]; extraClasses: string[] }>();
    /** Emits the test class of a conflict whose whole class stays assigned, see {@link EditorPolicy.assignmentConflicts}. */
    readonly wholeClassKept = output<string>();
    readonly structureRequested = output<void>();

    readonly assignOpen = signal(false);
    readonly confirmOpen = signal(false);
    /** The entry or class the confirmation removes. */
    readonly removing = signal<{ kind: 'test' | 'class'; value: string } | undefined>(undefined);

    readonly assignedPackages = computed<PackageEntries[]>(() => {
        const policy = this.policy();
        const state = (entry: string): EntryState => entryState(policy.tests.includes(entry), policy.baseTests.includes(entry));
        // A removed test case whose whole class is assigned now still uses the policy, so it is not listed as removed.
        const entries = [...policy.tests, ...policy.baseTests.filter((entry) => !policy.tests.includes(entry) && !policy.tests.includes(testClassOf(entry)))];
        const byClass = new Map<string, ClassEntries>();
        for (const entry of entries) {
            const qualifiedName = testClassOf(entry);
            const node = byClass.get(qualifiedName) ?? { qualifiedName, simpleName: qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1), testCases: [] };
            if (entry === qualifiedName) {
                node.whole = state(entry);
            } else {
                node.testCases.push({ name: entry.substring(entry.indexOf(TEST_CASE_SEPARATOR) + 1), entry, state: state(entry) });
            }
            byClass.set(qualifiedName, node);
        }
        const byPackage = new Map<string, ClassEntries[]>();
        for (const node of [...byClass.values()].sort((first, second) => first.simpleName.localeCompare(second.simpleName))) {
            node.testCaseCountKey = countKey(`${PREFIX}.testCaseCount`, node.testCases.length);
            const packageName = node.qualifiedName.substring(0, Math.max(0, node.qualifiedName.lastIndexOf('.')));
            byPackage.set(packageName, [...(byPackage.get(packageName) ?? []), node]);
        }
        return [...byPackage.entries()].sort(([first], [second]) => first.localeCompare(second)).map(([packageName, classes]) => ({ packageName, classes }));
    });

    /** The conflicts by their test class; keeping a removal needs the test cases of the class, which the test structure lists. */
    readonly conflicts = computed(() => {
        const structure = this.structure();
        const views = new Map<string, ConflictView>();
        for (const conflict of this.policy().assignmentConflicts ?? []) {
            const removedNames = conflict.removedTestCases.map((entry) => entry.substring(entry.indexOf(TEST_CASE_SEPARATOR) + 1)).join(', ');
            views.set(conflict.testClass, {
                conflict,
                removedNames,
                testCases: structure ? testCasesOf(structure, conflict.testClass) : undefined,
                blocked: this.keepRemovalBlocked(conflict),
            });
        }
        return views;
    });

    /**
     * Why the server would refuse to keep the removal of a conflict, checked against the overloaded and inherited test cases of the class in the commit the
     * policies are based on, which may differ from those when the test cases were removed. They use the policy of the class annotation, so once the class
     * is assigned case by case, removing any of them changes or drops that policy (a split group, or inherited test cases that lose their policy), and
     * keeping all of them keeps the class policy, which a removed test case without another policy would then keep as well.
     */
    private keepRemovalBlocked(conflict: AssignmentConflict): SandboxTranslatable | undefined {
        // Keeping the removal assigns the other test cases one by one, which changes their annotations; a subclass that runs them would change its policy too.
        const runBySubclasses = this.subclassCases().get(conflict.testClass);
        if (runBySubclasses?.length) {
            const simpleName = conflict.testClass.substring(conflict.testClass.lastIndexOf('.') + 1);
            return { key: `${PREFIX}.conflict.runBySubclasses`, params: { testClass: simpleName, testCases: runBySubclasses.join(', ') } };
        }
        const group = this.classBoundGroups().get(conflict.testClass) ?? [];
        if (!group.length) {
            return undefined;
        }
        const nameOf = (entry: string) => entry.substring(entry.indexOf(TEST_CASE_SEPARATOR) + 1);
        const testClass = conflict.testClass.substring(conflict.testClass.lastIndexOf('.') + 1);
        const testCases = group.map(nameOf).join(', ');
        if (group.some((entry) => conflict.removedTestCases.includes(entry))) {
            return { key: `${PREFIX}.conflict.groupRemoved`, params: { testClass, testCases } };
        }
        const others = this.otherTests();
        // Test cases another policy assigns stay there, which would split the group if only some of it is assigned elsewhere.
        const ownedElsewhere = group.filter((entry) => others.has(entry));
        if (ownedElsewhere.length && ownedElsewhere.length < group.length) {
            return { key: `${PREFIX}.conflict.groupOwnedElsewhere`, params: { testClass, testCases, policy: others.get(ownedElsewhere[0]) ?? '' } };
        }
        const released = conflict.removedTestCases.filter((entry) => !others.has(entry) && !others.has(testClassOf(entry)));
        return released.length ? { key: `${PREFIX}.conflict.keepsClassPolicy`, params: { testClass, testCases, removed: released.map(nameOf).join(', ') } } : undefined;
    }

    /** The test classes the policy assigns now, wholly or in part; a class whose assignments are all removed is shown for Undo but not counted. */
    readonly assignedClassCount = computed(() => classesOfTests(this.policy().tests).length);

    readonly declaredClasses = computed<DeclaredClass[]>(() => {
        const policy = this.policy();
        const fromTests = classesOfTests(policy.tests);
        // The committed policy declares the classes of its committed tests, so a class whose tests were all removed is shown as removed, and one whose
        // first test was just assigned as new.
        const committedFromTests = classesOfTests(policy.baseTests);
        const names = [...new Set([...fromTests, ...committedFromTests, ...policy.extraClasses, ...policy.baseExtraClasses])].sort((first, second) => first.localeCompare(second));
        return names.map((qualifiedName) => {
            const dot = qualifiedName.lastIndexOf('.');
            const isFromTests = fromTests.includes(qualifiedName);
            const state = entryState(
                isFromTests || policy.extraClasses.includes(qualifiedName),
                committedFromTests.includes(qualifiedName) || policy.baseExtraClasses.includes(qualifiedName),
            );
            return { qualifiedName, simpleName: qualifiedName.substring(dot + 1), packageName: dot >= 0 ? qualifiedName.substring(0, dot) : '', fromTests: isFromTests, state };
        });
    });

    /**
     * The overloaded and inherited test cases of each class, by the class, as entries. They use the policy of their class annotation together, so they are
     * removed and restored together; the server refuses to assign only some of them.
     */
    /** The test cases of each test class that another test class runs because it extends the class, by the qualified name of the class. */
    private readonly subclassCases = computed(
        () =>
            new Map(
                (this.structure()?.testClasses ?? []).filter((testClass) => testClass.qualifiedName).map((testClass) => [testClass.qualifiedName!, testClass.subclassCases ?? []]),
            ),
    );

    private readonly classBoundGroups = computed(() => {
        const groups = new Map<string, string[]>();
        for (const testClass of this.structure()?.testClasses ?? []) {
            const names = [...(testClass.overloadedCases ?? []), ...(testClass.inheritedCases ?? [])];
            if (testClass.qualifiedName && names.length) {
                groups.set(
                    testClass.qualifiedName,
                    names.map((name) => testClass.qualifiedName + TEST_CASE_SEPARATOR + name),
                );
            }
        }
        return groups;
    });

    /**
     * Whether removing or restoring a single test case waits for the test structure, which tells the class-bound test cases it changes together with. Until
     * it is loaded, a single test case could split them, which the server refuses.
     */
    readonly testCasesWaitForStructure = computed(() => {
        const policy = this.policy();
        const loaded = this.structure() !== undefined && !this.structureFailed();
        return !loaded && [...policy.tests, ...policy.baseTests].some((entry) => entry.includes(TEST_CASE_SEPARATOR));
    });

    /**
     * Whether the list says that it waits for the test structure, or offers to load it again: also for a conflict, whose Keep removal needs the test cases of
     * its class, while the Remove and Undo buttons of single entries follow {@link testCasesWaitForStructure} only.
     */
    readonly structureNoticeShown = computed(() => {
        const loaded = this.structure() !== undefined && !this.structureFailed();
        return this.testCasesWaitForStructure() || (!loaded && !!this.policy().assignmentConflicts?.length);
    });

    /** The label of another policy that now uses each removed entry, its class or, for a whole class, one of its test cases; restoring it would assign it twice. */
    readonly undoOwners = computed(() => {
        const policy = this.policy();
        const others = this.otherTests();
        const ownerOf = (entry: string) => {
            const testClass = testClassOf(entry);
            return others.get(entry) ?? others.get(testClass) ?? (entry === testClass ? [...others].find(([other]) => testClassOf(other) === testClass)?.[1] : undefined);
        };
        const owners = new Map<string, string>();
        for (const entry of policy.baseTests.filter((committed) => !policy.tests.includes(committed))) {
            // A class-bound test case is restored with the others of its class, so another policy using one of them blocks all of them.
            const owner = this.groupOf(entry)
                .map(ownerOf)
                .find((label) => label !== undefined);
            if (owner !== undefined) {
                owners.set(entry, owner);
            }
        }
        return owners;
    });

    /** The declared classes grouped by their package, like the assigned test cases, so both columns show the same tree. */
    readonly declaredPackages = computed<{ packageName: string; classes: DeclaredClass[] }[]>(() => {
        const byPackage = new Map<string, DeclaredClass[]>();
        for (const declared of [...this.declaredClasses()].sort((first, second) => first.simpleName.localeCompare(second.simpleName))) {
            byPackage.set(declared.packageName, [...(byPackage.get(declared.packageName) ?? []), declared]);
        }
        return [...byPackage.entries()].sort(([first], [second]) => first.localeCompare(second)).map(([packageName, classes]) => ({ packageName, classes }));
    });

    readonly declaredCount = computed(() => this.declaredClasses().filter((declared) => declared.state !== 'removed').length);

    constructor() {
        // A conflict is resolved with the test cases of its class, and removing or restoring a test case of a class assigned case by case needs to know which
        // of them are class-bound, so the structure is loaded then. The open Add Test Cases dialog needs it, too, also when a reload brought the policies of a
        // newer commit while it was open.
        effect(() => {
            const policy = this.policy();
            const assigning = this.assignOpen();
            if (assigning || policy.assignmentConflicts?.length || [...policy.tests, ...policy.baseTests].some((entry) => entry.includes(TEST_CASE_SEPARATOR))) {
                untracked(() => this.structureRequested.emit());
            }
        });
    }

    /** @returns the entries that are removed and restored together with an entry: the class-bound test cases of its class, or the entry alone */
    private groupOf(entry: string): string[] {
        const group = entry.includes(TEST_CASE_SEPARATOR) ? this.classBoundGroups().get(testClassOf(entry)) : undefined;
        return group?.includes(entry) ? group : [entry];
    }

    /** @returns whether the Remove and Undo buttons of an entry wait for the test structure */
    protected waitsForStructure(entry: string): boolean {
        return entry.includes(TEST_CASE_SEPARATOR) && this.testCasesWaitForStructure();
    }

    protected openAssign(): void {
        this.structureRequested.emit();
        this.assignOpen.set(true);
    }

    protected onAssigned(tests: string[]): void {
        // A dialog opened before the editor locked, e.g. for a reload, must not change the policy the reload replaces.
        if (this.disabled()) {
            return;
        }
        this.assignmentChange.emit({ tests, extraClasses: this.policy().extraClasses });
    }

    protected askRemove(kind: 'test' | 'class', value: string): void {
        this.removing.set({ kind, value });
        this.confirmOpen.set(true);
    }

    protected onRemoveConfirmed(): void {
        const removing = this.removing();
        const policy = this.policy();
        if (this.disabled()) {
            this.removing.set(undefined);
            return;
        }
        if (removing?.kind === 'test' && this.waitsForStructure(removing.value)) {
            // The structure failed to load again while the confirmation was open.
            this.removing.set(undefined);
            return;
        }
        if (removing?.kind === 'test') {
            const removed = this.groupOf(removing.value);
            this.assignmentChange.emit({ tests: policy.tests.filter((entry) => !removed.includes(entry)), extraClasses: policy.extraClasses });
        } else if (removing?.kind === 'class') {
            this.assignmentChange.emit({ tests: policy.tests, extraClasses: policy.extraClasses.filter((name) => name !== removing.value) });
        }
        this.removing.set(undefined);
    }

    protected undoTest(entry: string): void {
        if (this.undoOwners().has(entry) || this.waitsForStructure(entry)) {
            return;
        }
        const policy = this.policy();
        // The class-bound test cases of the class are restored with it, as far as the policy assigned them before.
        const restored = this.groupOf(entry).filter((member) => member === entry || policy.baseTests.includes(member));
        const tests = restored.reduce((current, member) => withRestoredEntry(current, member), policy.tests);
        this.assignmentChange.emit({ tests, extraClasses: policy.extraClasses });
    }

    /** Keeps the whole class of a conflict assigned, so the test cases the unsaved changes removed keep using the policy. */
    protected keepWholeClass(testClass: string): void {
        this.wholeClassKept.emit(testClass);
    }

    /** Keeps the removal of a conflict: the other test cases of the class stay assigned one by one, which also ends the conflict. */
    protected keepRemoval(view: ConflictView): void {
        if (!view.testCases?.length || view.blocked) {
            return;
        }
        // A test case another policy assigns meanwhile stays there instead of being assigned twice.
        const others = this.otherTests();
        const testCases = view.testCases.filter((entry) => !others.has(entry));
        this.assignmentChange.emit({ tests: withRemovalKept(this.policy().tests, view.conflict, testCases), extraClasses: this.policy().extraClasses });
    }

    protected undoClass(qualifiedName: string): void {
        this.assignmentChange.emit({ tests: this.policy().tests, extraClasses: [...this.policy().extraClasses, qualifiedName] });
    }

    /** What the confirmation removes: a declared test class, a test case or a whole test class. */
    private readonly removedTarget = computed<'class' | 'case' | 'wholeClass'>(() => {
        const removing = this.removing();
        if (removing?.kind === 'class') {
            return 'class';
        }
        return removing?.value.includes(TEST_CASE_SEPARATOR) ? 'case' : 'wholeClass';
    });
    readonly removeHeader = computed<SandboxTranslatable>(() => ({ key: `${PREFIX}.remove.${this.removedTarget()}Title` }));
    readonly removeQuestion = computed<SandboxTranslatable>(() => ({ key: `${PREFIX}.remove.${this.removedTarget()}Question`, params: { policy: this.policy().name } }));
    readonly removeWarning = computed<SandboxTranslatable | undefined>((): SandboxTranslatable | undefined => {
        const removing = this.removing();
        if (!removing) {
            return undefined;
        }
        const simpleName = testClassOf(removing.value).substring(testClassOf(removing.value).lastIndexOf('.') + 1);
        if (removing.kind === 'class') {
            return { key: `${PREFIX}.remove.classWarning`, params: { testClass: simpleName } };
        }
        // Removing a test case removes its whole group, so the class stays declared only if another assignment or an extra declaration remains.
        const group = this.groupOf(removing.value);
        const remaining = this.policy().tests.filter((entry) => !group.includes(entry));
        const undeclared = !this.policy().extraClasses.includes(testClassOf(removing.value)) && !classesOfTests(remaining).includes(testClassOf(removing.value));
        if (group.length > 1) {
            const names = group.map((entry) => entry.substring(entry.indexOf(TEST_CASE_SEPARATOR) + 1)).join(', ');
            return { key: `${PREFIX}.remove.classBoundWarning${undeclared ? 'Undeclared' : ''}`, params: { testClass: simpleName, testCases: names } };
        }
        return {
            key: `${PREFIX}.remove.${removing.value.includes(TEST_CASE_SEPARATOR) ? 'caseWarning' : 'wholeClassWarning'}${undeclared ? 'Undeclared' : ''}`,
            params: { testClass: simpleName },
        };
    });
}

/**
 * @returns the entries of the test cases of a class that can use a policy, including those it inherits; empty for a switched-off class or one the structure
 *          does not know
 */
function testCasesOf(structure: SandboxTestStructure, qualifiedName: string): string[] {
    const testClass = structure.testClasses?.find((candidate) => candidate.qualifiedName === qualifiedName);
    if (!testClass || testClass.switchedOff) {
        return [];
    }
    const fixedCases = testClass.fixedCases ?? [];
    return [...(testClass.testCases ?? []), ...(testClass.inheritedCases ?? [])]
        .filter((name) => !fixedCases.includes(name))
        .map((name) => qualifiedName + TEST_CASE_SEPARATOR + name);
}

/** @returns how an entry differs from the committed policy: removed if the working policy no longer has it, new if only the working policy has it */
function entryState(inWorkingPolicy: boolean, inCommittedPolicy: boolean): EntryState {
    if (!inWorkingPolicy) {
        return 'removed';
    }
    return inCommittedPolicy ? 'committed' : 'new';
}
