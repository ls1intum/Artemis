import { QuestionStatisticRow, QuestionStatisticsChartComponent } from '../question-statistics-chart/question-statistics-chart.component';
import { Component, inject, signal } from '@angular/core';
import { QuizStatisticUtil } from 'app/quiz/shared/service/quiz-statistic-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { ShortAnswerQuestionStatistic } from 'app/quiz/shared/entities/short-answer-question-statistic.model';
import { ShortAnswerSolution } from 'app/quiz/shared/entities/short-answer-solution.model';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { QuestionStatisticComponent } from 'app/quiz/manage/statistics/question-statistic.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { QuizStatisticsFooterComponent } from '../quiz-statistics-footer/quiz-statistics-footer.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-short-answer-question-statistic',
    templateUrl: './short-answer-question-statistic.component.html',
    providers: [QuizStatisticUtil, ShortAnswerQuestionUtil],
    styleUrls: ['../quiz-point-statistic/quiz-point-statistic.component.css', './short-answer-question-statistic.component.css'],
    imports: [QuestionStatisticsChartComponent, TranslateDirective, QuizStatisticsFooterComponent, ArtemisTranslatePipe],
})
export class ShortAnswerQuestionStatisticComponent extends QuestionStatisticComponent {
    shortAnswerQuestionUtil = inject(ShortAnswerQuestionUtil);
    private artemisMarkdown = inject(ArtemisMarkdownService);

    declare question: ShortAnswerQuestion;

    readonly textParts = signal<string[][]>(undefined!);
    lettersForSolutions: number[] = [];

    sampleSolutions: ShortAnswerSolution[] = [];
    readonly rows = signal<QuestionStatisticRow[]>([]);

    loadQuiz(quiz: QuizQuestionStatisticResponse, refresh: boolean) {
        const updatedQuestion = super.loadQuizCommon(quiz);
        if (!updatedQuestion) {
            return;
        }

        // render the text only at the opening (not if the websocket refreshed the data)
        if (!refresh) {
            this.questionTextRendered = this.artemisMarkdown.safeHtmlForMarkdown(this.question.text);
            this.generateShortAnswerStructure();
            this.generateLettersForSolutions();
        }
        this.sampleSolutions = this.shortAnswerQuestionUtil.getSampleSolutions(this.question);
        this.loadLayout();
        this.loadData();
    }

    generateShortAnswerStructure() {
        const textParts = this.shortAnswerQuestionUtil.divideQuestionTextIntoTextParts(this.question.text!);
        this.textParts.set(this.shortAnswerQuestionUtil.transformTextPartsIntoHTML(textParts));
    }

    generateLettersForSolutions() {
        for (const mapping of this.question.correctMappings || []) {
            for (const i in this.question.spots) {
                if (mapping.spot?.id === this.question.spots[+i].id) {
                    this.lettersForSolutions.push(+i);
                    break;
                }
            }
        }
    }

    getSampleSolutionForSpot(spotTag: string): ShortAnswerSolution {
        const index = this.question.spots!.findIndex((spot) => spot.spotNr === this.shortAnswerQuestionUtil.getSpotNr(spotTag));
        return this.sampleSolutions[index];
    }

    /**
     * build the rows, one for each spot
     */
    loadLayout() {
        this.rows.set(this.question.spots!.map((spot, i) => ({ letter: this.getLetter(i), solution: this.sampleSolutions[i]?.text, invalid: spot.invalid })));
    }

    /**
     * load the Data from the Json-entity
     */
    loadData() {
        this.resetData();

        // set data based on the spots for each spot
        this.question.spots!.forEach((spot) => {
            // eslint-disable-next-line @typescript-eslint/no-non-null-asserted-optional-chain
            const spotCounter = (this.questionStatistic as ShortAnswerQuestionStatistic).shortAnswerSpotCounters?.find((sCounter) => {
                return spot.id === sCounter.spotId;
            })!;
            this.addData(spotCounter.ratedCounter!, spotCounter.unRatedCounter!);
        });
        this.loadDataInDiagram();
    }
}
