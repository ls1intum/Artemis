import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, model, signal, untracked, viewChild } from '@angular/core';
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
import { switchMap, timeout } from 'rxjs/operators';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { SandboxPolicySuggestionLoopStepEnum } from 'app/openapi/model/sandbox-policy-suggestion-loop';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxPolicySuggestion, SandboxPolicySuggestionFailureEnum, SandboxPolicySuggestionStateEnum } from 'app/openapi/model/sandbox-policy-suggestion';
import { SandboxSuggestionAccess } from 'app/openapi/model/sandbox-suggestion-access';
import { SandboxSuggestionTest } from 'app/openapi/model/sandbox-suggestion-test';
import { countKey, nameFromPath } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { AssignmentChange, SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';
import { AccountService } from 'app/core/auth/account.service';
import { KeptSave, PendingSave, SandboxPendingSaveService } from 'app/sandbox/manage/policy-suggestion/sandbox-pending-save.service';
import { SandboxPolicySuggestionLoopComponent } from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion-loop.component';
import { answered, errorKeyOf, errorMessage, ownErrors } from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion.util';

const PREFIX = 'artemisApp.sandbox.suggestion';
const REVIEW_PREFIX = 'artemisApp.sandbox.editor.review';

/** Separates the parts of a text that lists several facts, like in the review. */
const SEPARATOR = ' · ';

/** How long the dialog waits before it asks again how far a running suggestion is, in milliseconds. */
export const POLL_INTERVAL = 2000;

/** After this many requests in a row failed, the dialog stops asking how far the suggestion is and offers Retry. */
const MAX_FAILED_POLLS = 3;

/** How long the dialog waits for the answer to a question how far the suggestion is, after which it counts as failed, in milliseconds. */
export const POLL_REQUEST_TIMEOUT = 15000;
/**
 * How long the dialog waits for the answer to reading, starting or previewing a suggestion. A request without an answer by then counts as unanswered: the
 * dialog reads the suggestion again or offers to retry, instead of waiting for good.
 */
export const REQUEST_TIMEOUT = 30000;
/**
 * How long the dialog waits for the answer to a save, which pushes a commit and starts builds. A save without an answer by then may still have been
 * committed, so its request is kept and offered again, like after any other save whose answer did not arrive.
 */
export const SAVE_REQUEST_TIMEOUT = 60000;

/** What the dialog shows, see {@link SandboxPolicySuggestionDialogComponent.view}. */
type View = 'loading' | 'loadFailed' | 'intro' | 'running' | 'succeeded' | 'failed';

/** A test that needs an access, as the dialog lists it. */
/** A save that was sent, with what its answer is checked against. */
interface SentSave {
    exerciseId: number;
    save: PendingSave;
    kept: KeptSave;
    retry: boolean;
    /** Whether the dialog still shows the exercise of the save. */
    sameExercise: () => boolean;
    /** Whether the dialog still shows the suggestion of the save. */
    sameSuggestion: () => boolean;
}

interface ShownTest {
    test: SandboxSuggestionTest;
    /** Each access with the translation key of its number of threads; undefined for an access that is no thread. */
    accesses: { access: SandboxSuggestionAccess; maxThreadsKey?: string }[];
}

const SAVED_BUT_NOT_READ = 'error.sandboxPolicySavedButNotRead';
const PROCESSING_FAILED = 'error.sandboxProcessingFailed';
/** Another save of the exercise holds it for a moment, so the server refuses this one before it does anything. */
const EXERCISE_SAVE_RUNNING = 'error.exerciseSaveRunning';
/** The push was refused because the tests repository moved while the change was prepared; it does not tell whether the change is in the repository. */
const CONCURRENT_CHANGE = 'error.sandboxConcurrentChange';
/** The server refuses a save that another account sends; the dialog says the same before it sends one. */
const REVIEWED_BY_ANOTHER_USER = 'error.sandboxReviewedByAnotherUser';
/** The server starts and saves no suggestion while an automatic application of suggestions runs for the exercise. */
const LOOP_RUNNING = 'error.sandboxSuggestionLoopRunning';

/**
 * Suggests the security policies of a Java exercise with a language model. The dialog first says what is read and sent, because the solution is part of it,
 * then starts the suggestion on the server and asks how far it is until it ends; the suggestion goes on if the dialog is closed, and opening it again shows
 * it. A suggestion lists the accesses each test needs with the reason the model gives, and the blocked accesses that stay blocked. Nothing is saved by it: the
 * instructor reviews the diff of the policy files in the review of the policy editor and saves it as one commit, like a change made in the editor. Unlike
 * that one, the change is only shown and saved while the tests repository still has the commit the suggestion was made for.
 */
@Component({
    selector: 'jhi-sandbox-policy-suggestion-dialog',
    templateUrl: './sandbox-policy-suggestion-dialog.component.html',
    styleUrl: '../policy-editor/sandbox-policy-editor.css',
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
        SandboxPolicySuggestionLoopComponent,
    ],
})
export class SandboxPolicySuggestionDialogComponent {
    private readonly accountService = inject(AccountService);
    private readonly suggestionApi = inject(SandboxPolicySuggestionApi);
    private readonly pendingSaves = inject(SandboxPendingSaveService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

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
    /** The save the server confirmed last, with the short hash of its commit, or an empty text if the commit could not be read. */
    private readonly confirmedSave = signal<{ save: PendingSave; hash: string } | undefined>(undefined);
    /**
     * The short hash of the commit that saved the change of the suggestion the dialog shows, or an empty text if the commit could not be read; undefined if
     * that suggestion was not saved. It belongs to its suggestion, so it is neither shown for another one nor lost when the same one is read again.
     */
    readonly saved = computed(() => {
        const confirmed = this.confirmedSave();
        return confirmed && isSuggestionOf(this.suggestion(), confirmed.save) ? confirmed.hash : undefined;
    });
    /**
     * The save of this exercise that is not settled yet and whose answer is not under way either, so that the dialog offers to send it again. A save is
     * kept until the server answers it with a verdict, also while the dialog is closed, see {@link SandboxPendingSaveService}: it is kept from the moment
     * it is sent, so that it is still offered if the page is left or loaded again, even before the answer arrived.
     */
    readonly pendingSave = signal<KeptSave | undefined>(undefined);

    readonly reviewOpen = signal(false);
    /** The suggestion whose change the review shows. A save writes this change and no other one. */
    private readonly reviewed = signal<SandboxPolicySuggestion | undefined>(undefined);
    /** The rendered files of the suggested change; undefined while they render. */
    readonly reviewPreview = signal<SandboxPolicyPreview | undefined>(undefined);
    readonly saving = signal(false);
    /** Whether an automatic application of suggestions runs for the exercise, during which the server starts and saves no other suggestion. */
    readonly loopRunning = signal(false);
    /** The automatic application, which the dialog asks to read its state again when the server says that one runs. */
    private readonly loop = viewChild(SandboxPolicySuggestionLoopComponent);
    /**
     * Whether the dialog waits for the suggestion of a running automatic application: it shows none yet, one that was made before the application started,
     * e.g. a suggestion an instructor reviewed by hand before another one started the application, or one that ended while the application still suggests:
     * one the language model did not answer, after which the application asks again in the same round, or the succeeded one of the previous round, which
     * the server still shows while the next round starts its suggestion.
     */
    private readonly waitsForTheSuggestionOfALoop = computed(() => {
        if (!this.loopRunning()) {
            return false;
        }
        const suggestion = this.suggestion();
        const loop = this.loop()?.loop();
        const loopStartedAt = loop?.startedAt;
        if (!suggestion || (!!loopStartedAt && !!suggestion.startedAt && Date.parse(suggestion.startedAt) < Date.parse(loopStartedAt))) {
            return true;
        }
        return (
            loop?.step === SandboxPolicySuggestionLoopStepEnum.Suggesting &&
            (suggestion.state === SandboxPolicySuggestionStateEnum.Failed || suggestion.state === SandboxPolicySuggestionStateEnum.Succeeded)
        );
    });

    /** The number of requests for the suggestion, so that only the answer to the latest one applies, and none after the dialog closed. */
    private suggestionRequests = 0;
    /** The number of previews requested, so that only the answer to the latest one applies. */
    private reviewRequests = 0;
    private failedPolls = 0;
    private poll?: Subscription;
    /** The read of the suggestion that is under way; a later read or closing the dialog cancels it. */
    private loadRequest?: Subscription;
    /** The preview that is under way; closing the review or opening it again cancels it. */
    private previewRequest?: Subscription;
    /** The suggestion whose change the server refused because the tests repository changed. It stays outdated, whatever an older answer says. */
    private refused?: SandboxPolicySuggestion;
    /** The login of the account that has the review open, under which its change is saved; undefined while no review is open. */
    private reviewedBy?: string;
    /** The exercise the dialog shows; undefined until it shows its first one. */
    private shownExerciseId?: number;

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

    /**
     * The tests that need an access, each access with the translation key of its number of threads; a test without one keeps the policy it has and is not
     * listed.
     */
    readonly testsWithAccesses = computed<ShownTest[]>(() =>
        (this.suggestion()?.tests ?? [])
            .filter((test) => test.accesses?.length)
            .map((test) => ({
                test,
                accesses: (test.accesses ?? []).map((access) => ({
                    access,
                    maxThreadsKey: access.maxThreads === undefined ? undefined : countKey(`${PREFIX}.tests.maxThreads`, access.maxThreads),
                })),
            })),
    );
    /**
     * Whether a build ran tests, so that the number of blocked accesses says something: a build that did not fail can still have no test results, e.g. if
     * the tests were not found. Without one, the dialog says that there is nothing to count.
     */
    readonly testsRan = computed(() => (this.suggestion()?.builds ?? []).some((build) => build.available && !build.buildFailed && (build.testCases ?? 0) > 0));
    /** How many accesses Ares blocked in the builds; of very many of them, a build lists only the first ones. */
    readonly blockedAccesses = computed(() =>
        (this.suggestion()?.builds ?? []).reduce((count, build) => count + Math.max(build.blockedAccesses ?? 0, build.violations?.length ?? 0), 0),
    );
    /** The translation key of the number of blocked accesses. */
    readonly blockedAccessesKey = computed(() => countKey(`${PREFIX}.builds.blocked`, this.blockedAccesses()));
    /**
     * Why the latest build of the solution says nothing about blocked accesses: it does not exist, or it failed before the tests ran. The dialog says so,
     * because the accesses Ares blocked in the solution are what a suggestion learns most from.
     */
    readonly solutionBuildProblem = computed<'solutionMissing' | 'solutionFailed' | 'solutionNoTests' | undefined>(() => {
        const solution = (this.suggestion()?.builds ?? []).find((build) => build.build === 'SOLUTION');
        if (!solution) {
            return undefined;
        }
        if (!solution.available) {
            return 'solutionMissing';
        }
        if (solution.buildFailed) {
            return 'solutionFailed';
        }
        return solution.testCases ? undefined : 'solutionNoTests';
    });
    /**
     * Whether a suggestion can be started: not while a change is saved, and not before an open save is settled, because a new suggestion would be made for
     * a tests repository and for builds that this save is about to change.
     */
    readonly canStart = computed(() => !this.starting() && !this.saving() && !this.pendingSave() && !this.loopRunning());

    /**
     * Whether an automatic application of suggestions can be started: for the same reasons as a suggestion, and not while a suggestion runs or the dialog
     * reads one, because the application starts a suggestion of its own.
     */
    readonly loopStartAllowed = computed(() => {
        const shown = this.view();
        return !this.starting() && !this.saving() && !this.pendingSave() && (shown === 'intro' || shown === 'succeeded' || shown === 'failed');
    });

    /**
     * Whether the suggested change can be reviewed and saved: not after a save, not once the tests repository moved on, and not while another suggestion
     * is about to replace this one. Also not while the client reads no account: the change is saved under the account that reviews it, and the client has
     * none for as long as it reads the identity again, which it does e.g. when a change of the email address is confirmed.
     */
    readonly canReview = computed(() => {
        const suggestion = this.suggestion();
        return !!suggestion?.change && !suggestion.outdated && this.saved() === undefined && this.canStart() && !!this.accountService.userIdentity()?.login;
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
            // The whole path: policies in different folders can have the same name, and the diff names each by its path.
            file: change.policyPath ?? '',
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
            const exerciseId = this.exerciseId();
            untracked(() => this.showExercise(exerciseId));
        });
        effect(() => {
            const visible = this.visible();
            untracked(() => (visible ? this.load() : this.close()));
        });
        effect(() => {
            // A save belongs to the account that reviewed its change: the dialog offers it again whenever the client reads an account, and offers none while
            // it reads none or reads another one, which the service has no save for.
            const signedIn = !!this.accountService.userIdentity()?.login;
            untracked(() => {
                const exerciseId = this.exerciseId();
                if (this.shownExerciseId === exerciseId) {
                    this.offerPendingSave(exerciseId, signedIn ? this.pendingSaves.open(exerciseId) : undefined);
                }
            });
        });
        effect(() => {
            // An automatic application starts its suggestion a moment after it was started, so the dialog asks for it until it is there. Once reading it
            // failed several times, the dialog offers Retry instead of asking on.
            const waits = this.waitsForTheSuggestionOfALoop() && this.visible() && !this.loading() && !this.loadFailed();
            untracked(() => {
                if (waits && (!this.poll || this.poll.closed)) {
                    this.pollLater();
                }
            });
        });
        this.destroyRef.onDestroy(() => this.poll?.unsubscribe());
    }

