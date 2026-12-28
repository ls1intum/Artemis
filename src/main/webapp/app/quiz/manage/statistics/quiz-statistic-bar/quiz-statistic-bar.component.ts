import { Component, computed, input } from '@angular/core';
import { formatParticipantShare, percentageOfParticipants } from 'app/quiz/manage/statistics/quiz-statistic/quiz-statistics.utils';

export type QuizStatisticBarState = 'neutral' | 'correct' | 'incorrect' | 'invalid';

/** A horizontal bar for a number of participants, scaled to all participants, with the number next to it. */
@Component({
    selector: 'jhi-quiz-statistic-bar',
    template: `
        <div class="bg-border h-3 min-w-32 grow rounded-sm" aria-hidden="true">
            <div class="h-3 rounded-sm" [style.width.%]="percentage()" [style.background]="color()"></div>
        </div>
        <span class="min-w-24 whitespace-nowrap text-right text-sm tabular-nums">{{ share() }}</span>
    `,
    host: { class: 'flex min-w-60 grow items-center gap-3' },
})
export class QuizStatisticBarComponent {
    readonly value = input.required<number>();
    readonly participants = input.required<number>();
    readonly state = input<QuizStatisticBarState>('neutral');

    protected readonly percentage = computed(() => percentageOfParticipants(this.value(), this.participants()));
    protected readonly share = computed(() => formatParticipantShare(this.value(), this.participants()));
    protected readonly color = computed(() => {
        switch (this.state()) {
            case 'correct':
                return 'var(--success)';
            case 'incorrect':
                return 'var(--danger)';
            case 'invalid':
                return 'var(--category-slate)';
            default:
                return 'var(--primary)';
        }
    });
}
