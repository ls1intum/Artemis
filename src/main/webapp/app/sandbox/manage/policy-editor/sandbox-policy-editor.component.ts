import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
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
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { AccountService } from 'app/core/auth/account.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyChangeEntry } from 'app/openapi/model/sandbox-policy-change-entry';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { SandboxConfirmDialogComponent, SandboxTranslatable } from 'app/sandbox/manage/policy-editor/sandbox-confirm-dialog.component';
import { LoadedPolicies, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import {
    EditorPolicy,
    PolicyChangeSummary,
    countKey,
    editorPolicyOf,
    fileNameOf,
    isNewPolicy,
    newPolicyDocument,
    policyPathFor,
    summarizeChanges,
    withAssignment,
} from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyPanelComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-panel.component';

const PREFIX = 'artemisApp.sandbox.editor';

/** The message below the editor that reports a save. */
type Banner =
    | { kind: 'saving' }
    | { kind: 'saved'; hash: string }
    | { kind: 'failed'; message: string }
    /** The change is pushed, but the builds it should start did not; Retry resumes them. */
    | { kind: 'processingFailed'; retryError?: string }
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
 * of the tests repository. The sandbox card around it shows it to editors and instructors of the course, who may save.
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
    ],
})
export class SandboxPolicyEditorComponent {
    private readonly policyApi = inject(SandboxPolicyApi);
    private readonly accountService = inject(AccountService);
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
    protected readonly faSpinner = faSpinner;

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
    /** Whether the last request of the test structure failed; the test cases offer to retry it. */
    readonly structureFailed = signal(false);
    readonly banner = signal<Banner | undefined>(undefined);
    readonly discardOpen = signal(false);
    readonly deleteOpen = signal(false);
    readonly deletingPolicyId = signal<string | undefined>(undefined);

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
    private readonly unprocessed = signal<SandboxPolicyChange | undefined>(undefined);
    /**
     * The save whose answer was lost, e.g. to a network error, so it may be committed or not. Editing is paused until Retry sends exactly this request again:
     * the server answers the repeat of a saved change with its commit and saves one that was not, whereas a different change based on the same commit would
     * conflict with this save if it was committed.
     */
    private readonly undetermined = signal<SandboxPolicyChange | undefined>(undefined);
    /** Whether the editor reads the policies a save pushed; editing is paused until they replace the policies shown. */
    private readonly recovering = signal(false);
    /** The configuration of the last save, which the card settles on; the editor read the policies of that commit already. */
    private savedConfiguration: SandboxConfiguration | undefined;
    /** Whether a change of the card was not read because of unsaved changes; the policies are read once those are discarded or undone. */
    private reloadDeferred = false;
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
                        this.recovering.set(false);
                        if (this.configurationRefreshPending) {
                            // The save changed the configuration, too, e.g. the test classes a policy lists, but its answer did not bring it.
                            this.configurationRefreshPending = false;
                            this.configurationStale.emit(this.refreshedSaveProcessed);
                        }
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
        this.loaded.set(loaded);
        this.policies.set((loaded.policies ?? []).map(editorPolicyOf));
        this.deletedPolicies.set([]);
        // The test cases of another commit may differ, so the structure is read again when a dialog needs it.
        if (this.structureCommit !== loaded.baseCommitHash) {
            // A request for the structure of the previous commit that is still under way no longer applies.
            this.structureRequests++;
            this.structure.set(undefined);
            this.structureFailed.set(false);
            this.structureCommit = undefined;
        }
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
        const policy = withAssignment(empty, [], templatePolicy?.extraClasses ?? []);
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
    private buildChange(): SandboxPolicyChange {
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
            commitMessage: this.commitMessage(),
            policies: entries,
            removedPolicyPaths: this.deletedPolicies().map((policy) => policy.file?.policyPath ?? ''),
        };
    }

    protected save(): void {
        // While editing is paused, e.g. while a save whose answer was lost waits for Retry, a different change must not be sent.
        if (!this.totalChanges() || this.problems().length || this.editingDisabled()) {
            return;
        }
        this.runSave(this.buildChange());
    }

    /** Saves a change; the policies of the new commit replace the unsaved changes. */
    private runSave(change: SandboxPolicyChange): void {
        const exerciseId = this.exerciseId();
        // While the policies load, the change may be based on a state the load is about to replace; while the card changes the repository, nothing is written.
        if (exerciseId === undefined || this.isSaving() || this.loading() || this.locked()) {
            return;
        }
        this.banner.set({ kind: 'saving' });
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
                    this.recovering.set(false);
                    this.unprocessed.set(undefined);
                    this.undetermined.set(undefined);
                    if (result.policies) {
                        this.apply(toLoadedPolicies(result.policies));
                    }
                    if (result.configuration) {
                        this.configurationRefreshPending = false;
                        this.savedConfiguration = result.configuration;
                        this.configurationChange.emit(result.configuration);
                    }
                    this.banner.set({ kind: 'saved', hash: (result.policies?.lastCommit?.hash ?? result.policies?.baseCommitHash ?? '').substring(0, 7) });
                },
                error: (error: HttpErrorResponse) => {
                    this.setSaving(false);
                    const errorKey = errorKeyOf(error);
                    const undetermined = this.undetermined();
                    if (errorKey === 'error.sandboxPolicySavedButNotRead') {
                        // The change is pushed and processed; only reading it back failed, so the editor reads the saved policies instead of offering to save again.
                        this.unprocessed.set(undefined);
                        this.undetermined.set(undefined);
                        this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.savedButNotRead`) });
                        this.recovering.set(true);
                        this.configurationRefreshPending = true;
                        this.refreshedSaveProcessed = true;
                        this.retryLoad();
                    } else if (errorKey === 'error.sandboxProcessingFailed') {
                        // The push succeeded, so the saved policies are the pushed ones. Retry sends the same request again, whose processing the server resumes
                        // instead of applying the change twice.
                        this.undetermined.set(undefined);
                        this.unprocessed.set(change);
                        this.banner.set({ kind: 'processingFailed' });
                        this.recovering.set(true);
                        this.configurationRefreshPending = true;
                        this.refreshedSaveProcessed = false;
                        this.retryLoad();
                    } else if (this.unprocessed() && errorKey === 'error.sandboxPolicyChanged') {
                        // The policies changed since the save, so its request can no longer be sent again. The editor reads the current policies, so editing
                        // goes on from them; the builds of the earlier save may still not have started, which the banner says. Another conflict, e.g. a
                        // save of the exercise that runs at the same time, only refuses the request for now, so the editor keeps it and offers Retry.
                        this.unprocessed.set(undefined);
                        this.recovering.set(false);
                        // A notice, not a failed save: there is nothing left to retry, so it offers no Retry.
                        this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.retryConflict`) });
                        this.reloadAfterAbandonedRetry();
                    } else if (!this.unprocessed() && isOutcomeUnknown(error, errorKey)) {
                        // No answer of the server, so the save may be committed. Another change based on the same commit would conflict with it, so the editor
                        // keeps exactly this request and pauses editing until Retry settles it.
                        this.undetermined.set(change);
                        this.banner.set({ kind: 'outcomeUnknown', retryError: undetermined ? this.errorMessage(error) : undefined });
                    } else if (undetermined && errorKey === 'error.sandboxPolicyChanged') {
                        // The policies changed since the save, so the server cannot tell whether it holds the lost save, and the request cannot be sent again.
                        this.undetermined.set(undefined);
                        this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.unknownConflict`) });
                        this.keepDraftAfterAbandonedRetry();
                    } else if (undetermined && error.status === 400) {
                        // The server refused the repeated request as invalid, so it can never settle the lost save.
                        this.undetermined.set(undefined);
                        this.banner.set({ kind: 'info', text: this.translateService.instant(`${PREFIX}.banner.unknownRefused`, { reason: this.errorMessage(error) }) });
                        this.keepDraftAfterAbandonedRetry();
                    } else if (undetermined) {
                        // Any other failure, e.g. a conflict with a save of the exercise, a failed push or a course that ended, may happen before the server compares
                        // the request with the saved one, so it settles nothing: the editor keeps the request and the editing lock for the next Retry.
                        this.banner.set({ kind: 'outcomeUnknown', retryError: this.errorMessage(error) });
                    } else if (this.unprocessed()) {
                        // A retry of a save whose processing failed: the change stays committed, so the banner keeps saying so and shows why the retry failed.
                        this.banner.set({ kind: 'processingFailed', retryError: this.errorMessage(error) });
                    } else {
                        this.banner.set({ kind: 'failed', message: this.errorMessage(error) });
                    }
                },
            });
    }

    /**
     * Reads the current policies after the editor gave up a retained save, and then has the card read its configuration again: someone else changed the
     * repository meanwhile, e.g. the Ares version or the activation of the sandbox. The builds of the given-up save are not known to have started.
     */
    private reloadAfterAbandonedRetry(): void {
        this.configurationRefreshPending = true;
        this.refreshedSaveProcessed = false;
        this.retryLoad();
    }

    /**
     * Keeps the unsaved changes after the editor gave up a save whose answer was lost: the save may never have reached the server, so the changes in the
     * editor may be their only copy. The current policies, which contain the save if it was committed, are read once the changes are discarded, which the
     * discard dialog confirms. The card reads its configuration again right away, because someone else changed the repository meanwhile, e.g. the Ares
     * version.
     */
    private keepDraftAfterAbandonedRetry(): void {
        this.reloadDeferred = true;
        this.configurationStale.emit(false);
    }

    /** Repeats a failed save: the request whose processing failed or whose answer was lost, or the current unsaved changes. */
    protected retrySave(): void {
        const pending = this.unprocessed() ?? this.undetermined();
        if (pending) {
            this.runSave(pending);
        } else {
            this.save();
        }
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
        if (kind === 'saved' || kind === 'failed' || kind === 'info') {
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
 * Whether a failed request leaves open what the server did: no answer reached the client, a gateway or server failure answered without an error of
 * Artemis, or the push failed in a way that may follow a push the remote accepted, e.g. when its acknowledgment was lost. Any other refusal of Artemis
 * names its error key, and a save it refuses that way changes nothing.
 */
function isOutcomeUnknown(error: HttpErrorResponse, errorKey: string | undefined): boolean {
    return error.status === 0 || errorKey === 'error.sandboxPushFailed' || (error.status >= 500 && !errorKey?.startsWith('error.'));
}

/** The options of a request whose failure the editor shows itself, in its banner or next to what failed, so no error alert pops up for it as well. */
function ownErrors(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
}