    /**
     * Takes up the save that is open for an exercise. If the dialog showed another exercise before, it shows nothing of that one any more: everything it
     * shows belongs to one exercise, an answer that is under way for the exercise from before is ignored, and an open dialog reads the suggestion of the new
     * exercise.
     */
    private showExercise(exerciseId: number): void {
        const first = this.shownExerciseId === undefined;
        this.shownExerciseId = exerciseId;
        this.pendingSave.set(this.pendingSaves.open(exerciseId));
        if (first) {
            // The dialog was just created; opening it reads the suggestion.
            return;
        }
        this.confirmedSave.set(undefined);
        this.refused = undefined;
        this.suggestion.set(undefined);
        this.loadFailed.set(false);
        this.failure.set(undefined);
        // A review of the exercise from before does not stay open, whatever reading the new exercise brings.
        this.closeReview();
        if (this.visible()) {
            this.load();
        } else {
            this.close();
        }
    }

    /**
     * Reads the latest suggestion of the exercise, which may still be running or may have been made by another instructor.
     *
     * @param afterAStart set after a start whose answer said nothing for sure: the suggestion the dialog showed before, and why the start may have failed.
     *                    A suggestion that is not newer than that one shows that the start did not begin one, so the dialog says why.
     */
    protected load(afterAStart?: { previous?: string; failure: string }): void {
        const request = this.newSuggestionRequest();
        this.loading.set(true);
        this.loadFailed.set(false);
        this.failure.set(undefined);
        this.loadRequest?.unsubscribe();
        this.loadRequest = this.suggestionApi
            .getPolicySuggestion(this.exerciseId(), ownErrors())
            .pipe(timeout(REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (suggestion) => {
                    if (request === this.suggestionRequests) {
                        this.loading.set(false);
                        this.show(suggestion);
                        if (afterAStart && (!suggestion || suggestion.startedAt === afterAStart.previous)) {
                            this.failure.set(afterAStart.failure);
                        }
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
        const exerciseId = this.exerciseId();
        const previous = this.suggestion()?.startedAt;
        // An answer that arrives after the dialog was closed and opened again makes the dialog read the suggestion again, if it still shows the exercise.
        const reopened = () => request !== this.suggestionRequests && this.visible() && exerciseId === this.exerciseId();
        this.starting.set(true);
        this.failure.set(undefined);
        this.closeReview();
        this.suggestionApi
            .startPolicySuggestion(exerciseId, ownErrors())
            .pipe(timeout(REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (suggestion) => {
                    this.starting.set(false);
                    if (request === this.suggestionRequests) {
                        this.show(suggestion);
                    } else if (reopened()) {
                        // The dialog may have read the suggestion before this one took its place.
                        this.load();
                    }
                },
                error: (error: HttpErrorResponse) => {
                    this.starting.set(false);
                    const current = request === this.suggestionRequests;
                    if (error.status === 409 && (current || reopened())) {
                        // Someone started a suggestion for this exercise meanwhile: it is read, so that it is shown and waited for.
                        this.load();
                        if (errorKeyOf(error) === LOOP_RUNNING) {
                            // Another instructor started an automatic application, which the dialog shows and follows from now on, also after it was opened
                            // again; only the request the dialog still shows reports why it was refused.
                            if (current) {
                                this.failure.set(this.errorMessage(error, `${PREFIX}.startFailed`));
                            }
                            this.loop()?.reload();
                        }
                    } else if ((!answered(error) || error.status === 500) && (current || reopened())) {
                        // The server may have started this suggestion although its answer got lost, did not arrive in time or reports an error that occurred
                        // after the start: the suggestion of the exercise is read instead of starting another one, and the failure is shown only if it
                        // turns out that no suggestion was started.
                        this.load({ previous, failure: this.errorMessage(error, `${PREFIX}.startFailed`) });
                    } else if (current) {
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
        // The change is saved under the account that reviews it here, also if another one is signed in by the time the save is sent. There is one, because
        // the review does not open while the client reads no account.
        this.reviewedBy = this.accountService.userIdentity()?.login;
        this.previewRequest?.unsubscribe();
        this.previewRequest = this.suggestionApi
            .previewSuggestedPolicies(this.exerciseId(), change, ownErrors())
            .pipe(timeout(REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (preview) => {
                    if (request === this.reviewRequests && this.reviewOpen()) {
                        this.reviewPreview.set(preview);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (request === this.reviewRequests && this.reviewOpen()) {
                        this.closeReview();
                        this.showRefusalOfShownSuggestion(error, `${PREFIX}.previewFailed`);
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
            this.sendSave({ change: cloneWith(reviewed.change, { commitMessage }), startedAt: reviewed.startedAt, saved: false, login: this.reviewedBy }, false);
        }
    }

    /** Sends the save again that is not settled yet. The server recognises a change it already committed and then only starts the builds. */
    protected retrySave(): void {
        const pending = this.pendingSave();
        if (pending) {
            this.sendSave(pending, true);
        }
    }

    /**
     * @param save  the save to send
     * @param retry whether it was sent before
     */
    private sendSave(save: PendingSave, retry: boolean): void {
        if (this.saving()) {
            return;
        }
        const exerciseId = this.exerciseId();
        const sameExercise = () => exerciseId === this.exerciseId();
        // What the answer says about the suggestion is only shown while the dialog shows that suggestion, and not one that someone else started meanwhile.
        const sameSuggestion = () => sameExercise() && isSuggestionOf(this.suggestion(), save);
        this.failure.set(undefined);
        // The page can be left or loaded again before the answer arrives, and the server may have saved the change by then. So the request is kept first, and
        // it is not sent if the browser cannot keep it: nothing else could send that very request again.
        const { kept, notKept } = this.pendingSaves.keep(exerciseId, save);
        if (!kept) {
            this.closeReview();
            // A save of an account that is no longer signed in is not sent: the server would refuse it, and its commit would name the account that is.
            this.failure.set(this.translateService.instant(notKept === 'anotherAccount' ? REVIEWED_BY_ANOTHER_USER : `${PREFIX}.saveNotKept`));
            return;
        }
        this.saving.set(true);
        this.suggestionApi
            // The save names the account that reviewed the change: a browser holds the session of one account for all its tabs, and the server refuses a
            // save that another one sends, because its commit would name that account.
            .saveSuggestedPolicies(exerciseId, kept.login, kept.change, ownErrors())
            // A save without an answer in time is treated like one whose answer got lost: its request stays kept and is offered again.
            .pipe(timeout(SAVE_REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (result) => {
                    this.saving.set(false);
                    this.settlePendingSave(exerciseId);
                    if (sameExercise()) {
                        this.confirmedSave.set({ save, hash: (result.commitHash ?? '').substring(0, 7) });
                    }
                    if (sameSuggestion()) {
                        this.closeReview();
                    }
                },
                error: (error: HttpErrorResponse) => this.onSaveFailed(error, { exerciseId, save, kept, retry, sameExercise, sameSuggestion }),
            });
    }

    /**
     * Tells what a failed save means for its request and shows it, as far as the dialog still shows the exercise of the save.
     *
     * @param error the answer of the server
     * @param sent  the save that was sent
     */
    private onSaveFailed(error: HttpErrorResponse, sent: SentSave): void {
        this.saving.set(false);
        if (sent.sameExercise()) {
            this.closeReview();
        }
        const errorKey = errorKeyOf(error);
        if (errorKey === SAVED_BUT_NOT_READ) {
            // The change is pushed and its builds started; only reading the new commit failed.
            this.settlePendingSave(sent.exerciseId);
            if (sent.sameExercise()) {
                this.confirmedSave.set({ save: sent.save, hash: '' });
            }
        } else if (errorKey === PROCESSING_FAILED) {
            // The server saved the change and only its builds failed, which the dialog says whether or not the browser can keep that state. It keeps the
            // request as it was sent; a retry is only sent once the browser holds it, see sendSave.
            // The client may be reading the identity of the account again meanwhile, so the save that is kept is marked, not kept anew.
            const unprocessed: KeptSave = this.pendingSaves.markSaved(sent.exerciseId, sent.kept) ?? cloneWith(sent.kept, { saved: true });
            this.offerKeptSave(sent.exerciseId, unprocessed);
        } else if (errorKey === LOOP_RUNNING) {
            this.onLoopRunning(error, sent);
        } else if (isFinalRefusal(error, errorKey, sent.retry)) {
            this.onFinalRefusal(error, sent);
        } else {
            this.onSaveUnsettled(error, errorKey, sent);
        }
    }

    /**
     * Another instructor started an automatic application meanwhile. This request saved nothing, but one sent before may have, so a save that was sent
     * before stays open to be sent again; a first one is settled.
     */
    private onLoopRunning(error: HttpErrorResponse, sent: SentSave): void {
        if (sent.retry) {
            this.offerKeptSave(sent.exerciseId, sent.kept);
        } else {
            this.settlePendingSave(sent.exerciseId);
        }
        if (sent.sameExercise()) {
            this.failure.set(this.errorMessage(error, `${PREFIX}.saveFailed`));
            this.loop()?.reload();
        }
    }

    /** The server refuses the change for good, e.g. because the tests repository changed since, so sending it again can never succeed. */
    private onFinalRefusal(error: HttpErrorResponse, sent: SentSave): void {
        this.settlePendingSave(sent.exerciseId);
        if (!sent.sameExercise()) {
            return;
        }
        if (sent.sameSuggestion()) {
            this.showRefusalOfShownSuggestion(error, `${PREFIX}.saveFailed`);
        } else {
            this.showRefusal(error, `${PREFIX}.saveFailed`);
        }
    }

    /** The server gave no verdict about the change, or refused a first save because another save of the exercise was running. */
    private onSaveUnsettled(error: HttpErrorResponse, errorKey: string | undefined, sent: SentSave): void {
        if (sent.retry || errorKey !== EXERCISE_SAVE_RUNNING) {
            // Without a verdict of the server the change may be saved, so the request stays kept as it is, to be sent again. Nothing is written here: the
            // answer may be that the session ended, and the dialog writes nothing for an account that is signed out.
            this.offerKeptSave(sent.exerciseId, sent.kept);
        } else {
            // A first save that the server refused because another save of the exercise was running has saved nothing: it is reviewed and saved again.
            this.settlePendingSave(sent.exerciseId);
        }
        if (sent.sameExercise()) {
            this.failure.set(this.errorMessage(error, `${PREFIX}.saveFailed`));
        }
    }

    /** Forgets the open save of an exercise, because the server gave its verdict, and no longer offers it. */
    private settlePendingSave(exerciseId: number): void {
        this.pendingSaves.settle(exerciseId);
        this.offerPendingSave(exerciseId, undefined);
    }

    /**
     * Offers a save again once an answer about it arrived, as far as it is still the save of the account that is signed in: the account may have changed
     * while the answer was under way, and the client may be reading the identity again, during which no account is signed in.
     *
     * @param save what the dialog says about the save, which the answer of the server tells, and not what the service could keep of it
     */
    private offerKeptSave(exerciseId: number, save: KeptSave): void {
        this.offerPendingSave(exerciseId, this.pendingSaves.open(exerciseId) ? save : undefined);
    }

    /** Offers the open save of an exercise in the dialog, or none, if the dialog shows that exercise. */
    private offerPendingSave(exerciseId: number, pending: KeptSave | undefined): void {
        if (exerciseId === this.exerciseId()) {
            this.pendingSave.set(pending);
        }
    }

    /** Shows the suggestion and, while it runs, asks again later how far it is. */
    private show(suggestion: SandboxPolicySuggestion | null | undefined): void {
        // A review shows the change of the suggestion it was opened for, so it does not stay open over another one.
        this.closeReview();
        // An answer the server gave before it refused the change of this very suggestion does not bring the suggestion back as one that can be saved.
        const outdated = !!suggestion && !!this.refused && suggestion.startedAt === this.refused.startedAt && suggestion.baseCommitHash === this.refused.baseCommitHash;
        // The server answers without content if no suggestion was made.
        this.suggestion.set(outdated && suggestion ? cloneWith(suggestion, { outdated: true }) : (suggestion ?? undefined));
        this.failedPolls = 0;
        if (this.view() === 'running' || this.waitsForTheSuggestionOfALoop()) {
            this.pollLater();
        }
    }

    private pollLater(): void {
        const request = this.newSuggestionRequest();
        this.poll = timer(POLL_INTERVAL)
            .pipe(
                // A request that gets no answer would stop the questions, so it fails after a while and is asked again.
                switchMap(() => this.suggestionApi.getPolicySuggestion(this.exerciseId(), ownErrors()).pipe(timeout(POLL_REQUEST_TIMEOUT))),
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
        this.loadRequest?.unsubscribe();
        this.loading.set(false);
        this.closeReview();
    }

    /** Closes the review and cancels the preview that is under way for it. */
    private closeReview(): void {
        this.previewRequest?.unsubscribe();
        this.reviewRequests++;
        this.reviewOpen.set(false);
        this.reviewed.set(undefined);
        this.reviewedBy = undefined;
    }

    private newSuggestionRequest(): number {
        this.poll?.unsubscribe();
        this.poll = undefined;
        return ++this.suggestionRequests;
    }

    /**
     * Shows why the server refused a preview or a save of the change of the suggestion the dialog shows. A conflict means that the tests repository has
     * another commit than the one the change was made for, so the suggestion is outdated, which the dialog explains itself.
     */
    private showRefusalOfShownSuggestion(error: HttpErrorResponse, fallbackKey: string): void {
        if (error.status === 409) {
            this.refused = this.suggestion();
            this.suggestion.update((suggestion) => (suggestion ? cloneWith(suggestion, { outdated: true }) : suggestion));
        } else {
            this.showRefusal(error, fallbackKey);
        }
    }

    /** Shows why the server refused a preview or a save, e.g. of a change of a suggestion the dialog no longer shows. */
    private showRefusal(error: HttpErrorResponse, fallbackKey: string): void {
        this.failure.set(this.errorMessage(error, fallbackKey));
    }

    /** The message of a refused request: the server's translated explanation, or a generic one. */
    private errorMessage(error: HttpErrorResponse, fallbackKey: string): string {
        return errorMessage(this.translateService, error, fallbackKey);
    }
}

/** Whether a suggestion is the one whose change a save writes. */
function isSuggestionOf(suggestion: SandboxPolicySuggestion | undefined, save: PendingSave): boolean {
    return !!suggestion && suggestion.startedAt === save.startedAt && suggestion.baseCommitHash === save.change.baseCommitHash;
}

/**
 * Whether a save is not kept to be sent again, because the server answered it with a refusal that does not pass. The save can still succeed after no answer
 * and after a server error, and after a refusal that passes: the server was too busy, or another save of the exercise was running.
 *
 * A session that ended (401) is refused before the server looks at the request. A save that is sent for the first time is therefore not saved and not kept.
 * Of a save that was sent before, the refusal says nothing, so that one stays kept for its account, see {@link SandboxPendingSaveService}.
 *
 * The same holds for a retry whose push was refused because the tests repository moved while it was prepared: the earlier send of the same request may have
 * pushed the change in between. The server then reads the repository again and recognises the change, so this answer only comes if that read was overtaken
 * as well; the request stays kept until the server confirms that the change is absent, which it does with another refusal.
 *
 * @param retry whether the save was sent before
 */
function isFinalRefusal(error: HttpErrorResponse, errorKey: string | undefined, retry: boolean): boolean {
    if (error.status === 401 || errorKey === CONCURRENT_CHANGE) {
        return !retry;
    }
    // A save that another account sends is refused with 403; the account that reviewed the change can still send it once it is signed in again.
    const passes = error.status === 403 || error.status === 408 || error.status === 429 || errorKey === EXERCISE_SAVE_RUNNING;
    return error.status >= 400 && error.status < 500 && !passes;
}
