import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { TumAetUiAccordionComponent, TumAetUiAccordionPanelComponent } from '@tumaet/ui-angular/accordion';
import { AccountService } from 'app/core/auth/account.service';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { getPracticeExamSolutionGroupsResource } from 'app/openapi/api/exam-resources';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';

@Component({
    selector: 'jhi-practice-exam-solutions',
    templateUrl: './practice-exam-solutions.component.html',
    imports: [
        CourseTitleBarTitleDirective,
        TumAetUiAccordionComponent,
        TumAetUiAccordionPanelComponent,
        ExampleSolutionComponent,
        ProgrammingExerciseExampleSolutionRepoDownloadComponent,
        TranslateDirective,
    ],
})
export class PracticeExamSolutionsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly accountService = inject(AccountService);

    private readonly params = toSignal(this.route.paramMap, { initialValue: this.route.snapshot.paramMap });
    private readonly courseId = computed(() => {
        const id = Number(this.params().get('courseId'));
        return this.accountService.isAtLeastTutorInCourseWithId(id) ? id : undefined;
    });
    private readonly examId = computed(() => Number(this.params().get('examId')));
    protected readonly groups = getPracticeExamSolutionGroupsResource(this.courseId, this.examId);
}
