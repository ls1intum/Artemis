import { Component, computed, inject, linkedSignal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { QuizExamSummaryComponent } from 'app/exam/overview/summary/exercises/quiz-exam-summary/quiz-exam-summary.component';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { map } from 'rxjs';

@Component({
    selector: 'jhi-test-exam-solutions',
    templateUrl: './test-exam-solutions.component.html',
    imports: [CourseTitleBarTitleDirective, ExampleSolutionComponent, ProgrammingExerciseExampleSolutionRepoDownloadComponent, QuizExamSummaryComponent, TranslateDirective],
})
export class TestExamSolutionsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly examManagementService = inject(ExamManagementService);

    protected readonly ExerciseType = ExerciseType;
    private readonly params = toSignal(this.route.paramMap, { initialValue: this.route.snapshot.paramMap });
    private readonly exam = computed(() => ({ courseId: Number(this.params().get('courseId')), examId: Number(this.params().get('examId')) }));
    protected readonly selectedExercise = linkedSignal<ReturnType<typeof this.exam>, Exercise | undefined>({
        source: this.exam,
        computation: () => undefined,
    });

    protected readonly groups = rxResource({
        params: this.exam,
        stream: ({ params }) => this.examManagementService.getTestExamSolutionGroups(params.courseId, params.examId),
    });

    protected readonly quiz = rxResource({
        params: () => {
            const exercise = this.selectedExercise();
            return exercise?.type === ExerciseType.QUIZ && exercise.id !== undefined ? { exam: this.exam(), exerciseId: exercise.id } : undefined;
        },
        stream: ({ params }) =>
            this.examManagementService.getTestExamQuizSolutions(params.exam.courseId, params.exam.examId, params.exerciseId).pipe(map((quizQuestions) => ({ quizQuestions }))),
    });

    protected onSolutionToggle(exercise: Exercise, open: boolean): void {
        if (open) {
            this.selectedExercise.set(exercise);
        } else if (this.selectedExercise()?.id === exercise.id) {
            this.selectedExercise.set(undefined);
        }
    }
}
