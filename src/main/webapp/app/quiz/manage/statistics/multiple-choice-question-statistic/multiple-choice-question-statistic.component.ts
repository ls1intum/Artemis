import { Component, inject, signal } from '@angular/core';
import { SafeHtml } from '@angular/platform-browser';
import { QuizStatisticUtil } from 'app/quiz/shared/service/quiz-statistic-util.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { MultipleChoiceQuestionStatistic } from 'app/quiz/shared/entities/multiple-choice-question-statistic.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { QuestionStatisticComponent } from 'app/quiz/manage/statistics/question-statistic.component';
import { faCheckCircle } from '@fortawesome/free-solid-svg-icons/faCheckCircle';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTimesCircle } from '@fortawesome/free-solid-svg-icons/faTimesCircle';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { QuizStatisticsFooterComponent } from '../quiz-statistics-footer/quiz-statistics-footer.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { QuizStatisticBarComponent, QuizStatisticBarState } from 'app/quiz/manage/statistics/quiz-statistic-bar/quiz-statistic-bar.component';

@Component({
    selector: 'jhi-multiple-choice-question-statistic',
    templateUrl: './multiple-choice-question-statistic.component.html',
    providers: [QuizStatisticUtil],
    imports: [TranslateDirective, QuizStatisticBarComponent, TumAetUiButtonDirective, FaIconComponent, QuizStatisticsFooterComponent, ArtemisTranslatePipe],
})
export class MultipleChoiceQuestionStatisticComponent extends QuestionStatisticComponent {
    private artemisMarkdown = inject(ArtemisMarkdownService);
    declare question: MultipleChoiceQuestion;

    readonly answerTextRendered = signal<SafeHtml[]>(undefined!);

    // Icons
    faSync = faSync;
    faCheckCircle = faCheckCircle;
    faTimesCircle = faTimesCircle;

    loadQuiz(quiz: QuizQuestionStatisticResponse, refresh: boolean) {
        const updatedQuestion = super.loadQuizCommon(quiz);
        if (!updatedQuestion) {
            return;
        }

        // render the texts only at the opening (not if the websocket refreshed the data)
        if (!refresh) {
            this.questionTextRendered = this.artemisMarkdown.safeHtmlForMarkdown(this.question.text);
            this.answerTextRendered.set(this.question.answerOptions!.map((answer) => this.artemisMarkdown.safeHtmlForMarkdown(answer.text)));
        }
        this.loadData();
    }

    barState(answerOption: AnswerOption): QuizStatisticBarState {
        if (answerOption.invalid) {
            return 'invalid';
        }
        if (!this.showSolution) {
            return 'neutral';
        }
        return answerOption.isCorrect ? 'correct' : 'incorrect';
    }

    /**
     * load the Data from the Json-entity
     */
    loadData() {
        this.resetData();

        // set data based on the answerCounters for each AnswerOption
        this.question.answerOptions!.forEach((answerOption) => {
            const answerOptionCounter = (this.questionStatistic as MultipleChoiceQuestionStatistic).answerCounters!.filter(
                (answerCounter) => answerOption.id === answerCounter.answerId,
            )[0];
            this.addData(answerOptionCounter.ratedCounter!, answerOptionCounter.unRatedCounter!);
        });
        this.loadDataInDiagram();
    }
}
