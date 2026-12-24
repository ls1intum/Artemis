import { Component, inject, input, linkedSignal } from '@angular/core';
import { SafeHtml } from '@angular/platform-browser';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { ExamExerciseUpdateHighlighterComponent } from '../exam-exercise-update-highlighter/exam-exercise-update-highlighter.component';

@Component({
    selector: 'jhi-exam-problem-statement',
    templateUrl: './exam-problem-statement.component.html',
    imports: [ExamExerciseUpdateHighlighterComponent, ExerciseStatementStylesDirective, ProblemStatementDirective],
})
export class ExamProblemStatementComponent {
    private readonly markdown = inject(ArtemisMarkdownService);
    readonly exercise = input.required<Exercise>();

    // The highlighter updates the exercise in place. Switching back from a comparison renders the latest revision.
    protected readonly localHtml = linkedSignal<SafeHtml | undefined>(() => {
        const exercise = this.exercise();
        return exercise.id ? undefined : this.markdown.safeHtmlForMarkdown(exercise.problemStatement);
    });
}
