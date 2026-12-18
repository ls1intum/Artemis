import {
    ApplicationRef,
    ChangeDetectionStrategy,
    Component,
    ComponentRef,
    ElementRef,
    EnvironmentInjector,
    OnDestroy,
    OnInit,
    ViewContainerRef,
    afterNextRender,
    createComponent,
    effect,
    inject,
    input,
    output,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { ProgrammingExerciseGradingService } from 'app/programming/manage/services/programming-exercise-grading.service';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import { catchError, debounceTime, filter, map, mergeMap, switchMap, tap } from 'rxjs/operators';
import { Observable, Subject, Subscription, merge, of } from 'rxjs';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { ProgrammingExerciseTaskExtensionWrapper, taskRegex } from './extensions/programming-exercise-task.extension';
import { ProgrammingExercisePlantUmlExtensionWrapper } from 'app/programming/shared/instructions-render/extensions/programming-exercise-plant-uml.extension';
import { TaskArray } from 'app/programming/shared/instructions-render/task/programming-exercise-task.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { ResultApi } from 'app/openapi/api/result-api';
import { toFeedbacksOfResult } from 'app/assessment/shared/util/feedback-response.util';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { findLatestResult } from 'app/foundation/util/utils';
import { faFileAlt } from '@fortawesome/free-solid-svg-icons/faFileAlt';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { ExamExerciseUpdateHighlighterComponent } from 'app/exam/overview/exercises/exam-exercise-update-highlighter/exam-exercise-update-highlighter.component';
import { htmlForMarkdown } from 'app/foundation/util/markdown.conversion.util';
import diff from 'html-diff-ts';
import { ProgrammingExerciseInstructionService } from 'app/programming/shared/instructions-render/services/programming-exercise-instruction.service';
import { escapeStringForUseInRegex } from 'app/foundation/util/string-pure.utils';
import { ProgrammingExerciseInstructionTaskStatusComponent } from 'app/programming/shared/instructions-render/task/programming-exercise-instruction-task-status.component';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProgrammingExerciseInstructionStepWizardComponent } from './step-wizard/programming-exercise-instruction-step-wizard.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseTestCase } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { getAllResultsOfAllSubmissions } from 'app/exercise/shared/entities/submission/submission.model';
import { isAthenaAIResult, isManualResult } from 'app/exercise/result/result.utils';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { setInputs } from 'app/foundation/util/set-inputs.util';

