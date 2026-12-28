import { Component } from '@angular/core';
import { QuizStatistic } from 'app/quiz/shared/entities/quiz-statistic.model';

@Component({
    template: '',
})
export abstract class AbstractQuizStatisticComponent {
    data: number[] = [];
    ratedData: number[] = [];
    unratedData: number[] = [];
    rated = true;
    participants = 0;

    /**
     * Depending on if the rated or unrated results should be displayed,
     * The amount of participants as well as the corresponding scores are set
     * @param statistic the statistic containing amount of participation
     */
    protected setData(statistic: QuizStatistic): void {
        this.participants = (this.rated ? statistic.participantsRated : statistic.participantsUnrated)!;
        this.data = [...(this.rated ? this.ratedData : this.unratedData)];
    }

    /**
     * switch between the rated and the unrated results
     */
    switchRated(): void {
        this.rated = !this.rated;
        this.loadDataInDiagram();
    }

    /**
     * check if the rated or unrated
     * load the rated or unrated data into the diagram
     */
    abstract loadDataInDiagram(): void;
}
