import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, model, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faFloppyDisk } from '@fortawesome/free-solid-svg-icons/faFloppyDisk';
import { faMagnifyingGlass } from '@fortawesome/free-solid-svg-icons/faMagnifyingGlass';
import { faPaperPlane } from '@fortawesome/free-solid-svg-icons/faPaperPlane';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { Subscription, timer } from 'rxjs';
import { switchMap } from 'rxjs/operators';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxPolicySuggestion, SandboxPolicySuggestionFailureEnum, SandboxPolicySuggestionStateEnum } from 'app/openapi/model/sandbox-policy-suggestion';
import { countKey, fileNameOf, nameFromPath } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { AssignmentChange, SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';

const PREFIX = 'artemisApp.sandbox.suggestion';
const REVIEW_PREFIX = 'artemisApp.sandbox.editor.review';

/** Separates the parts of a text that lists several facts, like in the review. */
const SEPARATOR = ' · ';

/** How long the dialog waits before it asks again how far a running suggestion is, in milliseconds. */
export const POLL_INTERVAL = 2000;

/** After this many requests in a row failed, the dialog stops asking how far the suggestion is and offers Retry. */
const MAX_FAILED_POLLS = 3;

/** What the dialog shows, see {@link SandboxPolicySuggestionDialogComponent.view}. */
type View = 'loading' | 'loadFailed' | 'intro' | 'running' | 'succeeded' | 'failed';

/** A saved change of an exercise whose builds the server could not start. */
interface UnprocessedChange {
    exerciseId: number;
    change: SandboxPolicyChange;
}

/**
 * Suggests the security policies of a Java exercise with a language model. The dialog first says what is read and sent, because the solution is part of it,
 * then starts the suggestion on the server and asks how far it is until it ends; the suggestion goes on if the dialog is closed, and opening it again shows
 * it. A suggestion lists the accesses each test needs with the reason the model gives, and the blocked accesses that stay blocked. Nothing is saved by it: the
 * instructor reviews the diff of the policy files in the review of the policy editor and saves it as one commit, like a change made in the editor.
 */
@Component({
    selector: 'jhi-sandbox-policy-suggestion-dialog',
    templateUrl: './sandbox-policy-suggestion-dialog.component.html',
    styleUrl: '../policy-editor/sandbox-policy-editor.scss',
    imports: [
        TumAetUiDialogComponent,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTagComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        SandboxReviewDialogComponent,
    ],
})
export class SandboxPolicySuggestionDialogComponent {
    private readonly suggestionApi = inject(SandboxPolicySuggestionApi);
    private readonly policyApi = inject(SandboxPolicyApi);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly countKey = countKey;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faFloppyDisk = faFloppyDisk;
    protected readonly faMagnifyingGlass = faMagnifyingGlass;
    protected readonly faPaperPlane = faPaperPlane;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly Failure = SandboxPolicySuggestionFailureEnum;
    protected readonly reviewExplanationKey = `${PREFIX}.review.explanation`;
    protected readonly reviewAfterKey = `${PREFIX}.review.after`;
    protected readonly reviewBackKey = `${PREFIX}.review.back`;

    readonly visible = model(false);
    readonly exerciseId = input.required<number>();

    /** The latest suggestion of the exercise; undefined if there is none or it is not loaded. */
    readonly suggestion = signal<SandboxPolicySuggestion | undefined>(undefined);
    readonly loading = signal(false);
    readonly loadFailed = signal(false);
    /** Whether the request that starts a suggestion is under way. */
    readonly starting = signal(false);
    /** Why the server refused the last request, translated. */
    readonly failure = signal<string | undefined>(undefined);
    /** The short hash of the commit that saved the suggested change, or an empty text if the commit could not be read; undefined before a save. */
    readonly saved = signal<string | undefined>(undefined);
    /**
     * A saved change whose builds the server could not start; sending it again starts them instead of saving it twice. It is kept until the builds started
     * or the server refuses it for good, also while the dialog is closed, because nothing else in the dialog can start these builds.
     */
    private readonly unprocessed = signal<UnprocessedChange | undefined>(undefined);
    /** The saved change of this exercise whose builds did not start. */
    readonly pendingBuilds = computed(() => (this.unprocessed()?.exerciseId === this.exerciseId() ? this.unprocessed()?.change : undefined));

    readonly reviewOpen = signal(false);
    /** The suggestion whose change the review shows. A save writes this change and no other one. */
    private readonly reviewed = signal<SandboxPolicySuggestion | undefined>(undefined);
    /** The rendered files of the suggested change; undefined while they render. */
    readonly reviewPreview = signal<SandboxPolicyPreview | undefined>(undefined);
    readonly saving = signal(false);

    /** The number of requests for the suggestion, so that only the answer to the latest one applies, and none after the dialog closed. */
    private suggestionRequests = 0;
    /** The number of previews requested, so that only the answer to the latest one applies. */
    private reviewRequests = 0;
    private failedPolls = 0;
    private poll?: Subscription;

    readonly view = computed<View>(() => {
        if (this.loading()) {
            return 'loading';
        }
        const suggestion = this.suggestion();
        if (!suggestion) {
            return this.loadFailed() ? 'loadFailed' : 'intro';
        }
        switch (suggestion.state) {
            case SandboxPolicySuggestionStateEnum.Succeeded:
                return 'succeeded';
            case SandboxPolicySuggestionStateEnum.Failed:
                return 'failed';
            default:
                return 'running';
        }
    });

    /** The tests that need an access; a test without one keeps the policy it has and is not listed. */
    readonly testsWithAccesses = computed(() => (this.suggestion()?.tests ?? []).filter((test) => test.accesses?.length));
    readonly blockedAccesses = computed(() => (this.suggestion()?.builds ?? []).reduce((count, build) => count + (build.violations?.length ?? 0), 0));
    /**
     * Why the latest build of the solution says nothing about blocked accesses: it does not exist, or it failed before the tests ran. The suggestion then
     * rests on the code alone, which the dialog says.
     */
    readonly solutionBuildProblem = computed<'solutionMissing' | 'solutionFailed' | undefined>(() => {
        const solution = (this.suggestion()?.builds ?? []).find((build) => build.build === 'SOLUTION');
        if (!solution) {
            return undefined;
        }
        if (!solution.available) {
            return 'solutionMissing';
        }
        return solution.buildFailed ? 'solutionFailed' : undefined;
    });
    /**
     * Whether a suggestion can be started: not while a change is saved, and not while a saved change waits for its builds, which a new suggestion would
     * read the results of.
     */
    readonly canStart = computed(() => !this.starting() && !this.saving() && !this.pendingBuilds());

    /**
     * Whether the suggested change can be reviewed and saved: not after a save, not once the tests repository moved on, and not while another suggestion
     * is about to replace this one.
     */
    readonly canReview = computed(() => {
        const suggestion = this.suggestion();
        return !!suggestion?.change && !suggestion.outdated && this.saved() === undefined && this.canStart();
    });

    readonly reviewBaseCommit = computed(() => this.reviewed()?.baseCommitHash?.substring(0, 7));

    /** What each file of the review is. */
    readonly reviewDescriptions = computed(() => {
        const descriptions = new Map<string, string>();
        const newFile: string = this.translateService.instant(`${REVIEW_PREFIX}.newFile`);
        const testAnnotations: string = this.translateService.instant(`${REVIEW_PREFIX}.testAnnotations`);
        for (const file of this.reviewPreview()?.files ?? []) {
            const path = file.path ?? '';
            if (path.endsWith('.java')) {
                descriptions.set(path, testAnnotations);
            } else {
                descriptions.set(path, file.previousPath ? nameFromPath(path) : nameFromPath(path) + SEPARATOR + newFile);
            }
        }
        return descriptions;
    });

    readonly reviewAssignments = computed<AssignmentChange[]>(() =>
        (this.reviewed()?.assignmentChanges ?? []).map((change) => ({
            sign: change.assigned ? '+' : '−',
            entry: change.entry ?? '',
            file: fileNameOf(change.policyPath ?? ''),
        })),
    );

    readonly reviewSummary = computed(() => {
        const files = this.reviewed()?.change?.policies?.length ?? 0;
        const changed: string = this.translateService.instant(countKey(`${PREFIX}.review.summary`, files), { count: files });
        const basedOn: string = this.translateService.instant(`${REVIEW_PREFIX}.basedOn`, { commit: this.reviewBaseCommit() ?? '' });
        return changed + SEPARATOR + basedOn;
    });

    constructor() {
        effect(() => {
            const visible = this.visible();
            untracked(() => (visible ? this.load() : this.close()));
        });
        this.destroyRef.onDestroy(() => this.poll?.unsubscribe());
    }

    /** Reads the latest suggestion of the exercise, which may still be running or may have been made by another instructor. */
    protected load(): void {
        const request = this.newSuggestionRequest();
        this.loading.set(true);
        this.loadFailed.set(false);
        this.failure.set(undefined);
        this.saved.set(undefined);
        this.suggestionApi
            .getPolicySuggestion(this.exerciseId(), ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (suggestion) => {
                    if (request === this.suggestionRequests) {
                        this.loading.set(false);
                        this.show(suggestion);
                    }
                },
                error: () => {
                    if (request === this.suggestionRequests) {
                        this.loading.set(false);
                        this.suggestion.set(undefined);
                        this.loadFailed.set(true);
                    }
                },
            });
    }

    /** Starts a suggestion, which sends the exercise to the language model. */
    protected start(): void {
        if (!this.canStart()) {
            return;
        }
        const request = this.newSuggestionRequest();
        this.starting.set(true);
        this.failure.set(undefined);
        this.saved.set(undefined);
        this.closeReview();
        this.suggestionApi
            .startPolicySuggestion(this.exerciseId(), ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (suggestion) => {
                    this.starting.set(false);
                    if (request === this.suggestionRequests) {
                        this.show(suggestion);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    this.starting.set(false);
                    if (request !== this.suggestionRequests) {
                        return;
                    }
                    if (error.status === 409) {
                        // Someone started a suggestion for this exercise meanwhile, so that one is shown.
                        this.load();
                    } else {
                        this.failure.set(this.errorMessage(error, `${PREFIX}.startFailed`));
                    }
                },
            });
    }

    /** Opens the review of the suggested change, which shows the diff of every file a save writes. */
    protected review(): void {
        const suggestion = this.suggestion();
        const change = suggestion?.change;
        if (!change || !this.canReview()) {
            return;
        }
        const request = ++this.reviewRequests;
        this.failure.set(undefined);
        this.reviewPreview.set(undefined);
        this.reviewed.set(suggestion);
        this.reviewOpen.set(true);
        this.policyApi
            .previewPolicies(this.exerciseId(), change, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (preview) => {
                    if (request === this.reviewRequests && this.reviewOpen()) {
                        this.reviewPreview.set(preview);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (request === this.reviewRequests && this.reviewOpen()) {
                        this.closeReview();
                        this.showRefusal(error, `${PREFIX}.previewFailed`);
                    }
                },
            });
    }

    /** Saves the change the review shows, with the commit message of the review. */
    protected save(commitMessage: string): void {
        const reviewed = this.reviewed();
        if (!reviewed?.change || reviewed !== this.suggestion()) {
            // The dialog shows another suggestion by now, whose change the review did not show, so nothing is saved.
            this.closeReview();
        } else if (this.canReview()) {
            this.sendSave(cloneWith(reviewed.change, { commitMessage }), reviewed);
        }
    }

    /** Sends a saved change again whose builds did not start; the server recognises it and only starts the builds. */
    protected retrySave(): void {
        const change = this.pendingBuilds();
        if (change) {
            this.sendSave(change);
        }
    }

    /**
     * @param change   the change to save
     * @param reviewed the suggestion the change is of; undefined if a saved change is sent again to start its builds
     */
    private sendSave(change: SandboxPolicyChange, reviewed?: SandboxPolicySuggestion): void {
        if (this.saving()) {
            return;
        }
        const exerciseId = this.exerciseId();
        // The answer says how the save of this change ended, so it is only shown while the dialog still shows the exercise and the suggestion it is about.
        const shown = () => exerciseId === this.exerciseId() && (!reviewed || reviewed === this.suggestion());
        const forgetUnprocessed = () => this.unprocessed.update((unprocessed) => (unprocessed?.change === change ? undefined : unprocessed));
        this.saving.set(true);
        this.failure.set(undefined);
        this.policyApi
            .savePolicies(exerciseId, change, ownErrors())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (result) => {
                    this.saving.set(false);
                    forgetUnprocessed();
                    if (shown()) {
                        this.closeReview();
                        this.saved.set((result.policies?.lastCommit?.hash ?? result.policies?.baseCommitHash ?? '').substring(0, 7));
                    }
                },
                error: (error: HttpErrorResponse) => {
                    this.saving.set(false);
                    const errorKey = (error.error as { message?: string } | null | undefined)?.message;
                    if (errorKey === 'error.sandboxProcessingFailed') {
                        // The change is pushed, so it stays to be sent again until its builds started, whatever the dialog shows by then.
                        this.unprocessed.set({ exerciseId, change });
                    } else if (errorKey === 'error.sandboxPolicySavedButNotRead' || error.status === 409) {
                        // Either the builds started and only reading the new commit failed, or the server refuses the change for good, because the tests
                        // repository changed since: sending it again can start nothing.
                        forgetUnprocessed();
                    }
                    if (!shown()) {
                        return;
                    }
                    this.closeReview();
                    if (errorKey === 'error.sandboxPolicySavedButNotRead') {
                        this.saved.set('');
                    } else if (errorKey !== 'error.sandboxProcessingFailed') {
                        // After any other failure, e.g. a lost connection, a saved change whose builds did not start stays to be sent again.
                        this.showRefusal(error, `${PREFIX}.saveFailed`);
                    }
                },
            });
    }

    /** Shows the suggestion and, while it runs, asks again later how far it is. */
    private show(suggestion: SandboxPolicySuggestion | null | undefined): void {
        // A review shows the change of the suggestion it was opened for, so it does not stay open over another one.
        this.closeReview();
        // The server answers without content if no suggestion was made.
        this.suggestion.set(suggestion ?? undefined);
        this.failedPolls = 0;
        if (this.view() === 'running') {
            this.pollLater();
        }
    }

    private pollLater(): void {
        const request = this.newSuggestionRequest();
        this.poll = timer(POLL_INTERVAL)
            .pipe(
                switchMap(() => this.suggestionApi.getPolicySuggestion(this.exerciseId(), ownErrors())),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (suggestion) => {
                    if (request === this.suggestionRequests) {
                        this.show(suggestion);
                    }
                },
                error: () => {
                    if (request !== this.suggestionRequests) {
                        return;
                    }
                    // A failed request says nothing about the suggestion, which goes on at the server, so the dialog asks again a few times.
                    if (++this.failedPolls < MAX_FAILED_POLLS) {
                        this.pollLater();
                    } else {
                        this.suggestion.set(undefined);
                        this.loadFailed.set(true);
                    }
                },
            });
    }

    /** Stops waiting for the suggestion, which goes on at the server; an answer that is under way is ignored. */
    private close(): void {
        this.newSuggestionRequest();
        this.loading.set(false);
        this.closeReview();
    }

    /** Closes the review; the preview that is under way for it is ignored. */
    private closeReview(): void {
        this.reviewRequests++;
        this.reviewOpen.set(false);
        this.reviewed.set(undefined);
    }

    private newSuggestionRequest(): number {
        this.poll?.unsubscribe();
        this.poll = undefined;
        return ++this.suggestionRequests;
    }

    /**
     * Shows why the server refused a preview or a save. A conflict means that the tests repository has another commit than the one the suggestion was made
     * for, so the suggestion is outdated, which the dialog explains itself.
     */
    private showRefusal(error: HttpErrorResponse, fallbackKey: string): void {
        if (error.status === 409) {
            this.suggestion.update((suggestion) => (suggestion ? cloneWith(suggestion, { outdated: true }) : suggestion));
        } else {
            this.failure.set(this.errorMessage(error, fallbackKey));
        }
    }

    /** The message of a refused request: the server's translated explanation, or a generic one. */
    private errorMessage(error: HttpErrorResponse, fallbackKey: string): string {
        const body = error.error as { title?: string; detail?: string; message?: string; params?: Record<string, unknown> | null } | undefined;
        if (typeof body?.message === 'string' && body.message.startsWith('error.')) {
            const params = typeof body.params === 'object' && body.params !== null ? body.params : undefined;
            const translated: string = this.translateService.instant(body.message, params);
            if (!translated.startsWith(translationNotFoundMessage)) {
                return translated;
            }
        }
        return body?.title ?? body?.detail ?? this.translateService.instant(fallbackKey);
    }
}

/** The options of a request whose failure the dialog shows itself, so no error alert pops up for it as well. */
function ownErrors(): { context: HttpContext } {
    return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
}
