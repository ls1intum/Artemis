import { ProblemStatementRenderService, StatementSource } from 'app/exercise/services/problem-statement-render.service';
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
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import { catchError, debounceTime, filter, map, mergeMap, switchMap, takeUntil, tap } from 'rxjs/operators';
import { Observable, Subject, Subscription, forkJoin, merge, of } from 'rxjs';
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
import { compareStatements } from 'app/exercise/util/statement-comparison.util';
import { ProgrammingExerciseInstructionService } from 'app/programming/shared/instructions-render/services/programming-exercise-instruction.service';
import { escapeStringForUseInRegex } from 'app/foundation/util/string-pure.utils';
import { ProgrammingExerciseInstructionTaskStatusComponent } from 'app/programming/shared/instructions-render/task/programming-exercise-instruction-task-status.component';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProgrammingExerciseInstructionStepWizardComponent } from './step-wizard/programming-exercise-instruction-step-wizard.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseTestCase } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { getAllResultsOfAllSubmissions } from 'app/exercise/shared/entities/submission/submission.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { setInputs } from 'app/foundation/util/set-inputs.util';

/** The element in which the server renders a task. */
const TASK_MARKER = '.artemis-task[data-task-name][data-test-ids]';

@Component({
    selector: 'jhi-programming-exercise-instructions',
    templateUrl: './programming-exercise-instruction.component.html',
    styleUrls: ['./programming-exercise-instruction.css'],
    imports: [ExerciseStatementStylesDirective, ProgrammingExerciseInstructionStepWizardComponent, ExamExerciseUpdateHighlighterComponent, FaIconComponent, TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProgrammingExerciseInstructionComponent implements OnInit, OnDestroy {
    private static nextInstanceId = 0;

    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly statementRenderer = inject(ProblemStatementRenderService);
    private viewContainerRef = inject(ViewContainerRef);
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

    readonly onNoInstructionsAvailable = output();

    readonly examExerciseUpdateHighlighterComponent = viewChild(ExamExerciseUpdateHighlighterComponent);

    // Icons
    faSpinner = faSpinner;
    faFileAlt = faFileAlt;

    private problemStatement: string | undefined;
    readonly liveExam = input(false);
    readonly statementSource = input<'saved' | 'preview'>();
    private readonly resultReset = new Subject<void>();
    private renderRevision = 0;
    private statementSubscription?: Subscription;
    /** The exercise and Markdown of the formatted statement on the screen. */
    private formatted?: { exerciseId?: number; source: string };
    private participationSubscription?: Subscription;
    private testCasesSubscription?: Subscription;

    protected isInitial = true;
    // Backs the template's root @if. Must be a signal: it is flipped inside async subscribe
    // callbacks, and while the loading branch is shown no other tracked signal is live in the
    // template — a plain field write would never schedule the render that swaps the branches.
    protected readonly isLoading = signal(false);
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
            untracked(() => {
                if (participationChanged) {
                    this.resultReset.next();
                    this.statementSubscription?.unsubscribe();
                    this.resetRenderedContent();
                    this.latestResult = undefined;
                    this.tasks.set([]);
                    this.renderedMarkdown.set(undefined);
                    this.isLoading.set(false);
                    this.lastSeenProblemStatement = undefined;
                    this.lastRenderedProblemStatement = undefined;
                }
                this.processInputChanges({ participationChanged, generateHtmlEventsChanged });
            });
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
                        // Always tear down the previous result websocket when the participation
                        // changes — including when the new participation is undefined — otherwise
                        // the stale subscription leaks and continues delivering results for the
                        // previous participation.
                        if (this.participationSubscription) {
                            this.participationSubscription.unsubscribe();
                            this.participationSubscription = undefined;
                        }
                        if (this.participation() && this.exercise()) {
                            this.setupResultWebsocket();
                        }
                    }
                }),
                switchMap((participationHasChanged: boolean) => {
                    const currentExercise = this.exercise();
                    if (!this.isLoading() && currentExercise && this.participation() && (this.isInitial || participationHasChanged)) {
                        const showIssued = this.liveExam() && this.statementRenderer.enabled(true);
                        this.isLoading.set(!showIssued);
                        if (showIssued) {
                            this.updateMarkdown(true);
                        }
                        return of(currentExercise.problemStatement).pipe(
                            tap((problemStatement) => {
                                this.problemStatement = problemStatement?.trim() || undefined;
                                this.lastSeenProblemStatement = currentExercise.problemStatement;
                            }),
                            switchMap(() => this.loadInitialResult()),
                            takeUntil(this.resultReset),
                            tap((latestResult) => {
                                // An empty HTTP response arrives as null. It must not restart the issued exam render.
                                this.latestResult = latestResult ?? undefined;
                                if (!showIssued || this.latestResult !== undefined || currentExercise.problemStatement?.trim() !== this.lastRenderedProblemStatement) {
                                    // The spinner removed the content that a cached websocket result had already rendered.
                                    this.updateMarkdown(!showIssued);
                                }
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
            .pipe(filter((result) => !!result))
            .subscribe((result: Result) => {
                this.resultReset.next();
                this.isInitial = false;
                this.isLoading.set(false);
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
            // A failed request says nothing about the result, so a result that already arrived over the websocket stays.
            catchError(() => of(this.latestResult)),
            mergeMap((latestResult: Result | undefined) => (latestResult && !latestResult.feedbacks ? this.loadAndAttachResultDetails(latestResult) : of(latestResult))),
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

    private sourceForRender(): StatementSource | undefined {
        const exercise = this.exercise();
        if (!exercise?.id) {
            return undefined;
        }
        if (this.liveExam()) {
            return { kind: 'exam', exerciseId: exercise.id };
        }
        if (this.statementSource() === 'preview') {
            return { kind: 'preview', exerciseId: exercise.id };
        }
        if (this.statementSource() === 'saved' && !exercise.exerciseGroup) {
            return { kind: 'saved', exerciseId: exercise.id, participationId: this.participation()?.id };
        }
        // Summary views and unsaved exercises must render the exact Markdown they received.
        return undefined;
    }

    /** The shared extensions may have been used by another view while our request was pending. */
    private bindLocalExtensions(): void {
        this.programmingExercisePlantUmlWrapper.setExerciseId(this.exercise()?.id);
        this.programmingExercisePlantUmlWrapper.setInstanceId(this.instanceId);
        this.latestResult = this.latestResultValue();
        this.injectableContentForMarkdownCallbacks = [];
    }

    /** Retire the task controls together with the markup that owns their anchors. */
    private resetRenderedContent(): void {
        this.renderRevision++;
        this.formatted = undefined;
        this.destroyTaskComponents();
        this.taskIndex = 0;
        this.injectableContentForMarkdownCallbacks = [];
    }

    private renderMarkdown(): void {
        const previousRequest = this.statementSubscription;
        // Highlight differences between previous and current markdown
        const examExerciseUpdateHighlighterComponent = this.examExerciseUpdateHighlighterComponent();
        if (
            examExerciseUpdateHighlighterComponent?.showHighlightedDifferences() &&
            examExerciseUpdateHighlighterComponent.outdatedProblemStatement &&
            examExerciseUpdateHighlighterComponent.updatedProblemStatement
        ) {
            const revisions = [examExerciseUpdateHighlighterComponent.outdatedProblemStatement, examExerciseUpdateHighlighterComponent.updatedProblemStatement];
            const rendered = this.statementRenderer.enabled(this.liveExam())
                ? forkJoin(revisions.map((revision) => this.statementRenderer.render(revision, this.latestResult)))
                : of([undefined]);
            this.statementSubscription = rendered.subscribe((html) => {
                this.resetRenderedContent();
                // The server renders both revisions or the browser renders both, so that only the changes of the author appear as differences.
                let [outdated, updated] = html.filter((revision) => revision !== undefined).map((revision) => this.taskMarkersToMarkdown(revision));
                if (updated === undefined) {
                    this.bindLocalExtensions();
                    [outdated, updated] = revisions.map((revision) => htmlForMarkdown(revision, this.markdownExtensions ?? []));
                }
                const markdownWithoutTasks = this.prepareTasks(compareStatements(outdated, updated));
                const markdownWithTableStyles = this.addStylesForTables(markdownWithoutTasks);
                // Reviewed false positive (Sonar S6268): both renderers sanitize the HTML with DOMPurify, the later steps only add classes and task markers.
                this.renderedMarkdown.set(this.sanitizer.bypassSecurityTrustHtml(markdownWithTableStyles ?? markdownWithoutTasks)); // NOSONAR // nosemgrep
                // Differences between UMLs are ignored, and we only inject the current one (last callback)
                this.scheduleContentInjection(true);
            });
        } else if (this.exercise()?.problemStatement?.trim()) {
            const source = this.exercise()!.problemStatement!;
            const origin = this.sourceForRender();
            const render = this.statementRenderer.enabled(this.liveExam()) ? this.statementRenderer.render(source, this.latestResult, origin) : of(undefined);
            // A draft and a statement with a new result or theme keep their formatting until the server answers. The spinner has removed the content before.
            const keepFormatted =
                !this.isLoading() && this.formatted?.exerciseId === this.exercise()!.id && !!this.formatted && (origin?.kind === 'preview' || this.formatted.source === source);
            if (!keepFormatted) {
                this.resetRenderedContent();
                // Keep the text readable if the server takes long. The class hides it for the first moment, so that no raw Markdown flashes up.
                const issued = document.createElement('pre');
                issued.className = 'statement-source';
                issued.textContent = source;
                this.renderedMarkdown.set(issued.outerHTML);
                this.tasks.set([]);
            }
            this.statementSubscription = render.subscribe((html) => {
                if (this.exercise()?.problemStatement !== source) {
                    return;
                }
                if (keepFormatted) {
                    this.resetRenderedContent();
                }
                this.formatted = { exerciseId: this.exercise()?.id, source };
                if (html === undefined) {
                    this.bindLocalExtensions();
                }
                const markdownWithoutTasks = html === undefined ? this.prepareTasks(htmlForMarkdown(source, this.markdownExtensions ?? [])) : this.prepareServerTasks(html);
                const markdownWithTableStyles = this.addStylesForTables(markdownWithoutTasks);
                // Both paths use DOMPurify. The task anchors are constructed with DOM methods from numeric IDs.
                this.renderedMarkdown.set(this.sanitizer.bypassSecurityTrustHtml(markdownWithTableStyles ?? markdownWithoutTasks)); // NOSONAR // nosemgrep
                this.scheduleContentInjection(false);
            });
        } else {
            this.resetRenderedContent();
            this.tasks.set([]);
            this.renderedMarkdown.set(undefined);
        }
        // Join an identical in-flight request before dropping its previous subscription on exam reactivation.
        previousRequest?.unsubscribe();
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
        const revision = this.renderRevision;
        afterNextRender(
            () => {
                if (revision !== this.renderRevision) {
                    return;
                }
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

    /** Replace task status spans with the same Angular controls used for local rendering and the step wizard. */
    private prepareServerTasks(html: string): string {
        const doc = new DOMParser().parseFromString(html, 'text/html');
        const tasks: TaskArray = [];
        for (const marker of doc.querySelectorAll<HTMLElement>(TASK_MARKER)) {
            const id = tasks.length;
            const taskName = this.taskNameOf(marker);
            const testIds = this.testIdsOf(marker);
            tasks.push({ id, taskName, testIds, completeString: marker.outerHTML });
            // The task component is a block of its own, so the line break of the server would only add an empty line.
            if (marker.nextElementSibling?.tagName === 'BR') {
                marker.nextElementSibling.remove();
            }
            const anchor = doc.createElement('span');
            anchor.className = `pe-${this.exercise()?.id}-task-${id} flex`;
            anchor.textContent = '\u200b';
            marker.replaceWith(anchor);
        }
        this.tasks.set(tasks);
        return doc.body.innerHTML;
    }

    /** The formatted name of a task without the icon and the summary of the results, which the task component shows itself. */
    private taskNameOf(marker: HTMLElement): string {
        const name = marker.cloneNode(true) as HTMLElement;
        name.querySelectorAll(':scope > i.fa, :scope > .artemis-task-stats, :scope > .artemis-task-no-result-text').forEach((element) => element.remove());
        return name.innerHTML.trim();
    }

    private testIdsOf(marker: HTMLElement): number[] {
        if (marker.dataset.testRefs) {
            return this.programmingExerciseInstructionService.convertTestListToIds(marker.dataset.testRefs, this.testCases);
        }
        return (marker.dataset.testIds ?? '')
            .split(',')
            .filter((value) => /^\d+$/.test(value))
            .map(Number);
    }

    /** Two revisions are compared with their tasks as text, because the comparison would tear the markers of a changed task apart. */
    private taskMarkersToMarkdown(html: string): string {
        const doc = new DOMParser().parseFromString(html, 'text/html');
        for (const marker of doc.querySelectorAll<HTMLElement>(TASK_MARKER)) {
            const task = doc.createElement('template');
            const tests = this.testIdsOf(marker).map((id) => `<testid>${id}</testid>`);
            task.innerHTML = `[task][${this.taskNameOf(marker)}](${tests.join(',')})`;
            marker.replaceWith(task.content);
        }
        return doc.body.innerHTML;
    }

    /** @deprecated Used for offline rendering and comparison of local revisions. New readers should use server task markers. */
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
            const taskHtmlContainers = this.host.nativeElement.getElementsByClassName(`pe-${this.exercise()?.id}-task-${id}`);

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
        this.renderRevision++;
        this.resultReset.next();
        this.statementSubscription?.unsubscribe();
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
