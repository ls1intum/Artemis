import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, model, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faRepeat } from '@fortawesome/free-solid-svg-icons/faRepeat';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { Subscription, timer } from 'rxjs';
import { switchMap, timeout } from 'rxjs/operators';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { PolicySuggestionLoopOutcome } from 'app/openapi/model/policy-suggestion-loop-outcome';
import { PolicySuggestionLoopState } from 'app/openapi/model/policy-suggestion-loop-state';
import { SandboxPolicySuggestionLoop } from 'app/openapi/model/sandbox-policy-suggestion-loop';
import { countKey } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { answered, errorKeyOf, errorMessage, ownErrors } from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion.util';

const PREFIX = 'artemisApp.sandbox.suggestion.loop';

/** How long the component waits before it asks again how far a running application is, in milliseconds. */
export const LOOP_POLL_INTERVAL = 5000;

/** After this many requests in a row failed, the component stops asking how far the application is and offers Retry. */
const MAX_FAILED_POLLS = 3;

/** How long the component waits for the answer to a question how far the application is, after which it counts as failed, in milliseconds. */
export const LOOP_POLL_REQUEST_TIMEOUT = 15000;

/** How many changes an application may save; the server accepts the same range. */
export const ROUND_OPTIONS = [1, 2, 3, 4, 5] as const;
export const DEFAULT_ROUNDS = 3;

/** The server refuses to start an application while another one of the exercise runs. */
const LOOP_RUNNING = 'error.sandboxSuggestionLoopRunning';

/**
 * Applies policy suggestions automatically: the server suggests the policies, saves the change without a review, waits for the template and solution builds
 * the save started and suggests again from their results, until the builds show no blocked access, a suggestion changes nothing or the number of rounds the
 * instructor chose is reached. The instructor confirms first that every round sends the solution to the language model and saves without a review.
 *
 * The application runs on the server, so it goes on if the dialog is closed; while it runs, the dialog neither starts a suggestion nor saves one, which the
 * server refuses as well. It can be stopped, which takes effect before its next step.
 */
