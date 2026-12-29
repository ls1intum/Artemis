import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { merge } from 'rxjs';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faRotateRight } from '@fortawesome/free-solid-svg-icons/faRotateRight';
import { faShieldHalved } from '@fortawesome/free-solid-svg-icons/faShieldHalved';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { MODULE_FEATURE_SANDBOX_POLICY_SUGGESTION } from 'app/app.constants';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyChangeEntry } from 'app/openapi/model/sandbox-policy-change-entry';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { SandboxConfirmDialogComponent, SandboxTranslatable } from 'app/sandbox/manage/policy-editor/sandbox-confirm-dialog.component';
import { isEqual } from 'lodash-es';
import { LoadedPolicies, PolicyFile, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import {
    EditorPolicy,
    PolicyChangeSummary,
    RESOURCE_KINDS,
    TEST_CASE_SEPARATOR,
    classesOfTests,
    countKey,
    editorPolicyOf,
    fileNameOf,
    isNewPolicy,
    isSamePolicyFile,
    listChanges,
    nameFromPath,
    newPolicyDocument,
    normalizedPolicyPath,
    policyPathFor,
    rowsOf,
    scansLibraries,
    summarizeChanges,
    testClassOf,
    withAssignment,
    withScanning,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyPanelComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-panel.component';
import { AssignmentChange, ReviewAssignmentsState, SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';
import { SandboxScanDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-scan-dialog.component';
import { SandboxPolicySuggestionDialogComponent } from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion-dialog.component';

const PREFIX = 'artemisApp.sandbox.editor';

/** Separates the parts of a file's description in the review. */
const REVIEW_SEPARATOR = ' · ';

/** The switch of library scanning a save makes, which changes only the committed policies, so the unsaved changes stay. */
type ScanSwitch = 'scanOn' | 'scanOff';

/** The message above the policies that reports a save. */
type Banner =
    | { kind: 'saving' }
    | { kind: 'saved'; hash: string; scan?: ScanSwitch }
    /**
     * A failed save keeps the unsaved changes; the action is what the instructor can do about it. With `resume`,
     * the change is pushed, but the builds it should start did not; Retry resumes them.
     */
    | { kind: 'failed'; message: string; action?: 'retry' | 'resume' }
    /** The tests repository changed since the policies were loaded; the names tell who changed it, once they are read. */
    | { kind: 'conflict'; authorName?: string; hash?: string; reloadFailed?: boolean }
    | { kind: 'info'; text: string };

/** The unsaved changes of all policies, by kind, as the save bar lists them. */
interface ChangeParts {
    restrictions: number;
    /** Test case assignments added or removed, including those of deleted policies. */
    testCases: number;
    testClasses: number;
    /** New policies. */
    added: number;
    /** Deleted committed policies. */
    deleted: number;
    /** Renamed committed policies. */
    renamed: number;
    total: number;
}

const CHANGE_KINDS: readonly (keyof ChangeParts)[] = ['restrictions', 'testCases', 'testClasses', 'added', 'deleted', 'renamed'];

/**
 * The policy editor of the sandbox card (Objective 2): the list of the security policies of the exercise, and next to it which resources the selected one
 * permits and which test cases use it. It loads the policies from the tests repository, keeps every change as an unsaved change of a working copy, and saves all of them at once in one commit
 * of the tests repository after a review of the diff. The sandbox card around it shows it to editors and instructors of the course, who may save.
 */
@Component({
    selector: 'jhi-sandbox-policy-editor',
    templateUrl: './sandbox-policy-editor.component.html',
    host: { class: 'block' },
    imports: [
        RouterLink,
        TumAetUiButtonDirective,
        TumAetUiTagComponent,
        TumAetUiMessageComponent,
        TumAetUiEmptyStateComponent,
        TumAetUiProgressSpinnerComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxPolicyPanelComponent,
        SandboxConfirmDialogComponent,
        SandboxReviewDialogComponent,
        SandboxScanDialogComponent,
        TumAetUiToggleSwitchComponent,
        TumAetUiTooltipDirective,
        FormsModule,
        SandboxPolicySuggestionDialogComponent,
    ],
})
export class SandboxPolicyEditorComponent {
    private readonly policyApi = inject(SandboxPolicyApi);
    private readonly sandboxApi = inject(SandboxApi);
    private readonly accountService = inject(AccountService);
    private readonly profileService = inject(ProfileService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    /** Changes when the language or its translations change, so the texts translated in code, e.g. the save bar and the problems, follow the navbar. */
    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly countKey = countKey;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faLock = faLock;
    protected readonly faPlus = faPlus;
    protected readonly faRotateRight = faRotateRight;
    protected readonly faShieldHalved = faShieldHalved;
    protected readonly faSpinner = faSpinner;
    protected readonly faTriangleExclamation = faTriangleExclamation;

    /** The exercise whose policies the editor shows; it must have been saved. */
    readonly programmingExercise = input.required<ProgrammingExercise>();
    /**
     * The configuration of the sandbox as the card shows it. Another change of the card, e.g. adding the missing test classes, changes the policies as well,
     * so the editor reads them again whenever the card settles on a new configuration, unless it has unsaved changes.
     */
    readonly configuration = input<SandboxConfiguration | undefined>(undefined);
    /** Whether the card runs a change, which locks every control of the editor. */
    readonly locked = input(false);

    /** Emits the configuration of the sandbox after a save, which the card shows. */
    readonly configurationChange = output<SandboxConfiguration>();
    /**
     * The policies in the tests repository are others than the ones shown: a save arrived although it failed, or someone else changed them. The card reads
     * its configuration again, after which the editor reads the policies.
     */
    readonly reloadRequested = output<void>();
    /** Emits whether a save waits for its answer; the card must not change the tests repository meanwhile. */
    readonly savingChange = output<boolean>();

    readonly loading = signal(false);
    readonly loadFailed = signal(false);
    readonly loaded = signal<LoadedPolicies | undefined>(undefined);
    readonly policies = signal<EditorPolicy[]>([]);
    /** The policy chosen in the list, see {@link selectedPolicy}. */
    readonly selectedPolicyId = signal<string | undefined>(undefined);
    /** Committed policies deleted since they were loaded; saving removes their files. */
    readonly deletedPolicies = signal<EditorPolicy[]>([]);
    readonly structure = signal<SandboxTestStructure | undefined>(undefined);
    /** Whether the last request of the test structure failed; the test cases offer to retry it. */
    readonly structureFailed = signal(false);
    readonly banner = signal<Banner | undefined>(undefined);
    readonly discardOpen = signal(false);
    readonly deleteOpen = signal(false);
    readonly deletingPolicyId = signal<string | undefined>(undefined);

    readonly reviewOpen = signal(false);
    /** The rendered files of the change the review shows; undefined while they render. */
    readonly reviewPreview = signal<SandboxPolicyPreview | undefined>(undefined);
    /** The YAML of the selected policy with the unsaved changes, rendered by the server; undefined until it is rendered. */
    readonly yamlUnsaved = signal<string | undefined>(undefined);
    readonly yamlUnsavedFailed = signal(false);

    private readonly saving = signal(false);
    /** The numbers of review previews and of renderings of the unsaved YAML requested, so only the answer to the latest one applies. */
    private reviewRequests = 0;
    private yamlRequests = 0;
    private newPolicyCounter = 0;
    /** The number of loads of the policies started, so only the latest one applies. */
    private loadRequests = 0;
    /** The commit the test structure was requested for, and the number of requests, so only the answer to the latest one applies. */
    private structureCommit: string | undefined;
    private structureRequests = 0;
    /** Whether the server refused a save because the tests repository changed since the policies were loaded; discarding the changes reads them again. */
    private readonly outdated = signal(false);
    /** The configuration of the last save, which the card settles on; the editor read the policies of that commit already. */
    private savedConfiguration: SandboxConfiguration | undefined;
    /** Whether a change of the card was not read because of unsaved changes; the policies are read once those are discarded or undone. */
    private reloadDeferred = false;
    readonly exerciseId = computed(() => this.programmingExercise().id);
    /** Saving needs an editor or instructor of the course, like the server requires; the card shows the editor only to them, and anyone else sees it read-only. */
    readonly canSave = computed(() => this.accountService.isAtLeastEditorForExercise(this.programmingExercise()));
    readonly isSaving = computed(() => this.saving());
    /**
     * Editing is paused while a save or a change of the card runs, while the policies load or are not loaded, since a load replaces them, and for users who
     * may not save.
     */
    readonly editingDisabled = computed(() => this.isSaving() || this.locked() || !this.canSave() || this.loading() || this.loadFailed() || !this.loaded());
    /**
     * Whether a language model can suggest the policies: for an instructor, on a server that offers the suggestion, while the sandbox is configured, since the
     * suggestion reads the build results that the sandbox produces.
     */
    protected readonly suggestionAvailable = computed(
        () =>
            this.configuration()?.status === 'CONFIGURED' &&
            !!this.programmingExercise().isAtLeastInstructor &&
            this.profileService.isModuleFeatureActive(MODULE_FEATURE_SANDBOX_POLICY_SUGGESTION),
    );
    /** Whether the suggestion dialog is shown. */
    protected readonly suggestionOpen = signal(false);
    /** Whether the suggestion was opened once; its dialog is loaded only then. */
    protected readonly suggestionRequested = signal(false);

    readonly shortBaseCommit = computed(() => this.loaded()?.baseCommitHash?.substring(0, 7));

    /** The route to the tests repository, where a read-only policy can be fixed; an exam exercise has its course through its exam. */
    readonly repositoryLink = computed<(string | number)[] | undefined>(() => {
        const exercise = this.programmingExercise();
        if (exercise.id === undefined) {
            return undefined;
        }
        const exerciseGroup = exercise.exerciseGroup;
        const exam = exerciseGroup?.exam;
        const examCourseId = exam?.course?.id;
        if (exam?.id !== undefined && exerciseGroup?.id !== undefined && examCourseId !== undefined) {
            return [
                '/course-management',
                examCourseId,
                'exams',
                exam.id,
                'exercise-groups',
                exerciseGroup.id,
                'programming-exercises',
                exercise.id,
                'repository',
                RepositoryType.TESTS,
            ];
        }
        const courseId = exercise.course?.id;
        return courseId !== undefined ? ['/course-management', courseId, 'programming-exercises', exercise.id, 'repository', RepositoryType.TESTS] : undefined;
    });

    /** The path each policy is saved to, by its id; a new policy goes next to the committed ones, also if they are all deleted. */
    readonly paths = computed(() => {
        const existingPaths = [...this.policies(), ...this.deletedPolicies()].map((policy) => policy.file?.policyPath).filter((path) => path !== undefined);
        return new Map(this.policies().map((policy) => [policy.id, policyPathFor(policy.name, policy.file?.policyPath, existingPaths)]));
    });

    readonly summaries = computed(() => new Map(this.policies().map((policy) => [policy.id, summarizeChanges(policy)])));

    /** The policy shown next to the list: the chosen one, or the first one if none is chosen or the chosen one is gone. */
    readonly selectedPolicy = computed(() => this.policies().find((policy) => policy.id === this.selectedPolicyId()) ?? this.policies()[0]);

    /** The policies as the list shows them. */
    protected readonly policyEntries = computed(() =>
        this.policies().map((policy) => {
            const working = policy.working;
            return {
                id: policy.id,
                name: policy.name,
                unsaved: (this.summaries().get(policy.id)?.total ?? 0) > 0,
                readOnly: !working,
                testClasses: classesOfTests(policy.tests).length,
                accesses: working ? RESOURCE_KINDS.reduce((sum, kind) => sum + rowsOf(working, kind).length, 0) : 0,
            };
        }),
    );

    /** The summary of a policy without changes, for a panel whose summary is not computed yet. */
    protected readonly noChanges: PolicyChangeSummary = summarizeChanges(editorPolicyOf({ policyPath: '' }));

    readonly changeParts = computed<ChangeParts>(() => {
        const parts: ChangeParts = { restrictions: 0, testCases: 0, testClasses: 0, added: 0, deleted: 0, renamed: 0, total: 0 };
        this.summaries().forEach((summary) => {
            parts.restrictions += summary.restrictions;
            parts.testCases += summary.testCases;
            parts.testClasses += summary.testClasses;
            parts.added += summary.isNew ? 1 : 0;
            parts.renamed += summary.renamed;
            parts.total += summary.total;
        });
        // A deleted policy releases the test cases it assigned, which count like the assignments removed from a policy that stays.
        this.deletedPolicies().forEach((policy) => {
            parts.deleted++;
            parts.testCases += policy.baseTests.length;
            parts.total += 1 + policy.baseTests.length;
        });
        return parts;
    });

    readonly totalChanges = computed(() => this.changeParts().total);

    /** The translation key of the number of unsaved changes, which the save bar shows. */
    readonly unsavedCountKey = computed(() => countKey(`${PREFIX}.unsavedCount`, this.totalChanges()));

    /** The unsaved changes as the save bar lists them, e.g. "2 allowed resource accesses · 1 assigned test case". */
    readonly changeText = computed(() => {
        this.translationChanges();
        const parts = this.changeParts();
        return CHANGE_KINDS.filter((kind) => parts[kind] > 0)
            .map((kind) => this.translateService.instant(countKey(`${PREFIX}.saveBar.${kind}`, parts[kind]), { count: parts[kind] }) as string)
            .join(' · ');
    });

    /** For each policy, by its id, the label of the policy capturing each test of the other policies. */
    readonly otherTestsByPolicy = computed(() => {
        const labelled = this.policies().map((policy) => ({ id: policy.id, tests: policy.tests, label: policy.name || fileNameOf(this.paths().get(policy.id) ?? '') }));
        return new Map(
            labelled.map(({ id }) => {
                const tests = new Map<string, string>();
                labelled.filter((policy) => policy.id !== id).forEach((policy) => policy.tests.forEach((entry) => tests.set(entry, policy.label)));
                return [id, tests];
            }),
        );
    });

    /** The map for a panel whose policy is not computed yet. */
    protected readonly noOtherTests = new Map<string, string>();

    readonly readOnlyPolicies = computed(() => this.policies().filter((policy) => !policy.working));
    /** The committed policies, also those staged for deletion, which a switch of library scanning changes. */
    private readonly committedPolicies = computed(() => [...this.policies(), ...this.deletedPolicies()].filter((policy) => !!policy.file));
    /** Whether every, some or none of the committed policies scan the libraries students use. */
    private readonly scanState = computed<'all' | 'some' | 'none'>(() => {
        const scans = this.committedPolicies()
            .filter((policy) => !!policy.base)
            .map((policy) => scansLibraries(policy.base));
        if (!scans.some(Boolean)) {
            return 'none';
        }
        return scans.every(Boolean) ? 'all' : 'some';
    });
    /** Whether a committed policy scans the libraries; the switch is on then, and switching it off stops every one of them, which needs no agent. */
    readonly scanning = computed(() => this.scanState() !== 'none');
    /** Whether only some of the committed policies scan the libraries; the editor offers to scan with every policy. */
    readonly partiallyScanning = computed(() => this.scanState() === 'some');
    /** The state the scanning switch requests while it is confirmed or saved. */
    readonly pendingScan = signal<boolean | undefined>(undefined);
    readonly shownScanning = computed(() => this.pendingScan() ?? this.scanning());
    /** Whether a committed policy is read-only: switching library scanning rewrites every policy, so it waits until the policy is fixed. */
    readonly scanBlockedByReadOnly = computed(() => this.committedPolicies().some((policy) => !policy.base));
    /** Starting to scan needs the Ares agent in the build; stopping it does not. */
    readonly scanUnavailable = computed(() => !this.loaded()?.scanAvailable && !this.scanning());
    readonly scanDisabled = computed(
        () =>
            this.editingDisabled() ||
            this.scanBlockedByReadOnly() ||
            this.scanUnavailable() ||
            !this.committedPolicies().some((policy) => !!policy.base) ||
            this.pendingScan() !== undefined,
    );
    readonly scanDialogOpen = signal(false);
    readonly deletingPolicy = computed(() => this.policies().find((policy) => policy.id === this.deletingPolicyId()));

    /** What keeps the changes from being saved, translated; empty if they can be saved. */
    readonly problems = computed(() => {
        this.translationChanges();
        const problems: string[] = [];
        const paths = new Map<string, number>();
        for (const policy of this.policies()) {
            const path = this.paths().get(policy.id) ?? '';
            paths.set(path, (paths.get(path) ?? 0) + 1);
            if (!policy.working) {
                continue;
            }
            if (!policy.name.trim() || !path) {
                problems.push(this.translateService.instant(`${PREFIX}.problem.nameRequired`));
                continue;
            }
            // Like the server, only a policy the save writes must be used by a test, unless no test used it before and it keeps its file: a class annotation
            // may still name it while every test case of the class overrides it.
            const unusedBefore = !!policy.file && !policy.baseTests.length && path === policy.file.policyPath;
            if (!policy.tests.length && !unusedBefore && (this.summaries().get(policy.id)?.total ?? 0) > 0) {
                problems.push(this.translateService.instant(`${PREFIX}.problem.noTests`, { policy: policy.name }));
            }
        }
        // A policy staged for deletion still occupies its file, which the save would both write and delete.
        for (const policy of this.deletedPolicies()) {
            const path = policy.file?.policyPath ?? '';
            paths.set(path, (paths.get(path) ?? 0) + 1);
        }
        if ([...paths.entries()].some(([path, count]) => path && count > 1)) {
            problems.push(this.translateService.instant(`${PREFIX}.problem.sameFile`));
        }
        return problems;
    });

    /** The commit message of a save, e.g. "Update Stress Tests (3 changes)". */
    readonly commitMessage = computed(() => {
        this.translationChanges();
        const changed = this.policies()
            .filter((policy) => (this.summaries().get(policy.id)?.total ?? 0) > 0)
            .map((policy) => policy.name);
        const subject = changed.length ? changed.join(', ') : this.translateService.instant(`${PREFIX}.securitySettings`);
        return this.translateService.instant(countKey(`${PREFIX}.commitMessage`, this.totalChanges()), { subject, count: this.totalChanges() });
    });

    /** What each changed file of the review is. */
    readonly reviewDescriptions = computed(() => {
        const descriptions = new Map<string, string>();
        for (const policy of this.policies()) {
            const path = this.paths().get(policy.id) ?? '';
            let description = policy.name;
            if (isNewPolicy(policy)) {
                description += REVIEW_SEPARATOR + this.translateService.instant(`${PREFIX}.review.newFile`);
            } else if (policy.file?.policyPath !== path) {
                description += REVIEW_SEPARATOR + this.translateService.instant(`${PREFIX}.review.renamedFrom`, { file: fileNameOf(policy.file?.policyPath ?? '') });
            }
            descriptions.set(path, description);
        }
        const deleted = this.translateService.instant(`${PREFIX}.review.deleted`);
        this.deletedPolicies().forEach((policy) => {
            const path = policy.file?.policyPath ?? '';
            descriptions.set(path, nameFromPath(path) + REVIEW_SEPARATOR + deleted);
        });
        const testAnnotations = this.translateService.instant(`${PREFIX}.review.testAnnotations`);
        (this.reviewPreview()?.files ?? []).filter((file) => file.path?.endsWith('.java')).forEach((file) => descriptions.set(file.path ?? '', testAnnotations));
        return descriptions;
    });

    /** The entries of every policy after the change. */
    private readonly assignedAfterChange = computed(() => this.policies().flatMap((policy) => policy.tests));

    /**
     * Whether the change assigns some test cases of a class that a committed policy, also one staged for deletion, assigns as a whole, which releases the
     * others, whichever policies the test cases move to.
     */
    readonly splitsClass = computed(() => {
        const committed = [...this.policies(), ...this.deletedPolicies()].flatMap((policy) => policy.baseTests);
        const committedClasses = new Set(committed.filter((entry) => !entry.includes(TEST_CASE_SEPARATOR)));
        return this.assignedAfterChange().some((entry) => entry.includes(TEST_CASE_SEPARATOR) && committedClasses.has(testClassOf(entry)));
    });

    /**
     * Whether the review lists every test case the change releases: a split lists them from the test structure of the commit the change is based on, so the
     * review waits for it, and a failed load is no complete review.
     */
    readonly reviewAssignmentsState = computed<ReviewAssignmentsState>(() => {
        if (!this.splitsClass()) {
            return 'ready';
        }
        if (this.structureFailed()) {
            return 'failed';
        }
        return this.structure() === undefined ? 'loading' : 'ready';
    });

    /** The test case assignments the save changes: one for each entry a policy assigns or no longer assigns, as the save bar counts them. */
    readonly reviewAssignments = computed<AssignmentChange[]>(() => {
        const changes: AssignmentChange[] = [];
        const structure = this.structure();
        // A test case that any policy keeps after the change is not released, also when it moves from one policy to another.
        const assigned = this.assignedAfterChange();
        for (const policy of this.policies()) {
            const file = fileNameOf(this.paths().get(policy.id) ?? '');
            const { added, removed } = listChanges(policy.baseTests, policy.tests);
            added.forEach((entry) => changes.push({ sign: '+', entry, file }));
            removed.forEach((entry) => changes.push(removal(entry, file, assigned, structure)));
        }
        for (const policy of this.deletedPolicies()) {
            const file = fileNameOf(policy.file?.policyPath ?? '');
            policy.baseTests.forEach((entry) => changes.push(removal(entry, file, assigned, structure)));
        }
        return changes;
    });

    /** The summary of the review, e.g. "2 allowed resource accesses changed · based on commit abc1234". */
    readonly reviewSummary = computed(() => {
        const parts = this.changeParts();
        const texts = CHANGE_KINDS.filter((kind) => parts[kind] > 0).map(
            (kind) => this.translateService.instant(countKey(`${PREFIX}.review.changed.${kind}`, parts[kind]), { count: parts[kind] }) as string,
        );
        texts.push(this.translateService.instant(`${PREFIX}.review.basedOn`, { commit: this.shortBaseCommit() ?? '' }));
        return texts.join(REVIEW_SEPARATOR);
    });

    readonly deleteHeader: SandboxTranslatable = { key: `${PREFIX}.deletePolicy.title` };
    readonly deleteQuestion = computed<SandboxTranslatable>(() => ({ key: `${PREFIX}.deletePolicy.question`, params: { policy: this.deletingPolicy()?.name ?? '' } }));
    readonly deleteWarning = computed<SandboxTranslatable>(() => {
        const policy = this.deletingPolicy();
        if (!policy || isNewPolicy(policy)) {
            return { key: `${PREFIX}.deletePolicy.neverSaved` };
        }
        return { key: `${PREFIX}.deletePolicy.saved`, params: { file: fileNameOf(policy.file?.policyPath ?? ''), count: policy.baseTests.length } };
    });
    readonly discardHeader: SandboxTranslatable = { key: `${PREFIX}.discard.title` };
    readonly discardQuestion = computed<SandboxTranslatable>(() => ({ key: countKey(`${PREFIX}.discard.question`, this.totalChanges()), params: { count: this.totalChanges() } }));
    readonly discardWarning = computed<SandboxTranslatable>(() =>
        this.outdated() ? { key: `${PREFIX}.discard.reloadWarning` } : { key: `${PREFIX}.discard.warning`, params: { commit: this.shortBaseCommit() ?? '' } },
    );

    constructor() {
        // The card settles on a new configuration after each of its changes, which may have changed the policies, so they are read again; unsaved changes stay.
        // A configuration that arrives while a save runs is read once the save is over and its changes are gone: the save may fail, e.g. because of the very
        // change the configuration comes from, and the next changes have to start from the policies of that change.
        effect(() => {
            const exerciseId = this.exerciseId();
            const configuration = this.configuration();
            untracked(() => {
                const ownSave = configuration !== undefined && configuration === this.savedConfiguration;
                if (exerciseId === undefined || ownSave) {
                    return;
                }
                if (this.isSaving()) {
                    this.reloadDeferred = true;
                } else if (!this.loaded() || this.totalChanges() === 0) {
                    this.load(exerciseId);
                } else {
                    this.reloadDeferred = true;
                }
            });
        });
        // A change of the card that was not read because of unsaved changes or a running save is read once they are gone, e.g. after Discard or once the
        // save is over, so new changes start from it.
        effect(() => {
            const clean = this.totalChanges() === 0 && !this.isSaving();
            untracked(() => {
                const exerciseId = this.exerciseId();
                if (clean && this.reloadDeferred && exerciseId !== undefined) {
                    this.load(exerciseId);
                }
            });
        });
    }

    /** Loads the policies and replaces every unsaved change. */
    private load(exerciseId: number): void {
        this.reloadDeferred = false;
        const request = ++this.loadRequests;
        this.loading.set(true);
        this.loadFailed.set(false);
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (policies) => {
                    if (request === this.loadRequests) {
                        this.apply(toLoadedPolicies(policies));
                        this.loading.set(false);
                    }
                },
                error: () => {
                    if (request === this.loadRequests) {
                        this.loading.set(false);
                        this.loadFailed.set(true);
                    }
                },
            });
    }

    protected retryLoad(): void {
        const exerciseId = this.exerciseId();
        if (exerciseId !== undefined) {
            this.load(exerciseId);
        }
    }

    private apply(loaded: LoadedPolicies): void {
        // A committed policy has its path as its id, so a policy that was new or renamed stays selected once it is saved.
        const target = this.paths().get(this.selectedPolicy()?.id ?? '');
        const policies = (loaded.policies ?? []).map(editorPolicyOf);
        const selected = policies.find((policy) => policy.id === target) ?? policies.find((policy) => target && normalizedPolicyPath(policy.id) === normalizedPolicyPath(target));
        this.selectedPolicyId.set(selected?.id);
        this.showLoaded(loaded);
        this.policies.set(policies);
        this.deletedPolicies.set([]);
        // The review shows the draft as it was before, so it is opened again to see it as it is now.
        this.reviewOpen.set(false);
    }

    /** Takes the policies of a commit as the committed state. */
    private showLoaded(loaded: LoadedPolicies): void {
        this.loaded.set(loaded);
        this.outdated.set(false);
        // The test cases of another commit may differ, so the structure is read again when a dialog needs it.
        if (this.structureCommit !== loaded.baseCommitHash) {
            // A request for the structure of the previous commit that is still under way no longer applies.
            this.structureRequests++;
            this.structure.set(undefined);
            this.structureFailed.set(false);
            this.structureCommit = undefined;
        }
    }

    /** Opens the suggestion dialog, which is loaded the first time. */
    protected openSuggestion(): void {
        this.suggestionRequested.set(true);
        this.suggestionOpen.set(true);
    }

    /**
     * The suggestion may have saved policies while its dialog was open, so the card reads its configuration again, after which the editor reads the policies
     * unless it has unsaved changes; a later save of these reports the conflict.
     */
    protected onSuggestionClosed(visible: boolean): void {
        if (!visible) {
            this.reloadRequested.emit();
        }
    }

    /** A save of the suggestion that settles after its dialog closed may have committed after the page read the policies, so the page reads them again. */
    protected onSuggestionSaveSettled(): void {
        if (!this.suggestionOpen()) {
            this.reloadRequested.emit();
        }
    }

    /**
     * Reads the newer policies after a conflict. The unsaved changes stay if the policies they change are the same in the newer commit, e.g. after a commit
     * that changed something else; otherwise the instructor confirms that they are discarded.
     */
    protected reload(): void {
        const exerciseId = this.exerciseId();
        if (exerciseId === undefined || this.editingDisabled()) {
            return;
        }
        const request = ++this.loadRequests;
        this.loading.set(true);
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (policies) => {
                    if (request !== this.loadRequests) {
                        return;
                    }
                    this.loading.set(false);
                    const latest = toLoadedPolicies(policies);
                    if (this.keepsChangesOn(latest)) {
                        // Without unsaved changes, e.g. after a refused switch of library scanning, there is nothing to say about them.
                        this.banner.set(
                            !this.totalChanges()
                                ? undefined
                                : { kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.reloaded`, { hash: latest.baseCommitHash?.substring(0, 7) }) },
                        );
                    } else {
                        this.discardOpen.set(true);
                    }
                },
                error: () => {
                    if (request === this.loadRequests) {
                        this.loading.set(false);
                        this.banner.set({ kind: 'conflict', reloadFailed: true });
                    }
                },
            });
    }

    /** Bases the unsaved changes on a newer commit if it leaves the policies they change as they were. @returns whether it does */
    private keepsChangesOn(latest: LoadedPolicies): boolean {
        const files = new Map((latest.policies ?? []).map((file) => [file.policyPath, file]));
        const changed = this.policies().filter((policy) => (this.summaries().get(policy.id)?.total ?? 0) > 0);
        const deleted = this.deletedPolicies();
        if (![...changed, ...deleted].every((policy) => !policy.file || isSamePolicyFile(policy.file, files.get(policy.file.policyPath)))) {
            return false;
        }
        const deletedPaths = new Set(deleted.map((policy) => policy.file?.policyPath));
        const committed = [...files.values()]
            .filter((file) => !deletedPaths.has(file.policyPath))
            .map((file) => changed.find((policy) => policy.file?.policyPath === file.policyPath) ?? editorPolicyOf(file));
        this.showLoaded(latest);
        this.policies.set([...committed, ...changed.filter(isNewPolicy)]);
        return true;
    }

    /** Loads the test structure of the commit the policies are based on, once per commit; only the answer to the latest request applies. */
    protected requestStructure(): void {
        const exerciseId = this.exerciseId();
        const commit = this.loaded()?.baseCommitHash;
        if (exerciseId === undefined || (this.structureCommit !== undefined && this.structureCommit === commit)) {
            return;
        }
        this.structureCommit = commit;
        this.structure.set(undefined);
        this.structureFailed.set(false);
        const request = ++this.structureRequests;
        // The test cases of the commit the policies are based on, which the server validates the assignments against, also if the tests changed since.
        this.policyApi
            .getTestStructure(exerciseId, commit, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (structure) => {
                    if (request === this.structureRequests) {
                        this.structure.set(structure);
                    }
                },
                error: () => {
                    if (request === this.structureRequests) {
                        // The test cases offer to request the structure again; until then the dialog shows no test cases instead of waiting.
                        this.structureCommit = undefined;
                        this.structureFailed.set(true);
                        this.structure.set({ testClasses: [] });
                    }
                },
            });
    }

    protected onPolicyChange(updated: EditorPolicy): void {
        this.policies.update((policies) => policies.map((existing) => (existing.id === updated.id ? updated : existing)));
        this.clearSettledBanner();
    }

    protected addPolicy(): void {
        // Without a committed policy to copy the supervised code from, the one the server derives from the repository is used.
        const templatePolicy = this.policies().find((policy) => policy.base);
        const template = templatePolicy?.base ?? this.loaded()?.newPolicyTemplate;
        // Test cases moved to the new policy usually come from the existing policy, so it starts with the resource accesses that policy permits in the editor;
        // the instructor removes those its test cases do not need.
        const permitted = templatePolicy?.working;
        let number = this.policies().length + 1;
        while (this.policies().some((policy) => policy.name === this.policyName(number))) {
            number++;
        }
        this.newPolicyCounter++;
        const empty: EditorPolicy = {
            id: `new-${this.newPolicyCounter}`,
            name: this.policyName(number),
            working: newPolicyDocument(template, '', permitted),
            baseTests: [],
            tests: [],
            baseExtraClasses: [],
            extraClasses: [],
        };
        // Test cases moved to the new policy usually call the same helper classes as those of the existing policy, which Ares has to treat as test code as
        // well, so the new policy declares them, too; the instructor removes those its test cases do not need.
        const withHelpers = withAssignment(empty, [], templatePolicy?.extraClasses ?? []);
        // Without the agent a new policy cannot start scanning the libraries, so it starts without scanning, which it can save.
        const policy = withHelpers.working && !this.loaded()?.scanAvailable ? cloneWith(withHelpers, { working: withScanning(withHelpers.working, false) }) : withHelpers;
        this.policies.update((policies) => [...policies, policy]);
        this.selectedPolicyId.set(policy.id);
        this.clearSettledBanner();
    }

    /** The default name of a new policy, e.g. "Security Policy 2"; numbered also if the translations could not be loaded, so each number gives another name. */
    private policyName(number: number): string {
        const name: string = this.translateService.instant(`${PREFIX}.policy.defaultName`, { number });
        return name.startsWith(translationNotFoundMessage) ? `Security Policy ${number}` : name;
    }

    protected askDeletePolicy(policy: EditorPolicy): void {
        this.deletingPolicyId.set(policy.id);
        this.deleteOpen.set(true);
    }

    protected deletePolicy(): void {
        const policy = this.deletingPolicy();
        // A confirmation opened before the editor locked, e.g. for a reload, must not change the policies the reload replaces.
        if (!policy || this.editingDisabled()) {
            this.deletingPolicyId.set(undefined);
            return;
        }
        this.policies.update((policies) => policies.filter((candidate) => candidate.id !== policy.id));
        if (!isNewPolicy(policy)) {
            this.deletedPolicies.update((deleted) => [...deleted, policy]);
        }
        this.deletingPolicyId.set(undefined);
        this.clearSettledBanner();
    }

    /** Drops every unsaved change and returns to the policies as loaded, or reads them again if they changed in the tests repository. */
    protected discard(): void {
        this.dropChanges();
        // The builds of a saved change that did not start still need Retry, whatever happens to later changes.
        const banner = this.banner();
        if (banner?.kind !== 'failed' || banner.action !== 'resume') {
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.discarded`) });
        }
        if (this.outdated()) {
            this.outdated.set(false);
            this.reloadRequested.emit();
        }
    }

    private dropChanges(): void {
        this.policies.set((this.loaded()?.policies ?? []).map(editorPolicyOf));
        this.deletedPolicies.set([]);
    }

    /** The change a save makes: every policy with unsaved changes, and the deleted ones. */
    private buildChange(commitMessage = this.commitMessage()): SandboxPolicyChange {
        const entries: SandboxPolicyChangeEntry[] = this.policies().flatMap((policy) =>
            policy.working && (this.summaries().get(policy.id)?.total ?? 0) > 0
                ? [
                      {
                          previousPolicyPath: policy.file?.policyPath,
                          document: cloneWith(policy.working, { policyPath: this.paths().get(policy.id) ?? '' }),
                          assignedTests: [...policy.tests],
                      },
                  ]
                : [],
        );
        return {
            baseCommitHash: this.loaded()?.baseCommitHash,
            commitMessage,
            policies: entries,
            removedPolicyPaths: this.deletedPolicies().map((policy) => policy.file?.policyPath ?? ''),
        };
    }

    /** Opens the review of the unsaved changes; only it saves them. */
    protected openReview(): void {
        if (!this.totalChanges() || this.editingDisabled()) {
            return;
        }
        // A class assigned as a whole that is split is listed with each test case it releases, so the review reads them as they are now.
        if (this.splitsClass()) {
            this.requestStructure();
        }
        this.reviewOpen.set(true);
        this.previewReview();
    }

    /** Shows the diff of the change as it is now; an older preview answering late is ignored, so the diff shown is always the one saved. */
    private previewReview(): void {
        const exerciseId = this.exerciseId();
        const request = ++this.reviewRequests;
        const isCurrent = () => request === this.reviewRequests && this.reviewOpen();
        this.reviewPreview.set(undefined);
        if (exerciseId === undefined || this.problems().length) {
            // The problems show in the review; the server would refuse the preview of an incomplete change anyway.
            this.reviewPreview.set({ files: [], frameworkVersion: this.loaded()?.frameworkVersion });
            return;
        }
        this.policyApi
            .previewPolicies(exerciseId, this.buildChange(), ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (preview) => {
                    if (isCurrent()) {
                        this.reviewPreview.set(preview);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (!isCurrent()) {
                        return;
                    }
                    this.reviewOpen.set(false);
                    this.showFailure(exerciseId, error);
                },
            });
    }

    /** Saves the reviewed changes with the commit message of the review. */
    protected saveReviewed(commitMessage: string): void {
        // The review of a split saves only once it lists the test cases the split releases.
        if (!this.totalChanges() || this.problems().length || this.reviewAssignmentsState() !== 'ready' || this.editingDisabled()) {
            return;
        }
        this.runSave(this.buildChange(commitMessage));
    }

    /** Saves a change; the policies of the new commit replace the unsaved changes, which only a switch of library scanning keeps. */
    private runSave(change: SandboxPolicyChange, scan?: ScanSwitch): void {
        const exerciseId = this.exerciseId();
        // While the policies load, the change may be based on a state the load is about to replace; while the card changes the repository, nothing is written.
        if (exerciseId === undefined || this.isSaving() || this.loading() || this.locked()) {
            return;
        }
        this.banner.set({ kind: 'saving' });
        this.reviewOpen.set(false);
        this.setSaving(true);
        // An answer after the editor is gone, e.g. after leaving the page, has no editor or card left to show it in.
        this.policyApi
            .savePolicies(exerciseId, change, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (result) => {
                    this.setSaving(false);
                    // A load that is still pending started before this save, so its answer is older than the policies of the save.
                    this.loadRequests++;
                    this.loading.set(false);
                    this.loadFailed.set(false);
                    this.pendingScan.set(undefined);
                    if (result.policies && scan) {
                        this.showSwitched(toLoadedPolicies(result.policies), scan === 'scanOn');
                    } else if (result.policies) {
                        this.apply(toLoadedPolicies(result.policies));
                    }
                    if (result.configuration) {
                        this.savedConfiguration = result.configuration;
                        this.configurationChange.emit(result.configuration);
                    }
                    this.banner.set({ kind: 'saved', hash: (result.policies?.lastCommit?.hash ?? result.policies?.baseCommitHash ?? '').substring(0, 7), scan });
                },
                error: (error: HttpErrorResponse) => {
                    this.setSaving(false);
                    this.pendingScan.set(undefined);
                    const errorKey = errorKeyOf(error);
                    if (errorKey === 'error.sandboxProcessingFailed') {
                        // The change is saved, only its builds did not start, so the saved policies replace the unsaved changes. A switch of library scanning
                        // saved none of them, so they are rebased onto the policies of its commit, like after a switch whose builds started.
                        if (scan) {
                            this.readSwitched(exerciseId, scan === 'scanOn');
                        } else {
                            this.dropChanges();
                        }
                        this.reloadRequested.emit();
                        this.banner.set({ kind: 'failed', message: this.errorMessage(error), action: 'resume' });
                    } else {
                        this.showFailure(exerciseId, error, scan);
                    }
                },
            });
    }

    /** Reports a refused save or preview; the unsaved changes stay. A failed switch of library scanning is repeated with the switch itself, so it offers no Retry. */
    private showFailure(exerciseId: number, error: HttpErrorResponse, scan?: ScanSwitch): void {
        if (error.status !== 409 || !errorKeyOf(error)?.startsWith('error.sandbox')) {
            this.banner.set({ kind: 'failed', message: this.errorMessage(error), action: scan ? undefined : 'retry' });
            return;
        }
        // The tests repository changed since the policies were loaded, also if an earlier save arrived although its answer was lost.
        this.outdated.set(true);
        const conflict: Banner = { kind: 'conflict' };
        this.banner.set(conflict);
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (latest) => {
                    if (this.banner() === conflict) {
                        this.banner.set({ kind: 'conflict', authorName: latest.lastCommit?.authorName, hash: latest.lastCommit?.hash?.substring(0, 7) });
                    }
                },
                error: () => undefined,
            });
    }

    /** Starts the builds of a saved change whose processing failed. */
    protected resumeProcessing(): void {
        const exerciseId = this.exerciseId();
        if (exerciseId === undefined || this.editingDisabled()) {
            return;
        }
        this.setSaving(true);
        this.sandboxApi
            .resumeProcessing(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (configuration) => {
                    this.setSaving(false);
                    this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.resumed`) });
                    this.configurationChange.emit(configuration);
                },
                error: (error: HttpErrorResponse) => {
                    this.setSaving(false);
                    this.banner.set({ kind: 'failed', message: this.errorMessage(error), action: 'resume' });
                },
            });
    }

    /** Asks before library scanning is switched. */
    protected requestScan(on: boolean): void {
        // Scanning with a policy that does not scan yet needs the Ares agent, also while others scan already.
        if (this.scanDisabled() || (on && !this.loaded()?.scanAvailable)) {
            return;
        }
        this.pendingScan.set(on);
        this.scanDialogOpen.set(true);
    }

    protected cancelScan(): void {
        this.pendingScan.set(undefined);
    }

    /** Saves the language configuration of the committed policies with library scanning switched; the unsaved changes stay unsaved. */
    protected switchScanning(): void {
        const on = this.pendingScan();
        if (on === undefined) {
            return;
        }
        // Only the policies whose scanning changes are saved.
        const policies: SandboxPolicyChangeEntry[] = this.committedPolicies()
            .filter((policy) => policy.base && scansLibraries(policy.base) !== on)
            .map((policy) => ({ previousPolicyPath: policy.file!.policyPath, document: withScanning(policy.base!, on), assignedTests: [...policy.baseTests] }));
        const scan: ScanSwitch = on ? 'scanOn' : 'scanOff';
        if (policies.length) {
            const commitMessage = this.translateService.instant(`${PREFIX}.${scan}.commitMessage`);
            this.runSave({ baseCommitHash: this.loaded()?.baseCommitHash, commitMessage, policies, removedPolicyPaths: [] }, scan);
        }
        // A save that did not start, e.g. because the policies are loading, leaves the switch as it was.
        if (!this.isSaving()) {
            this.pendingScan.set(undefined);
        }
    }

    /**
     * Reads the policies of a switch of library scanning whose save returned none, because its builds did not start, and shows them with the unsaved changes.
     * If they cannot be read, the unsaved changes keep their base, and their save reports the conflict.
     */
    private readSwitched(exerciseId: number, on: boolean): void {
        const request = ++this.loadRequests;
        this.loading.set(true);
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (policies) => {
                    if (request === this.loadRequests) {
                        this.showSwitched(toLoadedPolicies(policies), on);
                        this.loading.set(false);
                    }
                },
                error: () => {
                    if (request === this.loadRequests) {
                        this.loading.set(false);
                    }
                },
            });
    }

    /** Shows the policies after a switch of library scanning, which changed only their language configuration, so the unsaved changes apply as before. */
    private showSwitched(loaded: LoadedPolicies, on: boolean): void {
        // Without unsaved changes, the policies of the commit are simply shown.
        if (!this.totalChanges()) {
            this.apply(loaded);
            return;
        }
        const files = new Map((loaded.policies ?? []).map((file) => [file.policyPath, file]));
        // The commit may also contain a change of another instructor, which the unsaved changes would overwrite if they took it as their base; they keep
        // their base then, so that their save reports the conflict.
        if (!this.onlySwitched(files, on)) {
            this.outdated.set(true);
            return;
        }
        const switched = (policy: EditorPolicy) =>
            cloneWith(policy, {
                file: policy.file && (files.get(policy.file.policyPath) ?? policy.file),
                base: policy.base && withScanning(policy.base, on),
                working: policy.working && withScanning(policy.working, on),
            });
        this.showLoaded(loaded);
        this.policies.update((policies) => policies.map(switched));
        this.deletedPolicies.update((policies) => policies.map(switched));
    }

    /** @returns whether the committed policies differ from those the unsaved changes are based on only by the switch of library scanning */
    private onlySwitched(files: Map<string, PolicyFile>, on: boolean): boolean {
        const committed = [...this.policies(), ...this.deletedPolicies()].filter((policy) => policy.file);
        return (
            committed.length === files.size &&
            committed.every((policy) => {
                const file = files.get(policy.file!.policyPath);
                if (!file) {
                    return false;
                }
                // Every field counts, also those the summary of changes leaves out, e.g. the timeouts.
                const expected = policy.base ?? policy.file!.document;
                return isEqual(file.document, expected && withScanning(expected, on)) && isEqual(file.assignedTests ?? [], policy.baseTests);
            })
        );
    }

    /** Renders the YAML of the selected policy with the unsaved changes; a policy without changes is shown as committed. */
    protected renderYamlUnsaved(): void {
        const policy = this.selectedPolicy();
        const exerciseId = this.exerciseId();
        if (!policy || exerciseId === undefined) {
            return;
        }
        const request = ++this.yamlRequests;
        // It shows that it renders, not what an earlier request brought.
        this.yamlUnsaved.set(undefined);
        this.yamlUnsavedFailed.set(false);
        if (!policy.working || ((this.summaries().get(policy.id)?.total ?? 0) === 0 && policy.file?.content !== undefined)) {
            this.yamlUnsaved.set(policy.file?.content);
            // A read-only policy whose file could not be read, e.g. because it was deleted meanwhile, has no text to show; it does not render either.
            this.yamlUnsavedFailed.set(policy.file?.content === undefined);
            return;
        }
        if (this.problems().length) {
            // The server renders only a change it could save, so the problems in the save bar have to be fixed first.
            this.yamlUnsavedFailed.set(true);
            return;
        }
        const path = this.paths().get(policy.id) ?? '';
        this.policyApi
            .previewPolicies(exerciseId, this.buildChange(), ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (preview) => {
                    if (request === this.yamlRequests) {
                        // The server names the files by their normalized path, which differs from the requested one if a policy is referenced as ./test/A.yaml.
                        const file = preview.files?.find((candidate) => normalizedPolicyPath(candidate.path ?? '') === normalizedPolicyPath(path));
                        this.yamlUnsaved.set(file?.after ?? policy.file?.content);
                    }
                },
                error: () => {
                    if (request === this.yamlRequests) {
                        this.yamlUnsavedFailed.set(true);
                    }
                },
            });
    }

    /** Records whether a save waits for its answer and tells the card when that changes. */
    private setSaving(saving: boolean): void {
        if (this.saving() !== saving) {
            this.saving.set(saving);
            this.savingChange.emit(saving);
        }
    }

    protected dismissBanner(): void {
        this.banner.set(undefined);
    }

    /** A message about the last save no longer applies once the policies change again, unless it still offers something to do. */
    private clearSettledBanner(): void {
        const banner = this.banner();
        if (banner?.kind === 'saved' || banner?.kind === 'info' || (banner?.kind === 'failed' && banner.action !== 'resume')) {
            this.dismissBanner();
        }
    }

    /** The message of a refused request: the server's translated explanation, or a generic one. */
    private errorMessage(error: HttpErrorResponse): string {
        const body = error.error as { title?: string; detail?: string; message?: string; params?: Record<string, unknown> | null } | undefined;
        if (typeof body?.message === 'string' && body.message.startsWith('error.')) {
            const params = typeof body.params === 'object' && body.params !== null ? body.params : undefined;
            const translated: string = this.translateService.instant(body.message, params);
            if (!translated.startsWith(translationNotFoundMessage)) {
                return translated;
            }
        }
        return body?.title ?? body?.detail ?? this.translateService.instant(`${PREFIX}.banner.failedGeneric`);
    }
}

function errorKeyOf(error: HttpErrorResponse): string | undefined {
    return (error.error as { message?: string } | null | undefined)?.message;
}

/**
 * @param tests the entries of every policy after the change
 * @returns the change of an entry that a policy no longer assigns; for a test class that the change splits, i.e. some of whose test cases an entry still
 *          assigns, also the test cases that no entry assigns any more, which then run under the default policy of Ares
 */
function removal(entry: string, file: string, tests: readonly string[], structure: SandboxTestStructure | undefined): AssignmentChange {
    if (entry.includes(TEST_CASE_SEPARATOR) || !tests.some((test) => test.includes(TEST_CASE_SEPARATOR) && testClassOf(test) === entry)) {
        return { sign: '−', entry, file };
    }
    const testClass = structure?.testClasses?.find((candidate) => candidate.qualifiedName === entry);
    if (!testClass) {
        // Without the test structure, e.g. while it loads, the review does not know which test cases the split releases.
        return { sign: '−', entry, file };
    }
    // A test case whose own annotation switches the sandbox off keeps it, so the split does not release it.
    const released = [...(testClass.testCases ?? []), ...(testClass.inheritedCases ?? [])]
        .filter((testCase) => !testClass.fixedCases?.includes(testCase))
        .filter((testCase) => !tests.includes(entry + TEST_CASE_SEPARATOR + testCase));
    return { sign: '−', entry, file, released };
}

/** The options of a request whose failure the editor shows itself, in its banner or next to what failed, so no error alert pops up for it as well. */
function ownErrors(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
}
