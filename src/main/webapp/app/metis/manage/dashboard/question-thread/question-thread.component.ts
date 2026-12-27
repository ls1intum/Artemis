import { ChangeDetectionStrategy, Component, inject, input, linkedSignal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MetisCheckDTO, MetisQuestionDTO } from 'app/metis/shared/entities/metis.model';
import { FocusChipComponent } from 'app/metis/shared/focus-chip/focus-chip.component';
import { MetisTextComponent } from 'app/metis/shared/metis-text/metis-text.component';
import { RatingSquareComponent } from 'app/metis/shared/rating-square/rating-square.component';
import { MetisService } from 'app/metis/shared/services/metis.service';

/**
 * The questions of one comprehension check with their answers and ratings, as an opened row of the dashboard shows them.
 *
 * The rows of the dashboard carry no texts, so the thread reads its questions itself: once when its row is opened, and again with every new read of the
 * dashboard, since the student may have answered meanwhile.
 */
@Component({
    selector: 'jhi-question-thread',
    templateUrl: './question-thread.component.html',
    styleUrl: './question-thread.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        FocusChipComponent,
        MetisTextComponent,
        RatingSquareComponent,
    ],
})
export class QuestionThreadComponent {
    private readonly metisService = inject(MetisService);

    readonly exerciseId = input.required<number>();
    /** The check as the dashboard last read it. */
    readonly check = input.required<MetisCheckDTO>();
    /** The number of points of the exercise's Likert scale; every rating is read against it. */
    readonly points = input.required<number>();

    /** The read of the questions. Every read of the dashboard hands in a new check object, which starts this one again. */
    protected readonly questionsRead = rxResource({
        params: () => ({ exerciseId: this.exerciseId(), checkId: this.check().id }),
        stream: ({ params }) => this.metisService.questionsOfCheck(params.exerciseId, params.checkId),
    });

    /** The questions as they were last read; they stay on the page while they are read again, and when that fails. */
    protected readonly questions = linkedSignal<MetisQuestionDTO[] | undefined, MetisQuestionDTO[] | undefined>({
        source: () => (this.questionsRead.hasValue() ? this.questionsRead.value() : undefined),
        computation: (current, previous) => current ?? previous?.value,
    });
}