@Component({
    selector: 'jhi-sandbox-policy-suggestion-loop',
    templateUrl: './sandbox-policy-suggestion-loop.component.html',
    host: { class: 'flex flex-col gap-3' },
    imports: [
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiSelectButtonComponent,
        TumAetUiTagComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class SandboxPolicySuggestionLoopComponent {
    private readonly suggestionApi = inject(SandboxPolicySuggestionApi);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly countKey = countKey;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faRepeat = faRepeat;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly roundOptions = ROUND_OPTIONS;

    readonly exerciseId = input.required<number>();
    /** Whether the dialog is open: it reads the application when it opens and stops asking how far it is when it closes. */
    readonly active = input(false);
    /** Whether the dialog lets an application start, which it does not while a suggestion runs or a save is open. */
    readonly startAllowed = input(false);
    /** Whether an application of the exercise runs, as far as the component knows; the dialog starts and saves no suggestion meanwhile. */
    readonly running = model(false);
    /** Emitted when an application started, saved a change or ended, after which the dialog reads the latest suggestion again. */
    readonly progressed = output<void>();

    /** The running application of the exercise or the last one that ended; undefined if there is none or it is not loaded. */
    readonly loop = signal<SandboxPolicySuggestionLoop | undefined>(undefined);
    readonly loadFailed = signal(false);
    /** Whether a request that starts or stops an application is under way. */
    readonly busy = signal(false);
    /** Why the server refused the last request, translated. */
    readonly failure = signal<string | undefined>(undefined);
    readonly maxRounds = signal<number>(DEFAULT_ROUNDS);
    /** Whether the instructor confirmed that every round sends the solution and saves its change without a review. */
    readonly confirmed = signal(false);

    readonly isRunning = computed(() => this.loop()?.state === PolicySuggestionLoopState.Running);
    readonly canStart = computed(() => this.startAllowed() && this.confirmed() && !this.busy() && !this.isRunning() && !this.loadFailed());
    /** The severity of the message about an application that ended. */
    readonly endSeverity = computed<'success' | 'warn' | 'error'>(() => {
        switch (this.loop()?.state) {
            case PolicySuggestionLoopState.Finished:
                // Without anything new to allow, the solution can still have blocked accesses, which the instructor has to look at.
                return this.loop()?.outcome === PolicySuggestionLoopOutcome.NothingToAllow ? 'warn' : 'success';
            case PolicySuggestionLoopState.Stopped:
                return 'warn';
            default:
                return 'error';
        }
    });

    /** The number of requests for the application, so that only the answer to the latest one applies, and none after the dialog closed. */
    private requests = 0;
    /** The number of starts and stops, so that only the answer to the latest one changes the buttons and the confirmation. */
    private commands = 0;
    /** What the component last told the dialog about, see {@link progressMark}; it is kept when the dialog closes, which reads the suggestion itself. */
    private reported?: string;
    /** Whether the answer to the latest request to stop is missing, so that the application may or may not have been asked to stop. */
    private stopUnconfirmed = false;
    private failedPolls = 0;
    private poll?: Subscription;
    /** The exercise whose application the component shows. */
    private shownExerciseId?: number;

    constructor() {
        effect(() => {
            const exerciseId = this.exerciseId();
            const active = this.active();
            untracked(() => {
                this.newRequest();
                if (exerciseId !== this.shownExerciseId) {
                    this.shownExerciseId = exerciseId;
                    this.reported = undefined;
                }
                // A start or stop whose answer is ignored from now on no longer blocks the buttons.
                this.commands++;
                this.busy.set(false);
                this.loop.set(undefined);
                this.running.set(false);
                this.failure.set(undefined);
                this.loadFailed.set(false);
                if (active && exerciseId !== undefined) {
                    this.load();
                }
            });
        });
        this.destroyRef.onDestroy(() => this.poll?.unsubscribe());
    }

    /** Reads the application again, e.g. because the server refused a suggestion while one runs that another instructor started. */
    reload(): void {
        if (this.active()) {
            this.load();
        }
    }

    /** Reads the application of the exercise, which another instructor may have started. */
    protected load(): void {
        const request = this.newRequest();
        this.loadFailed.set(false);
        this.suggestionApi
            .getPolicySuggestionLoop(this.exerciseId(), ownErrors())
            .pipe(timeout(LOOP_POLL_REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (loop) => {
                    if (request === this.requests) {
                        this.show(loop);
                    }
                },
                error: () => {
                    if (request === this.requests) {
                        this.loadFailed.set(true);
                    }
                },
            });
    }

    /** Starts an application with the number of rounds the instructor chose. */
    protected start(): void {
        if (!this.canStart()) {
            return;
        }
        const request = this.newRequest();
        const command = ++this.commands;
        this.busy.set(true);
        this.failure.set(undefined);
        // The confirmation covers this one request: the server may start the application even if its answer gets lost, and the application read
        // afterwards must not leave the confirmation in place for the next start.
        this.confirmed.set(false);
        this.suggestionApi
            .startPolicySuggestionLoop(this.exerciseId(), this.maxRounds(), ownErrors())
            // A start without an answer is treated like a lost answer: the application of the exercise is read.
            .pipe(timeout(LOOP_POLL_REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (loop) => {
                    if (command !== this.commands) {
                        // The dialog was closed or opened again meanwhile, and reads the application and the suggestion itself.
                        return;
                    }
                    this.busy.set(false);
                    if (request === this.requests) {
                        // The application started a suggestion of its own, which the dialog shows instead of the one it showed before.
                        this.show(loop, true);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (command !== this.commands) {
                        return;
                    }
                    this.busy.set(false);
                    if (request !== this.requests) {
                        return;
                    }
                    if (errorKeyOf(error) === LOOP_RUNNING || !answered(error)) {
                        // Another instructor started one meanwhile, or the server may have started this one and its answer got lost: the application of
                        // the exercise is read, so that a running one is shown and waited for instead of being started a second time.
                        this.load();
                    }
                    if (answered(error)) {
                        this.failure.set(errorMessage(this.translateService, error, `${PREFIX}.startFailed`));
                    }
                },
            });
    }

    /** Asks the running application to stop; it stops before its next step. */
    protected stop(): void {
        if (!this.isRunning() || this.busy()) {
            return;
        }
        const request = this.newRequest();
        const command = ++this.commands;
        this.busy.set(true);
        this.failure.set(undefined);
        this.stopUnconfirmed = false;
        this.suggestionApi
            // The request names the application the instructor sees, so that it does not stop one that another instructor started meanwhile.
            .stopPolicySuggestionLoop(this.exerciseId(), this.loop()?.startedAt, ownErrors())
            .pipe(timeout(LOOP_POLL_REQUEST_TIMEOUT), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (loop) => {
                    if (command !== this.commands) {
                        return;
                    }
                    this.busy.set(false);
                    if (request === this.requests) {
                        this.show(loop);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (command !== this.commands) {
                        return;
                    }
                    this.busy.set(false);
                    if (request === this.requests) {
                        // Without an answer the server may have taken the request to stop, so the message says only that it is not confirmed.
                        this.stopUnconfirmed = !answered(error);
                        this.failure.set(
                            this.stopUnconfirmed ? this.translateService.instant(`${PREFIX}.stopUnconfirmed`) : errorMessage(this.translateService, error, `${PREFIX}.stopFailed`),
                        );
                        // The application goes on, or has stopped meanwhile, so the component keeps asking how far it is.
                        this.pollLater();
                    }
                },
            });
    }

    /**
     * Shows the application and, while it runs, asks again later how far it is.
     *
     * @param started whether the application was just started here, which the dialog is told about in any case
     */
    private show(loop: SandboxPolicySuggestionLoop | null | undefined, started = false): void {
        // The server answers without content if the exercise has no application.
        const shown = loop ?? undefined;
        this.loop.set(shown);
        this.failedPolls = 0;
        this.running.set(this.isRunning());
        if (this.stopUnconfirmed && (!this.isRunning() || shown?.stopRequested)) {
            // The application took the request to stop, or ended anyway.
            this.stopUnconfirmed = false;
            this.failure.set(undefined);
        }
        this.report(shown, started);
        if (this.isRunning()) {
            this.pollLater();
        }
    }

    private pollLater(): void {
        const request = this.newRequest();
        this.poll = timer(LOOP_POLL_INTERVAL)
            .pipe(
                // A request that gets no answer would stop the questions, so it fails after a while and is asked again.
                switchMap(() => this.suggestionApi.getPolicySuggestionLoop(this.exerciseId(), ownErrors()).pipe(timeout(LOOP_POLL_REQUEST_TIMEOUT))),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (loop) => {
                    if (request === this.requests) {
                        this.show(loop);
                    }
                },
                error: () => {
                    if (request !== this.requests) {
                        return;
                    }
                    // A failed request says nothing about the application, which goes on at the server, so the component asks again a few times.
                    if (++this.failedPolls < MAX_FAILED_POLLS) {
                        this.pollLater();
                    } else {
                        this.loadFailed.set(true);
                    }
                },
            });
    }

    /**
     * Tells the dialog when an application saved a change, started another round or ended, so that it reads the latest suggestion again: once for each
     * such state, also for the first one the component reads and for an application that another instructor started meanwhile.
     */
    private report(loop: SandboxPolicySuggestionLoop | undefined, started: boolean): void {
        if (!loop) {
            if (started) {
                this.progressed.emit();
            }
            return;
        }
        const mark = progressMark(loop);
        const first = this.reported === undefined;
        if (mark === this.reported && !started) {
            return;
        }
        this.reported = mark;
        const saved = (loop.rounds ?? []).some((round) => round.savedCommitHash);
        // The dialog read the suggestion together with the first state, which only changed it if the application saved or ended.
        if (started || !first || saved || loop.state !== PolicySuggestionLoopState.Running) {
            this.progressed.emit();
        }
    }

    private newRequest(): number {
        this.poll?.unsubscribe();
        this.poll = undefined;
        return ++this.requests;
    }
}

/** What the dialog has to follow of an application: which one it is, its round, how many changes it saved and whether it still runs. */
function progressMark(loop: SandboxPolicySuggestionLoop): string {
    const saved = (loop.rounds ?? []).filter((round) => round.savedCommitHash).length;
    return `${loop.startedAt}|${loop.round}|${saved}|${loop.state}`;
}