@Component({
    selector: 'jhi-programming-exercise-instructions',
    templateUrl: './programming-exercise-instruction.component.html',
    styleUrls: ['./programming-exercise-instruction.css'],
    imports: [ProgrammingExerciseInstructionStepWizardComponent, ExamExerciseUpdateHighlighterComponent, FaIconComponent, TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProgrammingExerciseInstructionComponent implements OnInit, OnDestroy {
    private static nextInstanceId = 0;

    private viewContainerRef = inject(ViewContainerRef);
    private elementRef = inject<ElementRef<HTMLElement>>(ElementRef);
    private resultApi = inject(ResultApi);
    private participationWebsocketService = inject(ParticipationWebsocketService);
    private programmingExerciseTaskWrapper = inject(ProgrammingExerciseTaskExtensionWrapper);
    private programmingExercisePlantUmlWrapper = inject(ProgrammingExercisePlantUmlExtensionWrapper);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private programmingExerciseGradingService = inject(ProgrammingExerciseGradingService);
    private sanitizer = inject(DomSanitizer);
    private programmingExerciseInstructionService = inject(ProgrammingExerciseInstructionService);
    private appRef = inject(ApplicationRef);
    private injector = inject(EnvironmentInjector);
    private themeService = inject(ThemeService);
    private translateService = inject(TranslateService);

    // Distinguishes this component from others that show the same exercise at the same time (e.g. exercise details and online editor sidebar).
    private readonly instanceId = ProgrammingExerciseInstructionComponent.nextInstanceId++;

    readonly exercise = input<ProgrammingExercise | undefined>(undefined);
    readonly participation = input<Participation | undefined>(undefined);
    readonly generateHtmlEvents = input<Observable<void>>();
    readonly personalParticipation = input.required<boolean>();
    /** Whether a newer result of the participation replaces the shown one. False keeps the given result, e.g. for an earlier submission. */
    readonly followLatestResult = input(true);

    readonly onNoInstructionsAvailable = output();

    readonly examExerciseUpdateHighlighterComponent = viewChild(ExamExerciseUpdateHighlighterComponent);

    // Icons
    faSpinner = faSpinner;
    faFileAlt = faFileAlt;

    private problemStatement: string | undefined;
    private participationSubscription?: Subscription;
    private testCasesSubscription?: Subscription;

    protected isInitial = true;
    // Backs the template's root @if. Must be a signal: it is flipped inside async subscribe
    // callbacks, and while the loading branch is shown no other tracked signal is live in the
    // template — a plain field write would never schedule the render that swaps the branches.
    protected readonly isLoading = signal(false);
    /** Counts participation changes, so an initial-result load of an earlier participation is discarded instead of overwriting a newer result. */
    private initialResultLoad = 0;
    readonly latestResultValue = signal<Result | undefined>(undefined);
    // Page-scoped so multiple problem statements (e.g. across exam exercise tabs) don't collide.
    private taskIndex = 0;
    protected readonly tasks = signal<TaskArray>(undefined!);
    private taskComponentRefs: ComponentRef<ProgrammingExerciseInstructionTaskStatusComponent>[] = [];
    private lastRenderedProblemStatement?: string;

    get latestResult() {
        return this.latestResultValue();
    }

    set latestResult(result: Result | undefined) {
        this.latestResultValue.set(result);
        this.programmingExercisePlantUmlWrapper.setLatestResult(this.latestResultValue());
        this.programmingExercisePlantUmlWrapper.setTestCases(this.testCases);
    }

    protected readonly renderedMarkdown = signal<SafeHtml | undefined>(undefined);
    private injectableContentForMarkdownCallbacks: Array<() => void> = [];

    markdownExtensions?: MarkdownItPlugin[];
    private injectableContentFoundSubscription?: Subscription;
    private generateHtmlSubscription?: Subscription;
    private testCases?: ProgrammingExerciseTestCase[];

    private problemStatementUpdateSubject = new Subject<void>();

    private lastSeenParticipation?: Participation;
    private lastSeenProblemStatement?: string;
    private lastSeenGenerateHtmlEvents?: Observable<void>;

    constructor() {
        this.programmingExerciseTaskWrapper.viewContainerRef = this.viewContainerRef;

        // Skip the initial synchronous run so ngOnInit owns the first render.
        let firstThemeRun = true;
        effect(() => {
            this.themeService.currentTheme();
            if (firstThemeRun) {
                firstThemeRun = false;
                return;
            }
            if (this.isInitial) return;
            this.lastRenderedProblemStatement = undefined;
            untracked(() => this.updateMarkdown());
        });

        this.problemStatementUpdateSubject.pipe(debounceTime(150), takeUntilDestroyed()).subscribe(() => {
            this.updateMarkdown();
        });

        let initialized = false;
        effect(() => {
            const participation = this.participation();
            this.exercise();
            const generateHtmlEvents = this.generateHtmlEvents();

            if (!initialized) {
                initialized = true;
                this.lastSeenParticipation = participation;
                this.lastSeenGenerateHtmlEvents = generateHtmlEvents;
                return;
            }

            const participationChanged = participation !== this.lastSeenParticipation;
            const generateHtmlEventsChanged = generateHtmlEvents !== this.lastSeenGenerateHtmlEvents;
            this.lastSeenParticipation = participation;
            this.lastSeenGenerateHtmlEvents = generateHtmlEvents;
            this.processInputChanges({ participationChanged, generateHtmlEventsChanged });
        });
    }

    ngOnInit(): void {
        if (this.exercise()) {
            this.processInputChanges();
        }
    }

    private processInputChanges({ participationChanged = true, generateHtmlEventsChanged = true }: { participationChanged?: boolean; generateHtmlEventsChanged?: boolean } = {}) {
        const exercise = this.exercise();
        // an exercise that is not saved yet has no test cases
        if (exercise?.isAtLeastTutor && exercise.id !== undefined) {
            if (this.testCasesSubscription) {
                this.testCasesSubscription.unsubscribe();
            }
            this.testCasesSubscription = this.programmingExerciseGradingService
                .getTestCases(exercise.id)
                .pipe(
                    tap((testCases) => {
                        this.testCases = testCases;
                    }),
                )
                .subscribe();
        }
        // (Re-)subscribe to generateHtmlEvents whenever the input observable identity changes,
        // not only when the participation changes — otherwise a parent-pushed replacement
        // observable is silently ignored.
        if (participationChanged || generateHtmlEventsChanged) {
            if (this.generateHtmlSubscription) {
                this.generateHtmlSubscription.unsubscribe();
                this.generateHtmlSubscription = undefined;
            }
            const generateHtmlEvents = this.generateHtmlEvents();
            if (generateHtmlEvents) {
                this.generateHtmlSubscription = generateHtmlEvents.subscribe(() => {
                    this.lastRenderedProblemStatement = undefined;
                    this.updateMarkdown();
                });
            }
        }
        of(!!this.markdownExtensions)
            .pipe(
                tap((markdownExtensionsInitialized: boolean) => !markdownExtensionsInitialized && this.setupMarkdownSubscriptions()),
                map(() => participationChanged),
                tap((participationHasChanged: boolean) => {
                    if (participationHasChanged) {
                        this.isInitial = true;
                        // A pending load belongs to the previous participation: discard it and load the new one instead of skipping it.
                        this.initialResultLoad++;
                        this.isLoading.set(false);
                        // Always tear down the previous result websocket when the participation
                        // changes — including when the new participation is undefined — otherwise
                        // the stale subscription leaks and continues delivering results for the
                        // previous participation.
                        if (this.participationSubscription) {
                            this.participationSubscription.unsubscribe();
                            this.participationSubscription = undefined;
                        }
                        if (this.participation() && this.exercise() && this.followLatestResult()) {
                            this.setupResultWebsocket();
                        }
                    }
                }),
                switchMap((participationHasChanged: boolean) => {
                    const currentExercise = this.exercise();
                    if (!this.isLoading() && currentExercise && this.participation() && (this.isInitial || participationHasChanged)) {
                        this.isLoading.set(true);
                        const load = this.initialResultLoad;
                        return of(currentExercise.problemStatement).pipe(
                            tap((problemStatement) => {
                                this.problemStatement = problemStatement?.trim() || undefined;
                                this.lastSeenProblemStatement = currentExercise.problemStatement;
                            }),
                            switchMap(() => this.loadInitialResult()),
                            filter(() => load === this.initialResultLoad),
                            tap((latestResult) => {
                                this.latestResult = latestResult;
                            }),
                            tap(() => {
                                this.updateMarkdown();
                                this.isInitial = false;
                                this.isLoading.set(false);
                            }),
                        );
                    } else if (this.problemStatementHasChangedFromLast() && !this.problemStatement) {
                        // Re-assign latestResult to refresh singleton task/UML extension state.
                        this.latestResult = this.latestResultValue();
                        this.problemStatement = currentExercise?.problemStatement?.trim() || undefined;
                        this.lastSeenProblemStatement = currentExercise?.problemStatement;
                        this.problemStatementUpdateSubject.next();
                        return of(undefined);
                    } else if (currentExercise && this.problemStatementHasChangedFromLast()) {
                        this.latestResult = this.latestResultValue();
                        this.problemStatement = currentExercise.problemStatement?.trim() || undefined;
                        this.lastSeenProblemStatement = currentExercise.problemStatement;
                        this.problemStatementUpdateSubject.next();
                        return of(undefined);
                    } else {
                        return of(undefined);
                    }
                }),
            )
            .subscribe();
    }

    private problemStatementHasChangedFromLast(): boolean {
        return this.lastSeenProblemStatement !== this.exercise()?.problemStatement;
    }

    /**
     * Setup the markdown extensions for parsing the tasks and tests and subscriptions necessary to receive injectable content.
     */
    private setupMarkdownSubscriptions() {
        this.markdownExtensions = [this.programmingExerciseTaskWrapper.getExtension(), this.programmingExercisePlantUmlWrapper.getExtension()];
        if (this.injectableContentFoundSubscription) {
            this.injectableContentFoundSubscription.unsubscribe();
        }
        this.injectableContentFoundSubscription = merge(this.programmingExercisePlantUmlWrapper.subscribeForInjectableElementsFound()).subscribe((injectableCallback) => {
            this.injectableContentForMarkdownCallbacks = [...this.injectableContentForMarkdownCallbacks, injectableCallback];
        });
    }

    /**
     * Set up the websocket for retrieving build results.
     * Online updates the build logs if the result is new, otherwise doesn't react.
     */
    private setupResultWebsocket() {
        if (this.participationSubscription) {
            this.participationSubscription.unsubscribe();
        }
        this.participationSubscription = this.participationWebsocketService
            .subscribeForLatestResultOfParticipation(this.participation()!.id!, this.personalParticipation(), this.exercise())
            // AI feedback carries no test results, so the tasks keep showing the test result it was requested for
            .pipe(filter((result): result is Result => !!result && !isAthenaAIResult(result)))
            .subscribe((result: Result) => {
                this.latestResult = result;
                this.programmingExercisePlantUmlWrapper.setLatestResult(this.latestResult);
                // Invalidate the render cache since the result changed (test status colors need updating)
                this.lastRenderedProblemStatement = undefined;
                this.updateMarkdown();
            });
    }

    /**
     * Render the markdown into html.
     *
     * @param force when true, re-render even if the problem statement is unchanged (bypasses the live-preview
     *     optimization). Used when the rendered output must be rebuilt regardless of the problem statement, e.g. when an
     *     exam exercise becomes visible again and its asynchronously injected PlantUML diagrams must be re-injected.
     */
    updateMarkdown(force = false) {
        const exercise = this.exercise();
        // Skip re-render if problem statement hasn't changed (optimization for live preview)
        const currentProblemStatement = exercise?.problemStatement?.trim();
        if (!force && currentProblemStatement === this.lastRenderedProblemStatement && !this.isInitial) {
            return;
        }
        this.lastRenderedProblemStatement = currentProblemStatement;

        this.destroyTaskComponents();
        // Reset task index to start fresh for this render
        this.taskIndex = 0;
        // Set the exercise ID so PlantUML container IDs are scoped per exercise.
        // This prevents cross-contamination when multiple exercises are on the same page (e.g. in exams).
        // The instance ID additionally keeps components that show the same exercise apart.
        this.programmingExercisePlantUmlWrapper.setExerciseId(exercise?.id);
        this.programmingExercisePlantUmlWrapper.setInstanceId(this.instanceId);
        // make sure that always the correct result is set, before updating markdown
        // looks weird, but in setter of latestResult are setters of sub components invoked
        this.latestResult = this.latestResultValue();

        this.injectableContentForMarkdownCallbacks = [];
        this.renderMarkdown();
    }

    /**
     * Forces a re-render of the problem statement, bypassing the "unchanged problem statement" optimization in
     * {@link updateMarkdown}.
     *
     * In exam mode an exercise's change detection is detached while it is hidden. If a render runs during that time
     * (for example because the student rapidly switches between exercises before the asynchronous PlantUML/task
     * injection has settled), the injection can target stale or detached DOM and the rendered diagram is lost. Calling
     * this once the exercise becomes visible again re-runs the render and injection against the live DOM, reliably
     * restoring the PlantUML diagrams.
     *
     * Uses the explicit force flag rather than resetting {@link lastRenderedProblemStatement}, so it re-renders even
     * when the problem statement is undefined/empty (in that case resetting to undefined would still equal the current
     * value and the optimization would wrongly skip the re-render).
     */
    forceReRenderProblemStatement() {
        this.updateMarkdown(true);
    }

    /**
     * Destroy all dynamically created task components to prevent memory leaks.
     */
    private destroyTaskComponents(): void {
        this.taskComponentRefs.forEach((ref) => {
            // Only detach if the view hasn't been destroyed yet (e.g., during test cleanup)
            if (!ref.hostView.destroyed) {
                this.appRef.detachView(ref.hostView);
                ref.destroy();
            }
        });
        this.taskComponentRefs = [];
    }

    renderUpdatedProblemStatement() {
        this.updateMarkdown();
    }

    /**
     * This method is used for initially loading the results so that the instructions can be rendered.
     */
    loadInitialResult(): Observable<Result | undefined> {
        const participation = this.participation();
        const results = getAllResultsOfAllSubmissions(participation?.submissions);
        if (participation?.id && results.length) {
            // Get the result with the highest id (most recent result)
            const latestResult = findLatestResult(results);
            if (!latestResult) {
                return of(undefined);
            }
            if (isAthenaAIResult(latestResult)) {
                const submissionId = participation.submissions?.find((submission) => submission.results?.includes(latestResult))?.id;
                return this.loadLatestTestResultOfSubmission(submissionId);
            }
            return latestResult.feedbacks ? of(latestResult) : this.loadAndAttachResultDetails(latestResult);
        } else if (participation && participation.id) {
            // Only load results if the exercise already is in our database, otherwise there can be no build result anyway
            return this.loadLatestResult();
        } else {
            return of(undefined);
        }
    }

    /**
     * Retrieve latest result for the participation/exercise/course combination.
     * If there is no result, return undefined.
     */
    loadLatestResult(): Observable<Result | undefined> {
        return this.programmingExerciseParticipationService.getLatestResultWithFeedback(this.participation()!.id!).pipe(
            catchError(() => of(undefined)),
            mergeMap((latestResult: Result | undefined) => (latestResult && !latestResult.feedbacks ? this.loadAndAttachResultDetails(latestResult) : of(latestResult))),
        );
    }

    /**
     * AI feedback carries no test results, so the tasks show the newest other result of the submission it was requested for, like
     * the tutor assessment starts from. The participation only comes with the AI feedback then, so the other results are loaded.
     * A manual result counts only once the assessment due date has passed, as for the latest result of the editor.
     * @param submissionId the submission of the AI feedback
     */
    private loadLatestTestResultOfSubmission(submissionId: number | undefined): Observable<Result | undefined> {
        const assessmentDueDate = this.exercise()?.assessmentDueDate;
        const isVisible = (result: Result) =>
            !isAthenaAIResult(result) && (!isManualResult(result) || (!!result.completionDate && (!assessmentDueDate || dayjs().isAfter(assessmentDueDate))));
        return this.programmingExerciseParticipationService.getStudentParticipationWithAllResults(this.participation()!.id!).pipe(
            map((participation) => findLatestResult(participation.submissions?.find((submission) => submission.id === submissionId)?.results?.filter(isVisible))),
            catchError(() => of(undefined)),
            mergeMap((result) => (result ? this.loadAndAttachResultDetails(result) : of(undefined))),
        );
    }

    /**
     * Fetches details for the result (if we received one) and attach them to the result.
     * Mutates the input parameter result.
     * @param result - result to which instructions will be attached.
     */
    loadAndAttachResultDetails(result: Result): Observable<Result> {
        const currentParticipation = this.participation();
        return this.resultApi.getResultDetails(currentParticipation!.id!, result.id!).pipe(
            map((feedbacks) => {
                result.feedbacks = toFeedbacksOfResult(feedbacks, result);
                return result;
            }),
            catchError(() => of(result)),
        );
    }

    private renderMarkdown(): void {
        // Highlight differences between previous and current markdown
        const examExerciseUpdateHighlighterComponent = this.examExerciseUpdateHighlighterComponent();
        if (
            examExerciseUpdateHighlighterComponent?.showHighlightedDifferences() &&
            examExerciseUpdateHighlighterComponent.outdatedProblemStatement &&
            examExerciseUpdateHighlighterComponent.updatedProblemStatement
        ) {
            const outdatedMarkdown = htmlForMarkdown(examExerciseUpdateHighlighterComponent.outdatedProblemStatement, this.markdownExtensions ?? []);
            const updatedMarkdown = htmlForMarkdown(examExerciseUpdateHighlighterComponent.updatedProblemStatement, this.markdownExtensions ?? []);
            const diffedMarkdown = diff(outdatedMarkdown, updatedMarkdown);
            const markdownWithoutTasks = this.prepareTasks(diffedMarkdown);
            const markdownWithTableStyles = this.addStylesForTables(markdownWithoutTasks);
            // Reviewed false positive (Sonar S6268): htmlForMarkdown sanitizes the rendered HTML with DOMPurify, the later steps only add classes and task markers.
            this.renderedMarkdown.set(this.sanitizer.bypassSecurityTrustHtml(markdownWithTableStyles ?? markdownWithoutTasks)); // NOSONAR // nosemgrep
            // Differences between UMLs are ignored, and we only inject the current one (last callback)
            this.scheduleContentInjection(true);
        } else if (this.exercise()?.problemStatement?.trim()) {
            this.injectableContentForMarkdownCallbacks = [];
            const renderedProblemStatement = htmlForMarkdown(this.exercise()!.problemStatement, this.markdownExtensions ?? []);
            const markdownWithoutTasks = this.prepareTasks(renderedProblemStatement);
            const markdownWithTableStyles = this.addStylesForTables(markdownWithoutTasks);
            // Reviewed false positive (Sonar S6268): htmlForMarkdown sanitizes the rendered HTML with DOMPurify, the later steps only add classes and task markers.
            this.renderedMarkdown.set(this.sanitizer.bypassSecurityTrustHtml(markdownWithTableStyles ?? markdownWithoutTasks)); // NOSONAR // nosemgrep
            this.scheduleContentInjection(false);
        } else {
            // Clear the rendered markdown when problem statement is empty or whitespace-only
            this.renderedMarkdown.set(undefined);
            this.injectableContentForMarkdownCallbacks = [];
        }
    }

    /**
     * Schedules the injection of dynamic content (UML diagrams, task components) into the DOM.
     * Uses afterNextRender so the injection runs only after the render pass triggered by the
     * renderedMarkdown signal write has put the markdown into the DOM. A setTimeout(0) is NOT
     * sufficient under zoneless: its ordering against the change-detection scheduler is undefined,
     * so the callbacks could query for the task/UML container elements before they exist.
     * @param onlyLastCallback If true, only invokes the last callback (for diff mode where only current UML matters)
     */
    private scheduleContentInjection(onlyLastCallback: boolean): void {
        afterNextRender(
            () => {
                if (onlyLastCallback) {
                    const lastCallback = this.injectableContentForMarkdownCallbacks[this.injectableContentForMarkdownCallbacks.length - 1];
                    if (lastCallback) {
                        lastCallback();
                    }
                } else {
                    this.injectableContentForMarkdownCallbacks.forEach((callback) => callback());
                }
                this.injectTasksIntoDocument();
            },
            { injector: this.injector },
        );
    }

    addStylesForTables(markdownWithoutTasks: string): string | undefined {
        if (!markdownWithoutTasks?.includes('<table')) {
            return;
        } else {
            const parser = new DOMParser();
            const doc = parser.parseFromString(markdownWithoutTasks, 'text/html');
            const tables = doc.querySelectorAll('table');

            tables.forEach((table) => {
                table.style.maxWidth = '100%';
                table.style.overflowX = 'scroll';
                table.style.display = 'block';
                table.tabIndex = 0;
                const hasAuthoredName =
                    table.getAttribute('aria-label')?.trim() || table.getAttribute('aria-labelledby')?.trim() || table.caption?.textContent?.trim() || table.title.trim();
                if (!hasAuthoredName) {
                    table.setAttribute('aria-label', this.translateService.instant('artemisApp.programmingExercise.instructionTableLabel'));
                }
            });
            return doc.body.innerHTML;
        }
    }

    prepareTasks(problemStatementHtml: string) {
        const tasks = Array.from(problemStatementHtml.matchAll(taskRegex));
        if (!tasks) {
            return problemStatementHtml;
        }

        this.tasks.set(
            tasks
                // check that all groups (full match, name, tests) are present
                .filter((testMatch) => testMatch?.length === 3)
                .map((testMatch: RegExpMatchArray | null) => {
                    const nextIndex = this.taskIndex;
                    this.taskIndex++;
                    return {
                        id: nextIndex,
                        completeString: testMatch![0],
                        taskName: testMatch![1],
                        testIds: testMatch![2] ? this.programmingExerciseInstructionService.convertTestListToIds(testMatch![2], this.testCases) : [],
                    };
                }),
        );

        return this.tasks().reduce(
            (acc: string, { completeString: task, id }): string =>
                // Insert anchor divs into the text so that injectable elements can be inserted into them.
                // Without class="flex" the injected components height would be 0.
                // Added zero-width space as content so the div actually consumes a line to prevent a <ol> display bug in Safari
                acc.replace(new RegExp(escapeStringForUseInRegex(task), 'g'), `<div class="pe-${this.exercise()?.id}-task-${id.toString()} flex">&#8203;</div>`),
            problemStatementHtml,
        );
    }

    private injectTasksIntoDocument = () => {
        this.tasks().forEach(({ id, taskName, testIds }) => {
            // Only this component's own markdown: another instance of the same exercise on the page, e.g. the editor's hidden one, has the same class names
            const taskHtmlContainers = this.elementRef.nativeElement.getElementsByClassName(`pe-${this.exercise()?.id}-task-${id}`);

            for (let i = 0; i < taskHtmlContainers.length; i++) {
                const taskHtmlContainer = taskHtmlContainers[i];
                this.createTaskComponent(taskHtmlContainer, taskName, testIds);
            }
        });
        // Genuinely-unavoidable synchronous detectChanges: these task components live in markdown
        // HTML injected via [innerHTML], outside any template tree. appRef.attachView() registers
        // them for FUTURE app ticks but does NOT schedule an initial change-detection pass, and
        // under zoneless nothing else does — without this, the step wizard never renders.
        this.taskComponentRefs.forEach((ref) => ref.changeDetectorRef.detectChanges());
    };

    private createTaskComponent(taskHtmlContainer: Element, taskName: string, testIds: number[]) {
        const componentRef = createComponent(ProgrammingExerciseInstructionTaskStatusComponent, {
            hostElement: taskHtmlContainer,
            environmentInjector: this.injector,
        });
        setInputs(componentRef, {
            exercise: this.exercise(),
            participation: this.participation(),
            taskName,
            latestResult: this.latestResult,
            testIds,
        });
        // Track component ref for cleanup
        this.taskComponentRefs.push(componentRef);
        this.appRef.attachView(componentRef.hostView);
    }

    // Effects and problemStatementUpdateSubject clean themselves up via DestroyRef / takeUntilDestroyed;
    // only manual rxjs subscriptions are unsubscribed below.
    ngOnDestroy() {
        // Destroy dynamically created task components
        this.destroyTaskComponents();
        if (this.participationSubscription) {
            this.participationSubscription.unsubscribe();
        }
        if (this.generateHtmlSubscription) {
            this.generateHtmlSubscription.unsubscribe();
        }
        if (this.injectableContentFoundSubscription) {
            this.injectableContentFoundSubscription.unsubscribe();
        }
        if (this.testCasesSubscription) {
            this.testCasesSubscription.unsubscribe();
        }
    }
}
