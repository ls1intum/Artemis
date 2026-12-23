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
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { AccountService } from 'app/core/auth/account.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyChangeEntry } from 'app/openapi/model/sandbox-policy-change-entry';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { SandboxConfirmDialogComponent, SandboxTranslatable } from 'app/sandbox/manage/policy-editor/sandbox-confirm-dialog.component';
import { LoadedPolicies, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import {
    EditorPolicy,
    PolicyChangeSummary,
    TEST_CASE_SEPARATOR,
    countKey,
    editorPolicyOf,
    fileNameOf,
    isNewPolicy,
    listChanges,
    nameFromPath,
    newPolicyDocument,
    normalizedPolicyPath,
    policyPathFor,
    rebasePolicy,
    summarizeChanges,
    testClassOf,
    withAssignment,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyPanelComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-panel.component';
import { AssignmentChange, ReviewAssignmentsState, SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';
import { SandboxScanDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-scan-dialog.component';
import { SandboxYamlDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-yaml-dialog.component';

const PREFIX = 'artemisApp.sandbox.editor';

/** Separates the parts of a file's description in the review. */
const REVIEW_SEPARATOR = ' · ';

/** The end of the language configuration that switching library scanning on sets: analysing the libraries before and checking their calls while the tests run. */
const SCANNING = '_WALA_AND_INSTRUMENTATION';
/**
 * The end of every language configuration that checks the calls into the libraries students use while the tests run, which needs the Ares agent; like the
 * server, the editor counts each of them as scanning the libraries.
 */
const INSTRUMENTATION = '_INSTRUMENTATION';
/** The end of the language configuration of a policy that checks only the student code itself. */
const NOT_SCANNING = '_ARCHUNIT_AND_ASPECTJ';
/** The part of a language configuration that decides whether the libraries are scanned. */
const ANALYSIS_AND_WEAVING = /_(ARCHUNIT|WALA)_AND_(ASPECTJ|INSTRUMENTATION)$/;

/** The switch of library scanning a save makes, see {@link SaveRequest}. */
type ScanSwitch = 'scanOn' | 'scanOff';

/**
 * A save the editor sends: the unsaved changes, which the policies of the new commit replace, or a switch of library scanning, which changes only the
 * committed policies, so the unsaved changes stay on top of the new commit.
 */
interface SaveRequest {
    change: SandboxPolicyChange;
    scan?: ScanSwitch;
}

/** The message below the editor that reports a save. */
type Banner =
    | { kind: 'saving' }
    | { kind: 'saved'; hash: string; scan?: ScanSwitch }
    /**
     * A refused save, or a refused preview, for which nothing was going to be saved yet; newer names the commit the tests repository moved on to since the
     * policies were loaded, which may be the reason.
     */
    | { kind: 'failed'; message: string; preview?: true; newer?: { authorName?: string; hash: string } }
    /** Someone saved newer policies; Reload rebases the unsaved changes onto them and is offered again if reading them failed. */
    | { kind: 'conflict'; authorName?: string; hash?: string; reloadFailed?: boolean }
    /** Changed policies whose files someone deleted, renamed or broke meanwhile; their changes are kept as new policies. */
    | { kind: 'orphaned'; files: string }
    /** The change is pushed, but the builds it should start did not; Retry resumes them. */
    | { kind: 'processingFailed'; retryError?: string }
    /** A save that kept the unsaved changes, i.e. a switch of library scanning, is pushed, but reading the saved policies failed. */
    | { kind: 'readFailed' }
    /** The answer to a save was lost, so the server may have saved it or not; Retry sends the same request, which settles it. */
    | { kind: 'outcomeUnknown'; retryError?: string }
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
 * The policy editor of the sandbox card (Objective 2): the security policies of the exercise, which resources each of them permits and which test cases use
 * it. It loads the policies from the tests repository, keeps every change as an unsaved change of a working copy, and saves all of them at once in one commit
 * of the tests repository after a review of the diff. A save is refused if the policies changed in the repository meanwhile; a reload then keeps the unsaved
 * changes on top of the new commit. The sandbox card around it shows it to editors and
 * instructors of the course, who may save.
 */
@Component({
    selector: 'jhi-sandbox-policy-editor',
    templateUrl: './sandbox-policy-editor.component.html',
    styleUrl: './sandbox-policy-editor.css',
    imports: [
        RouterLink,
        TumAetUiButtonDirective,
        TumAetUiTagComponent,
        TumAetUiMessageComponent,
        TumAetUiPanelComponent,
        TumAetUiEmptyStateComponent,
        TumAetUiProgressSpinnerComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxPolicyPanelComponent,
        SandboxConfirmDialogComponent,
        SandboxReviewDialogComponent,
        SandboxYamlDialogComponent,
        SandboxScanDialogComponent,
        TumAetUiToggleSwitchComponent,
        FormsModule,
    ],
})
export class SandboxPolicyEditorComponent {
    private readonly policyApi = inject(SandboxPolicyApi);
    private readonly accountService = inject(AccountService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    /** Changes when the language or its translations change, so the texts translated in code, e.g. the save bar and the problems, follow the navbar. */
    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faLock = faLock;
    protected readonly faPlus = faPlus;
    protected readonly faRotateRight = faRotateRight;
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
    /** A save changed the tests repository, but its answer did not tell the configuration, so the card reads it again. */
    /** Emits whether the save that changed the configuration was processed, i.e. its builds started, once the editor read the saved policies. */
    readonly configurationStale = output<boolean>();
    /** Emits whether a save waits for its answer; the card must not change the tests repository meanwhile. */
    readonly savingChange = output<boolean>();

    readonly sectionCollapsed = signal(true);
    readonly loading = signal(false);
    readonly loadFailed = signal(false);
    readonly loaded = signal<LoadedPolicies | undefined>(undefined);
    readonly policies = signal<EditorPolicy[]>([]);
    /** Committed policies deleted since they were loaded; saving removes their files. */
    readonly deletedPolicies = signal<EditorPolicy[]>([]);
    readonly structure = signal<SandboxTestStructure | undefined>(undefined);
    /** Whether the last request of the test structure failed; the test cases and the review offer to retry it. */
    readonly structureFailed = signal(false);
    readonly banner = signal<Banner | undefined>(undefined);
    readonly discardOpen = signal(false);
    readonly deleteOpen = signal(false);
    readonly deletingPolicyId = signal<string | undefined>(undefined);
    readonly reviewOpen = signal(false);
    /** The rendered files of the change the review shows; undefined while they render. */
    readonly reviewPreview = signal<SandboxPolicyPreview | undefined>(undefined);
    readonly yamlOpen = signal(false);
    readonly yamlPolicyId = signal<string | undefined>(undefined);
    /** The YAML of the policy of the dialog with the unsaved changes, rendered by the server; undefined until it is rendered. */
    readonly yamlUnsaved = signal<string | undefined>(undefined);
    readonly yamlUnsavedFailed = signal(false);

    private readonly saving = signal(false);
    private newPolicyCounter = 0;
    /** The number of loads of the policies started, so only the latest one applies. */
    private loadRequests = 0;
    /** The commit the test structure was requested for, and the number of requests, so only the answer to the latest one applies. */
    private structureCommit: string | undefined;
    private structureRequests = 0;
    /**
     * The save whose push succeeded although its processing failed; Retry sends it again, and the server resumes the processing. Editing is paused until
     * then, because the answer to Retry replaces the policies.
     */
    private readonly unprocessed = signal<SaveRequest | undefined>(undefined);
    /**
     * The save whose answer was lost, e.g. to a network error, so it may be committed or not. Editing is paused until Retry sends exactly this request again:
     * the server answers the repeat of a saved change with its commit and saves one that was not, whereas a different change based on the same commit would
     * conflict with this save if it was committed.
     */
    private readonly undetermined = signal<SaveRequest | undefined>(undefined);
    /** Whether the editor reads the policies a save pushed; editing is paused until they replace the policies shown. */
    private readonly recovering = signal(false);
    /** The configuration of the last save, which the card settles on; the editor read the policies of that commit already. */
    private savedConfiguration: SandboxConfiguration | undefined;
    /** Whether a change of the card was not read because of a running save; the policies are read once the save is over and its changes are gone. */
    private reloadDeferred = false;
    /** The change of a save that failed, which Retry repeats while the unsaved changes are still the same. */
    private failedRequest: SaveRequest | undefined;
    /** The number of review previews requested, so only the answer to the latest one applies. */
    private reviewRequests = 0;
    /** The number of renderings of the unsaved YAML requested, so only the answer to the latest one applies. */
    private yamlRequests = 0;
    /** The number of lookups of who caused a conflict, so only the one of the conflict still shown applies. */
    private conflictLookups = 0;
    /**
     * Whether a pushed save changed the configuration without bringing it, so the card has to read it again once the saved policies are read; it stays set
     * while reading them fails, until a read succeeds or a save brings the configuration.
     */
    private configurationRefreshPending = false;
    /** Whether the save whose configuration is to be read again was processed; one whose processing failed still has to be resumed. */
    private refreshedSaveProcessed = false;

    readonly exerciseId = computed(() => this.programmingExercise().id);
    /** Saving needs an editor or instructor of the course, like the server requires; the card shows the editor only to them, and anyone else sees it read-only. */
    readonly canSave = computed(() => this.accountService.isAtLeastEditorForExercise(this.programmingExercise()));
    readonly isSaving = computed(() => this.saving());
    /**
     * Editing is paused while a save or a change of the card runs, while the policies load or are not loaded, since a load replaces them, while a pushed
     * save is read or waits for Retry, and for users who may not save.
     */
    readonly editingDisabled = computed(
        () =>
            this.isSaving() ||
            this.locked() ||
            !this.canSave() ||
            this.loading() ||
            this.loadFailed() ||
            !this.loaded() ||
            this.recovering() ||
            this.unprocessed() !== undefined ||
            this.undetermined() !== undefined,
    );
    /**
     * Whether Retry of a failed save is unavailable. A save whose processing failed or whose answer was lost is repeated as it was, so its Retry stays
     * available while editing waits for it, also after Retry itself failed.
     */
    readonly retryDisabled = computed(() =>
        this.unprocessed() || this.undetermined() ? this.isSaving() || this.locked() || this.loading() || !this.canSave() : this.editingDisabled(),
    );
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
    /** The translation keys of the text of a conflict, which counts the unsaved changes the editor keeps. */
    readonly conflictTextKey = computed(() => countKey(`${PREFIX}.banner.conflictText`, this.totalChanges()));
    readonly conflictTextUnknownKey = computed(() => countKey(`${PREFIX}.banner.conflictTextUnknown`, this.totalChanges()));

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
            .map((policy) => policy.base)
            .filter((document) => document !== undefined)
            .map((document) => (document.languageConfiguration ?? '').endsWith(INSTRUMENTATION));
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
    /**
     * Whether a pushed switch of library scanning still waits for its policies to be read, which the new policies then follow; a read that rebases them
     * consumes it, also after a conflict or a failed read.
     */
    private scanRecoveryPending = false;
    readonly shownScanning = computed(() => this.pendingScan() ?? this.scanning());
    /** Whether a committed policy is read-only: switching library scanning rewrites every policy, so it waits until the policy is fixed. */
    readonly scanBlockedByReadOnly = computed(() => this.committedPolicies().some((policy) => !policy.base));
    /** Starting to scan needs the Ares agent in the build; stopping it does not. */
    readonly scanUnavailable = computed(() => !this.loaded()?.scanAvailable && !this.scanning());
    readonly scanDisabled = computed(
        () =>
            this.editingDisabled() ||
            this.loading() ||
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
            // The instructor decides whether a test case removed while a newer commit assigned its whole class keeps using the policy.
            for (const conflict of policy.assignmentConflicts ?? []) {
                const testClass = conflict.testClass.substring(conflict.testClass.lastIndexOf('.') + 1);
                problems.push(this.translateService.instant(`${PREFIX}.problem.assignmentConflict`, { policy: policy.name, testClass }));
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
        for (const { test, first, second } of this.testsAssignedTwice()) {
            problems.push(this.translateService.instant(`${PREFIX}.problem.assignedTwice`, { test, first, second }));
        }
        return problems;
    });

    /**
     * The test cases two policies assign, which the server refuses: the same entry, or a test case of a class another policy assigns as a whole. The editor
     * never assigns a test case of another policy, but after Reload a policy kept as new may assign test cases that the newer commit assigns to a renamed one,
     * so the instructor decides which policy keeps them.
     */
    private readonly testsAssignedTwice = computed(() => {
        const policies = this.policies();
        const label = (policy: EditorPolicy) => policy.name || fileNameOf(this.paths().get(policy.id) ?? '');
        const wholeClasses = new Map<string, EditorPolicy>();
        policies.forEach((policy) =>
            policy.tests.filter((entry) => !entry.includes(TEST_CASE_SEPARATOR)).forEach((entry) => wholeClasses.set(entry, wholeClasses.get(entry) ?? policy)),
        );
        const owners = new Map<string, EditorPolicy>();
        const twice = new Map<string, { test: string; first: string; second: string }>();
        for (const policy of policies) {
            for (const entry of policy.tests) {
                const other = owners.get(entry) ?? (entry.includes(TEST_CASE_SEPARATOR) ? wholeClasses.get(testClassOf(entry)) : undefined);
                if (other && other.id !== policy.id && !twice.has(entry)) {
                    twice.set(entry, { test: entry.substring(testClassOf(entry).lastIndexOf('.') + 1), first: label(other), second: label(policy) });
                }
                owners.set(entry, owners.get(entry) ?? policy);
            }
        }
        return [...twice.values()];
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

    readonly yamlPolicy = computed(() => this.policies().find((policy) => policy.id === this.yamlPolicyId()));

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
    readonly discardWarning = computed<SandboxTranslatable>(() => ({ key: `${PREFIX}.discard.warning`, params: { commit: this.shortBaseCommit() ?? '' } }));

    constructor() {
        // The card settles on a new configuration after each of its changes, which may have changed the policies, so they are read again, and the unsaved
        // changes are rebased onto them. A configuration that arrives while a save runs is read once the save is over and its changes are gone: the save may
        // fail, e.g. because of the very change the configuration comes from, and the next changes have to start from the policies of that change.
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
                } else if (this.loaded() && this.totalChanges() > 0 && this.scanRecoveryPending) {
                    // A switch of library scanning saved none of the unsaved changes, so they are rebased onto the switched policies.
                    this.reload(false, true);
                } else if (this.loaded() && this.totalChanges() > 0 && !this.recovering() && !this.configurationRefreshPending) {
                    // While a pushed save waits for its policies to be read, its draft is what was saved; the policies replace it, as the Retry of that read
                    // would, instead of bringing an edit back that someone removed since.
                    this.reload(false);
                } else {
                    this.load(exerciseId);
                }
            });
        });
        // A change of the card that was not read because of a running save is read once the save is over and its changes are gone, e.g. after Discard, so new
        // changes start from it.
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
                        this.endRecovery();
                        this.apply(toLoadedPolicies(policies));
                        this.loading.set(false);
                    }
                },
                error: () => {
                    if (request === this.loadRequests) {
                        this.loading.set(false);
                        this.loadFailed.set(true);
                        this.recovering.set(false);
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
        this.closeStaleReview();
        this.setLoaded(loaded);
        this.policies.set((loaded.policies ?? []).map(editorPolicyOf));
        this.deletedPolicies.set([]);
        this.renderOpenYaml();
    }

    /** An open YAML dialog shows the policy as it is after the policies were replaced, so its unsaved YAML is rendered again, or it closes if it is gone. */
    private renderOpenYaml(): void {
        if (!this.yamlOpen()) {
            return;
        }
        if (this.yamlPolicy()) {
            this.renderYamlUnsaved();
        } else {
            this.yamlOpen.set(false);
        }
    }

    /** Takes the policies of a commit as the committed state; the unsaved YAML of the dialog belongs to the previous one, so it is rendered again. */
    private setLoaded(loaded: LoadedPolicies): void {
        this.loaded.set(loaded);
        // The test cases of another commit may differ, so the structure is read again when a dialog needs it.
        if (this.structureCommit !== loaded.baseCommitHash) {
            // A request for the structure of the previous commit that is still under way no longer applies.
            this.structureRequests++;
            this.structure.set(undefined);
            this.structureFailed.set(false);
            this.structureCommit = undefined;
        }
        this.yamlRequests++;
        this.yamlUnsaved.set(undefined);
        this.yamlUnsavedFailed.set(false);
    }

    /**
     * Loads the policies again and keeps the unsaved changes: each changed policy is rebased onto its new committed version; new policies stay. A changed
     * policy whose file someone deleted, renamed or broke meanwhile keeps its changes as a new policy.
     *
     * @param announce       whether to say that the newer policies were loaded, as after Reload; a reload after a change of the card says so only if it
     *                           moved changes to a new policy
     * @param followScanning whether the reload reads a switch of library scanning, which new policies follow
     */
    protected reload(announce = true, followScanning = false): void {
        const exerciseId = this.exerciseId();
        if (exerciseId === undefined) {
            return;
        }
        // Only the latest load applies, so an earlier one answering after it, or after a save that followed it, never brings back an older state.
        const request = ++this.loadRequests;
        this.conflictLookups++;
        this.loading.set(true);
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (policies) => {
                    if (request === this.loadRequests) {
                        this.endRecovery();
                        // A conflict, a failed reload or a refused save that offered Reload named a newer commit than the editor was based on; it is based on
                        // that commit or a later one now.
                        const banner = this.banner();
                        if (banner?.kind === 'conflict' || (banner?.kind === 'failed' && banner.newer)) {
                            this.banner.set(undefined);
                        }
                        this.reloadDeferred = false;
                        this.rebaseOnto(toLoadedPolicies(policies), announce, followScanning || this.scanRecoveryPending);
                        this.scanRecoveryPending = false;
                        this.loading.set(false);
                        this.loadFailed.set(false);
                    }
                },
                error: () => {
                    if (request === this.loadRequests) {
                        this.loading.set(false);
                        if (this.recovering()) {
                            // A pushed switch of library scanning is not shown yet, so editing stays paused until Reload reads the saved policies; the
                            // unsaved changes are kept for it. A save whose processing failed offers its own Retry instead.
                            if (!this.unprocessed()) {
                                this.banner.set({ kind: 'readFailed' });
                            }
                            return;
                        }
                        // The editor is still based on the older commit, so saving would conflict again: the banner says so and keeps offering Reload, which
                        // keeps the unsaved changes; also after a refused preview or a change of the card, whose reload has no conflict banner yet.
                        const banner = this.banner();
                        if (banner?.kind === 'processingFailed' || banner?.kind === 'saving') {
                            return;
                        }
                        this.banner.set(
                            banner?.kind === 'conflict'
                                ? { kind: 'conflict', authorName: banner.authorName, hash: banner.hash, reloadFailed: true }
                                : { kind: 'conflict', reloadFailed: true },
                        );
                    }
                },
            });
    }

    /** Once the editor read the policies a save changed, asks the card to read the configuration the save changed as well, if its answer did not bring it. */
    private notifyStaleConfiguration(): void {
        if (this.configurationRefreshPending) {
            // The save changed the configuration, too, e.g. the test classes a policy lists.
            this.configurationRefreshPending = false;
            this.configurationStale.emit(this.refreshedSaveProcessed);
        }
    }

    /**
     * Closes a review whose diff no longer shows what Save would send, because newer policies replaced or rebased the draft; a preview of the older draft
     * that answers late is ignored. The instructor opens the review again to see the change as it is now.
     */
    private closeStaleReview(): void {
        if (this.reviewOpen()) {
            this.reviewRequests++;
            this.reviewOpen.set(false);
            this.reviewPreview.set(undefined);
        }
    }

    /** Shows the loaded policies and rebases the unsaved changes made until now onto them, including those made while they were loading. */
    private rebaseOnto(loaded: LoadedPolicies, announce: boolean, followScanning = false): void {
        this.closeStaleReview();
        const previous = this.policies();
        const deleted = this.deletedPolicies();
        const changed = (policy: EditorPolicy) => !!policy.working && (this.summaries().get(policy.id)?.total ?? 0) > 0;
        this.setLoaded(loaded);
        const files = loaded.policies ?? [];
        // A changed policy whose file can no longer be edited here, e.g. because someone broke its YAML, keeps its changes as a new policy.
        const unreadable: EditorPolicy[] = [];
        const reloaded = files
            .filter((file) => !deleted.some((policy) => policy.file?.policyPath === file.policyPath))
            .map((file) => {
                const old = previous.find((candidate) => candidate.file?.policyPath === file.policyPath);
                if (old && changed(old) && !file.document) {
                    unreadable.push(old);
                }
                return old && changed(old) ? rebasePolicy(old, file) : editorPolicyOf(file);
            });
        // After library scanning was switched, a new policy follows the language configuration of the committed policies; an ordinary reload keeps its own.
        // Without the agent a new policy cannot start scanning, so it follows them only without scanning, like a policy added then.
        // Without a committed policy left to follow, e.g. after someone deleted the last one, a new policy takes the template without scanning, so it does
        // not bring scanning back that the switch turned off.
        const template = loaded.newPolicyTemplate?.languageConfiguration;
        const committed = followScanning ? (files.find((file) => file.document)?.document?.languageConfiguration ?? withoutScanning(template)) : undefined;
        const languageConfiguration = committed && !loaded.scanAvailable && committed.endsWith(INSTRUMENTATION) ? committed.replace(ANALYSIS_AND_WEAVING, NOT_SCANNING) : committed;
        const added = previous
            .filter((policy) => isNewPolicy(policy))
            .map((policy) => (policy.working && languageConfiguration ? cloneWith(policy, { working: cloneWith(policy.working, { languageConfiguration }) }) : policy));
        // A changed policy whose file someone deleted or renamed meanwhile is kept as a new policy, so the changes are not lost without a word.
        const vanished = [
            ...previous.filter(
                (policy) =>
                    !!policy.file &&
                    changed(policy) &&
                    !files.some((file) => file.policyPath === policy.file?.policyPath) &&
                    !deleted.some((candidate) => candidate.id === policy.id),
            ),
            ...unreadable,
        ];
        const takenNames = [...reloaded, ...added].map((policy) => policy.name);
        // The file a kept policy is saved to is derived from its name, so two names that differ only in characters a file name drops, e.g. Sécurité and
        // Securite, must not lead to the same file either.
        const existingPaths = files.map((file) => file.policyPath).filter((path): path is string => !!path);
        // A new policy is saved next to the first policy, in the order of paths(): the shown policies first, then the deletions it stages, so the paths
        // checked here are the ones it is saved to.
        const siblingPaths = [
            ...reloaded.map((policy) => policy.file?.policyPath),
            ...files.filter((file) => deleted.some((policy) => policy.file?.policyPath === file.policyPath)).map((file) => file.policyPath),
        ].filter((path): path is string => !!path);
        // The paths the kept policies are saved to are taken as well, including where a pending rename moves one of them.
        const takenPaths = new Set([
            ...existingPaths,
            ...reloaded.map((policy) => policyPathFor(policy.name, policy.file?.policyPath, siblingPaths)),
            ...added.map((policy) => policyPathFor(policy.name, undefined, siblingPaths)),
        ]);
        const orphaned = vanished.map((policy) => {
            const kept = this.asNewPolicy(policy, takenNames, (name) => takenPaths.has(policyPathFor(name, undefined, siblingPaths)));
            takenNames.push(kept.name);
            takenPaths.add(policyPathFor(kept.name, undefined, siblingPaths));
            // A policy kept as a new one follows a switch of library scanning like any other new policy.
            return kept.working && languageConfiguration ? cloneWith(kept, { working: cloneWith(kept.working, { languageConfiguration }) }) : kept;
        });
        this.policies.set([...reloaded, ...added, ...orphaned]);
        // A deletion stays staged for the file it names, which is read again, so its committed state is current.
        this.deletedPolicies.set(files.filter((file) => deleted.some((policy) => policy.file?.policyPath === file.policyPath)).map(editorPolicyOf));
        this.renderOpenYaml();
        if (vanished.length) {
            this.banner.set({ kind: 'orphaned', files: vanished.map((policy) => fileNameOf(policy.file?.policyPath ?? '')).join(', ') });
        } else if (announce) {
            // Changes that conflict with the newer commit are kept as well, but the instructor has to decide on them before saving.
            const key = this.policies().some((policy) => policy.assignmentConflicts?.length) ? 'reloadedWithConflicts' : 'reloaded';
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.${key}`, { hash: loaded.lastCommit?.hash?.substring(0, 7) ?? '' }) });
        }
    }

    /**
     * @param takenNames the names of the other policies; the new one gets a number if its name is taken, so it is saved to a file of its own
     * @param takesFile  whether the file a name leads to is taken already, which numbers the name as well
     * @returns the policy as a new one with all of its current rows, assignments and conflicts as unsaved changes
     */
    private asNewPolicy(policy: EditorPolicy, takenNames: readonly string[], takesFile: (name: string) => boolean): EditorPolicy {
        this.newPolicyCounter++;
        let name = policy.name;
        let number = 2;
        while (takenNames.includes(name) || takesFile(name)) {
            name = `${policy.name} ${number}`;
            number++;
        }
        return {
            id: `new-${this.newPolicyCounter}`,
            name,
            working: policy.working ? deepClone(policy.working) : undefined,
            baseTests: [],
            tests: [...policy.tests],
            baseExtraClasses: [],
            extraClasses: [...policy.extraClasses],
            // A conflict stays until the instructor decides, also when the policy's file was deleted meanwhile, as the new policy assigns the whole class too.
            assignmentConflicts: policy.assignmentConflicts ? deepClone(policy.assignmentConflicts) : undefined,
        };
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
                        // The test cases and the review offer to request the structure again; until then the dialog shows no test cases instead of waiting.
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
        // Without the agent a new policy cannot start scanning the libraries, so it starts with the same checks without scanning, which it can save.
        const language = withHelpers.working?.languageConfiguration ?? '';
        const policy =
            !this.loaded()?.scanAvailable && withHelpers.working && language.endsWith(INSTRUMENTATION)
                ? cloneWith(withHelpers, { working: cloneWith(withHelpers.working, { languageConfiguration: language.replace(ANALYSIS_AND_WEAVING, NOT_SCANNING) }) })
                : withHelpers;
        this.policies.update((policies) => [...policies, policy]);
        this.sectionCollapsed.set(false);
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

    /** Drops every unsaved change and returns to the policies as loaded. */
    protected discard(): void {
        const loaded = this.loaded();
        if (loaded) {
            this.policies.set((loaded.policies ?? []).map(editorPolicyOf));
        }
        this.deletedPolicies.set([]);
        this.banner.set(this.unprocessed() ? { kind: 'processingFailed' } : { kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.discarded`) });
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

    /** Opens the review of the unsaved changes, which shows the diff of every file the save writes before anything is saved. */
    protected openReview(): void {
        // While editing is paused, e.g. while a save whose answer was lost waits for Retry, a different change must not be sent.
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
                    // Retry opens the review again, so nothing is saved without its diff.
                    this.failedRequest = undefined;
                    this.showFailure(exerciseId, error, true);
                },
            });
    }

    /** Saves the reviewed changes with the commit message of the review. */
    protected saveReviewed(commitMessage: string): void {
        // The review of a split saves only once it lists the test cases the split releases; while editing is paused, e.g. while a save whose answer was lost
        // waits for Retry, a different change must not be sent.
        if (!this.totalChanges() || this.problems().length || this.reviewAssignmentsState() !== 'ready' || this.editingDisabled()) {
            return;
        }
        this.runSave({ change: this.buildChange(commitMessage) });
    }

    /**
     * Sends a save. The policies of the new commit replace the unsaved changes, or, for a switch of library scanning, the unsaved changes are rebased onto
     * them.
     */
    private runSave(request: SaveRequest): void {
        const change = request.change;
        const exerciseId = this.exerciseId();
        // While the policies load, the change may be based on a state the load is about to replace; while the card changes the repository, nothing is written.
        if (exerciseId === undefined || this.isSaving() || this.loading() || this.locked()) {
            return;
        }
        this.banner.set({ kind: 'saving' });
        this.setSaving(true);
        this.conflictLookups++;
        this.failedRequest = undefined;
        // An answer after the editor is gone, e.g. after leaving the page, has no editor or card left to show it in.
        this.policyApi
            .savePolicies(exerciseId, change, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (result) => {
                    this.setSaving(false);
                    this.reviewOpen.set(false);
                    // A load that is still pending started before this save, so its answer is older than the policies of the save.
                    this.loadRequests++;
                    this.loading.set(false);
                    this.loadFailed.set(false);
                    this.recovering.set(false);
                    this.unprocessed.set(undefined);
                    this.undetermined.set(undefined);
                    this.pendingScan.set(undefined);
                    this.scanRecoveryPending = false;
                    if (result.policies && request.scan) {
                        this.rebaseOnto(toLoadedPolicies(result.policies), false, true);
                    } else if (result.policies) {
                        this.apply(toLoadedPolicies(result.policies));
                    }
                    if (result.configuration) {
                        this.configurationRefreshPending = false;
                        this.savedConfiguration = result.configuration;
                        this.configurationChange.emit(result.configuration);
                    }
                    this.banner.set({ kind: 'saved', hash: (result.policies?.lastCommit?.hash ?? result.policies?.baseCommitHash ?? '').substring(0, 7), scan: request.scan });
                },
                error: (error: HttpErrorResponse) => this.onSaveFailed(exerciseId, request, error),
            });
    }

    /** Shows why a save failed and what is kept of it; the server may have committed it, pushed it without processing, or refused it. */
    private onSaveFailed(exerciseId: number, request: SaveRequest, error: HttpErrorResponse): void {
        this.setSaving(false);
        this.reviewOpen.set(false);
        this.pendingScan.set(undefined);
        const errorKey = errorKeyOf(error);
        const undetermined = this.undetermined();
        // Only these conflicts say that the policies changed since they were loaded; another one, e.g. a save of the exercise that runs at the
        // same time, only refuses the request for now, so a Retry of it may succeed later.
        if (error.status === 409 && (errorKey === 'error.sandboxPolicyChanged' || errorKey === 'error.sandboxConcurrentChange')) {
            this.onPoliciesChanged(exerciseId, request);
            return;
        }
        if (this.onPushedSave(request, errorKey)) {
            return;
        }
        if (!this.unprocessed() && isOutcomeUnknown(error, errorKey)) {
            // No answer of the server, so the save may be committed. Another change based on the same commit would conflict with it, so the editor
            // keeps exactly this request and pauses editing until Retry settles it.
            this.undetermined.set(request);
            this.banner.set({ kind: 'outcomeUnknown', retryError: undetermined ? this.errorMessage(error) : undefined });
        } else if (undetermined && error.status === 400) {
            // The server refused the repeated request as invalid, so it can never settle the lost save.
            this.undetermined.set(undefined);
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.unknownRefused`, { reason: this.errorMessage(error) }) });
            this.keepDraftAfterAbandonedRetry(undetermined);
        } else if (undetermined) {
            // Any other failure, e.g. a conflict with a save of the exercise, a failed push or a course that ended, may happen before the server compares
            // the request with the saved one, so it settles nothing: the editor keeps the request and the editing lock for the next Retry.
            this.banner.set({ kind: 'outcomeUnknown', retryError: this.errorMessage(error) });
        } else if (this.unprocessed()) {
            // A retry of a save whose processing failed: the change stays committed, so the banner keeps saying so and shows why the retry failed.
            this.banner.set({ kind: 'processingFailed', retryError: this.errorMessage(error) });
        } else {
            this.failedRequest = request;
            this.showFailure(exerciseId, error);
        }
    }

    /** Settles a save that the server refused because the policies changed since they were loaded. */
    private onPoliciesChanged(exerciseId: number, request: SaveRequest): void {
        const undetermined = this.undetermined();
        if (request === this.unprocessed()) {
            // A Retry of a pushed change that the server refuses can never succeed, because the policies changed since, so it is no longer offered.
            // The change is committed already, so the editor replaces what it shows by the current policies instead of rebasing it onto them as
            // unsaved changes; the builds of the earlier save may still not have started, which the notice says.
            this.unprocessed.set(undefined);
            this.recovering.set(false);
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.retryConflict`) });
            this.reloadAfterAbandonedRetry(request);
        } else if (undetermined) {
            // The policies changed since the save, so the server cannot tell whether it holds the lost save, and the request cannot be sent again.
            this.undetermined.set(undefined);
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.unknownConflict`) });
            this.keepDraftAfterAbandonedRetry(undetermined);
        } else {
            this.showConflict(exerciseId);
        }
    }

    /** @returns whether the server pushed the change, so the editor reads the saved policies; for a failed processing, Retry resumes it */
    private onPushedSave(request: SaveRequest, errorKey: string | undefined): boolean {
        if (errorKey === 'error.sandboxPolicySavedButNotRead') {
            // The change is pushed and processed; only reading it back failed, so the editor reads the saved policies instead of offering to save again.
            this.unprocessed.set(undefined);
            this.undetermined.set(undefined);
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.savedButNotRead`) });
            this.recovering.set(true);
            this.configurationRefreshPending = true;
            this.refreshedSaveProcessed = true;
            this.readPushed(request);
            return true;
        }
        if (errorKey === 'error.sandboxProcessingFailed') {
            // The push succeeded, so the saved policies are the pushed ones. Retry sends the same request again, whose processing the server resumes
            // instead of applying the change twice.
            this.undetermined.set(undefined);
            this.unprocessed.set(request);
            this.banner.set({ kind: 'processingFailed' });
            this.recovering.set(true);
            this.configurationRefreshPending = true;
            this.refreshedSaveProcessed = false;
            this.readPushed(request);
            return true;
        }
        return false;
    }

    /** Ends the reading of pushed policies once they are read, and says so if reading them had failed before. */
    private endRecovery(): void {
        this.notifyStaleConfiguration();
        this.recovering.set(false);
        if (this.banner()?.kind === 'readFailed') {
            this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.savedRead`) });
        }
    }

    /** Reads the saved policies again after reading them failed, keeping the unsaved changes. */
    protected rereadSaved(): void {
        if (this.recovering() && !this.loading()) {
            this.reload(false, true);
        }
    }

    /**
     * Reads the policies a save pushed. A save of the unsaved changes made exactly them, so they are replaced; a switch of library scanning kept them, so
     * they are rebased.
     */
    private readPushed(request: SaveRequest): void {
        this.scanRecoveryPending = request.scan !== undefined;
        if (request.scan !== undefined) {
            // Until the switched policies are read, the editor shows the state from before the switch, so editing waits like for any recovery read.
            this.recovering.set(true);
            this.reload(false, true);
        } else {
            this.retryLoad();
        }
    }

    /**
     * Shows why the server refused a preview or a save. The server checks the change against the current head of the tests repository, so a commit since
     * the policies were loaded, e.g. a policy someone else created with the same file name, can be the reason without a conflict of the saved policies;
     * the banner then names that commit and offers Reload as well, which keeps the unsaved changes.
     */
    private showFailure(exerciseId: number, error: HttpErrorResponse, preview?: true): void {
        const message = this.errorMessage(error);
        this.banner.set({ kind: 'failed', message, preview });
        // A later reload or save supersedes this lookup.
        const lookup = ++this.conflictLookups;
        const base = this.loaded()?.baseCommitHash;
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (latest) => {
                    const current = this.banner();
                    if (lookup === this.conflictLookups && current?.kind === 'failed' && current.message === message && latest.baseCommitHash && latest.baseCommitHash !== base) {
                        this.banner.set({ kind: 'failed', message, preview, newer: { authorName: latest.lastCommit?.authorName, hash: latest.baseCommitHash.substring(0, 7) } });
                    }
                },
                error: () => undefined,
            });
    }

    /** Reports that someone saved newer policies and names who did; the unsaved changes stay until the instructor reloads. */
    private showConflict(exerciseId: number): void {
        this.banner.set({ kind: 'conflict' });
        // A later reload or save supersedes this lookup.
        const lookup = ++this.conflictLookups;
        this.policyApi
            .getPolicies(exerciseId, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (latest) => {
                    if (lookup === this.conflictLookups && this.banner()?.kind === 'conflict') {
                        this.banner.set({ kind: 'conflict', authorName: latest.lastCommit?.authorName, hash: latest.lastCommit?.hash?.substring(0, 7) });
                    }
                },
                error: () => undefined,
            });
    }

    /**
     * Reads the current policies after the editor gave up a retained save, and then has the card read its configuration again: someone else changed the
     * repository meanwhile, e.g. the Ares version or the activation of the sandbox. The builds of the given-up save are not known to have started.
     */
    private reloadAfterAbandonedRetry(request: SaveRequest): void {
        this.configurationRefreshPending = true;
        this.refreshedSaveProcessed = false;
        // A switch of library scanning saved none of the unsaved changes, so they are rebased onto the current policies instead.
        this.readPushed(request);
    }

    /**
     * Keeps the unsaved changes after the editor gave up a save whose answer was lost: the save may never have reached the server, so the changes in the
     * editor may be their only copy. They are rebased onto the current policies, which contain the save if it was committed, so a committed save leaves no
     * changes and one that never arrived stays unsaved; a lost switch of library scanning is read from them as well. The card reads its configuration again,
     * because someone else changed the repository meanwhile, e.g. the Ares version.
     */
    private keepDraftAfterAbandonedRetry(request: SaveRequest): void {
        this.configurationRefreshPending = true;
        this.refreshedSaveProcessed = false;
        this.reload(false, request.scan !== undefined);
    }

    /**
     * Repeats a failed save. The request whose processing failed or whose answer was lost is sent again as it was. A save of the unsaved changes is repeated
     * only while they are still what the review showed; otherwise the review opens again, so that nothing is saved without its diff.
     */
    protected retrySave(): void {
        const failed = this.failedRequest;
        const pending = this.unprocessed() ?? this.undetermined();
        if (pending) {
            this.runSave(pending);
        } else if (failed && (failed.scan || JSON.stringify(this.buildChange(failed.change.commitMessage)) === JSON.stringify(failed.change))) {
            // A switch of library scanning does not depend on the unsaved changes, so it is repeated as it was.
            this.runSave(failed);
        } else {
            this.openReview();
        }
    }

    /** Asks before library scanning is switched; the switch shows the requested state until the instructor decides. */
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
        // Only the policies whose scanning changes are saved: one that already scans, or already does not, keeps its language configuration, e.g. an
        // ARCHUNIT_AND_INSTRUMENTATION policy when scanning starts with every policy, or a WALA_AND_ASPECTJ one when it stops.
        const policies: SandboxPolicyChangeEntry[] = this.committedPolicies().flatMap((policy) => {
            const current = policy.base?.languageConfiguration ?? '';
            const scanning = on ? SCANNING : NOT_SCANNING;
            const switched = current.endsWith(INSTRUMENTATION) === on ? current : current.replace(ANALYSIS_AND_WEAVING, scanning);
            return policy.base && policy.file && switched !== current
                ? [{ previousPolicyPath: policy.file.policyPath, document: cloneWith(policy.base, { languageConfiguration: switched }), assignedTests: [...policy.baseTests] }]
                : [];
        });
        if (!policies.length) {
            this.pendingScan.set(undefined);
            return;
        }
        const scan: ScanSwitch = on ? 'scanOn' : 'scanOff';
        const commitMessage = this.translateService.instant(`${PREFIX}.${scan}.commitMessage`);
        this.runSave({ change: { baseCommitHash: this.loaded()?.baseCommitHash, commitMessage, policies, removedPolicyPaths: [] }, scan });
        // A save that did not start, e.g. because the policies are loading, leaves the switch as it was.
        if (!this.isSaving()) {
            this.pendingScan.set(undefined);
        }
    }

    /** Opens the YAML file of a policy, as committed and with the unsaved changes. */
    protected openYaml(policy: EditorPolicy): void {
        this.yamlPolicyId.set(policy.id);
        this.yamlRequests++;
        this.yamlUnsaved.set(undefined);
        this.yamlUnsavedFailed.set(false);
        this.yamlOpen.set(true);
    }

    /** Renders the YAML of the policy of the dialog with the unsaved changes; a policy without changes is shown as committed. */
    protected renderYamlUnsaved(): void {
        const policy = this.yamlPolicy();
        const exerciseId = this.exerciseId();
        if (!policy || exerciseId === undefined) {
            return;
        }
        const request = ++this.yamlRequests;
        // A retry shows that it renders again, not the failure of the previous attempt.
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
        if (this.unprocessed()) {
            this.banner.set({ kind: 'processingFailed' });
        } else if (this.undetermined()) {
            this.banner.set({ kind: 'outcomeUnknown' });
        } else {
            this.banner.set(undefined);
        }
    }

    /** A message about the last save no longer applies once the policies change again. */
    private clearSettledBanner(): void {
        const kind = this.banner()?.kind;
        if (kind === 'saved' || kind === 'failed' || kind === 'info' || kind === 'orphaned') {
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

/**
 * Whether a failed request leaves open what the server did: no answer reached the client, a gateway or server failure answered without an error of
 * Artemis, or the push failed in a way that may follow a push the remote accepted, e.g. when its acknowledgment was lost. Any other refusal of Artemis
 * names its error key, and a save it refuses that way changes nothing.
 */
function isOutcomeUnknown(error: HttpErrorResponse, errorKey: string | undefined): boolean {
    return error.status === 0 || errorKey === 'error.sandboxPushFailed' || (error.status >= 500 && !errorKey?.startsWith('error.'));
}

/** @returns the language configuration of a template that does not scan the libraries, e.g. the one a policy without scanning starts with */
function withoutScanning(template: string | undefined): string | undefined {
    return template?.endsWith(INSTRUMENTATION) ? template.replace(ANALYSIS_AND_WEAVING, NOT_SCANNING) : template;
}

/** The options of a request whose failure the editor shows itself, in its banner or next to what failed, so no error alert pops up for it as well. */
function ownErrors(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
}
