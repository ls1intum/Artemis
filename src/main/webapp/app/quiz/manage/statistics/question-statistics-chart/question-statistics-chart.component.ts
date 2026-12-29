import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheckCircle } from '@fortawesome/free-solid-svg-icons/faCheckCircle';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTimesCircle } from '@fortawesome/free-solid-svg-icons/faTimesCircle';
import { QuizStatisticBarComponent } from 'app/quiz/manage/statistics/quiz-statistic-bar/quiz-statistic-bar.component';
import { formatParticipantShare } from 'app/quiz/manage/statistics/quiz-statistic/quiz-statistics.utils';

/** A drop location or spot of a question. */
export interface QuestionStatisticRow {
    letter: string;
    solution?: string;
    invalid: boolean;
}

@Component({
    selector: 'jhi-question-statistics-chart',
    templateUrl: './question-statistics-chart.component.html',
    imports: [QuizStatisticBarComponent, TumAetUiButtonDirective, TranslateDirective, FaIconComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'contents' },
})
export class QuestionStatisticsChartComponent {
    readonly rated = input(true);
    readonly participants = input(0);
    readonly showSolution = input(false);
    readonly rows = input.required<QuestionStatisticRow[]>();
    /** The number of participants with a correct answer for each row. */
    readonly data = input.required<number[]>();
    /** The number of participants who answered the whole question correctly. */
    readonly correctCount = input(0);
    readonly toggleSolution = output<void>();
    readonly toggleRated = output<void>();
    protected readonly correctShare = computed(() => formatParticipantShare(this.correctCount(), this.participants()));
    protected readonly faCheckCircle = faCheckCircle;
    protected readonly faTimesCircle = faTimesCircle;
    protected readonly faSync = faSync;
}
