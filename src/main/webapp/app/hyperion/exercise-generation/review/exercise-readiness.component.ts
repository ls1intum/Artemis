import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal, output, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { catchError, forkJoin, map, of, tap } from 'rxjs';
import { MODULE_FEATURE_HYPERION_EXERCISE_GENERATION } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseReviewApi } from 'app/openapi/api/exercise-review-api';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';
import { ProgrammingExerciseGradingService } from 'app/programming/manage/services/programming-exercise-grading.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { briefGoals } from '../model/hyperion-teaching-review';
import { HyperionTeachingReviewComponent } from '../run/hyperion-teaching-review.component';
import { compareExercises, readiness, reviewGoals, studentView } from './exercise-readiness';

/** Read-only, on-demand checks of saved work. Only an explicit walkthrough requests a model response. */
@Component({
    selector: 'jhi-exercise-readiness',
    templateUrl: './exercise-readiness.component.html',
    imports: [
        FormsModule,
        RouterLink,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiDialogComponent,
        TumAetUiInputDirective,
        TumAetUiSelectComponent,
        HyperionTeachingReviewComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExerciseReadinessComponent {
    private readonly programming = inject(ProgrammingExerciseService);
    private readonly grading = inject(ProgrammingExerciseGradingService);
    private readonly exercises = inject(CourseExerciseService);
    private readonly review = inject(ExerciseReviewApi);
    private readonly api = inject(HyperionExerciseGenerationApi);
    protected readonly generation = inject(ProfileService).isModuleFeatureActive(MODULE_FEATURE_HYPERION_EXERCISE_GENERATION);

    readonly courseId = input.required<number>();
    readonly exerciseId = input.required<number>();
    readonly canAdapt = input(false);
    readonly adapt = output<void>();
    readonly threadCount = output<number>();
    readonly closed = output<void>();
    protected readonly base = computed(() => ['/course-management', this.courseId(), 'programming-exercises', this.exerciseId()]);
    protected readonly editor = computed(() => [...this.base(), 'code-editor', RepositoryType.TEMPLATE, this.current()?.exercise.templateParticipation?.id ?? -1]);
    protected readonly key = 'artemisApp.hyperion.generation.readiness.';
    protected readonly tabs = ['checks', 'goals', 'compare', 'student'] as const;
    protected readonly section = signal<(typeof this.tabs)[number]>('checks');
    protected readonly saved = rxResource({
        params: () => this.exerciseId(),
        stream: ({ params }) => this.load(params).pipe(tap((saved) => this.threadCount.emit(saved.threads.length))),
    });
    protected readonly current = computed(() => (this.saved.hasValue() ? this.saved.value() : undefined));
    private readonly history = rxResource({
        params: () => (this.generation ? this.exerciseId() : undefined),
        stream: ({ params }) => this.api.getExerciseGenerationStatus(params).pipe(catchError(() => of(null))),
    });
    protected readonly historyLoading = this.history.isLoading;
    protected readonly goals = linkedSignal(() => {
        const run = this.history.value();
        const prompt = run?.ownedByCaller && run.mode === 'GENERATE' ? run.input?.prompt : undefined;
        const linked =
            this.current()
                ?.competencies.map((goal) => goal.title)
                .filter(Boolean) ?? [];
        return [...new Set([...linked, ...briefGoals(prompt ?? '').map((goal) => goal.text)])].join('\n');
    });
    protected readonly teaching = computed(() => {
        const saved = this.current();
        return saved && reviewGoals(this.goals(), saved.material, saved.competencies);
    });
    protected readonly exercisesForComparison = rxResource({
        params: () => (this.section() === 'compare' ? this.courseId() : undefined),
        stream: ({ params }) =>
            this.exercises
                .findAllProgrammingExercisesForCourse(params)
                .pipe(
                    map((response) =>
                        (response.body ?? [])
                            .filter((item) => item.id && item.id !== this.exerciseId() && !item.exerciseGroup)
                            .map((item) => ({ label: item.title + ' (#' + item.id + ')', value: item.id! })),
                    ),
                ),
    });
    protected readonly selected = linkedSignal(() => {
        const source = this.history.value()?.run?.sourceExerciseId;
        return this.exercisesForComparison.hasValue() ? this.exercisesForComparison.value().find((item) => item.value === source)?.value : undefined;
    });
    protected readonly comparison = rxResource({
        params: () => this.selected(),
        stream: ({ params }) => this.load(params),
    });
    protected readonly differences = computed(() => {
        const current = this.current();
        return current && this.comparison.hasValue() ? compareExercises(current.metrics, this.comparison.value().metrics) : [];
    });
    private readonly request = signal<string | undefined>(undefined);
    protected readonly walkthrough = rxResource({
        params: () => this.request(),
        stream: ({ params }) => this.api.simulateStudent(this.courseId(), { prompt: params }),
    });
    protected readonly insights = ['firstStep', 'ambiguity', 'shortcut', 'workload'] as const;

    protected simulate() {
        if (!this.saved.hasValue() || !this.generation) return;
        const saved = this.saved.value();
        const template = new Map(saved.material.files.filter((file) => file.repo === 'template').map((file) => [file.path, file.content]));
        const prompt = studentView(saved.exercise.problemStatement ?? '', template);
        if (!prompt) return;
        if (prompt === this.request()) this.walkthrough.reload();
        else this.request.set(prompt);
    }

    protected refresh() {
        this.request.set(undefined);
        this.saved.reload();
        this.comparison.reload();
    }

    private load(id: number) {
        return forkJoin({
            response: this.programming.find(id),
            results: this.programming.findWithTemplateAndSolutionParticipationAndLatestResults(id),
            tests: this.grading.loadTestCases(id),
            template: this.programming.getTemplateRepositoryTestFilesWithContent(id).pipe(catchError(() => of(undefined))),
            solution: this.programming.getSolutionRepositoryTestFilesWithContent(id).pipe(catchError(() => of(undefined))),
            threads: this.review.getThreads(id),
        }).pipe(
            map(({ response, results, tests, template, solution, threads }) => {
                const exercise = response.body;
                const builds = results.body;
                if (!exercise || exercise.exerciseGroup || exercise.id !== id || exercise.course?.id !== this.courseId() || builds?.id !== id) {
                    throw new Error('Exercise is unavailable for this course');
                }
                return readiness({
                    exercise,
                    tests: tests ?? [],
                    template,
                    solution,
                    threads,
                    templateResult: builds.templateParticipation && this.programming.getLatestResult(builds.templateParticipation),
                    solutionResult: builds.solutionParticipation && this.programming.getLatestResult(builds.solutionParticipation),
                });
            }),
        );
    }
}
