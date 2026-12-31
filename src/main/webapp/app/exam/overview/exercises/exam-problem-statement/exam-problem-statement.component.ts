import { Component, inject, input, linkedSignal } from '@angular/core';
import { SafeHtml } from '@angular/platform-browser';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { ExamExerciseUpdateHighlighterComponent } from '../exam-exercise-update-highlighter/exam-exercise-update-highlighter.component';

@Component({
    selector: 'jhi-exam-problem-statement',
    templateUrl: './exam-problem-statement.component.html',
    imports: [ExamExerciseUpdateHighlighterComponent, ExerciseStatementStylesDirective, ProblemStatementDirective],
})
export class ExamProblemStatementComponent {
    private readonly markdown = inject(ArtemisMarkdownService);
    private readonly renderer = inject(ProblemStatementRenderService);
    readonly exercise = input.required<Exercise>();

    // The highlighter updates the exercise in place. Switching back from a comparison renders the latest revision.
    protected readonly localHtml = linkedSignal<SafeHtml | undefined>(() => {
        const exercise = this.exercise();
        return this.usesServer(exercise) ? undefined : this.markdown.safeHtmlForMarkdown(exercise.problemStatement);
    });

    /** Without server rendering, the statement is formatted at once and never appears as raw Markdown. */
    protected usesServer(exercise: Exercise): boolean {
        return !!exercise.id && this.renderer.enabled(true);
    }
}
