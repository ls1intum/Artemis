import { QuestionStatisticRow, QuestionStatisticsChartComponent } from '../question-statistics-chart/question-statistics-chart.component';
import { Component, ViewEncapsulation, inject, signal } from '@angular/core';
import { DragItemComponent } from 'app/quiz/shared/questions/drag-and-drop-question/drag-item/drag-item.component';
import { QuizStatisticUtil } from 'app/quiz/shared/service/quiz-statistic-util.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { DragAndDropQuestion } from 'app/quiz/shared/entities/drag-and-drop-question.model';
import { DragAndDropQuestionStatistic } from 'app/quiz/shared/entities/drag-and-drop-question-statistic.model';
import { DropLocation } from 'app/quiz/shared/entities/drop-location.model';
import { QuizQuestionStatisticResponse } from 'app/quiz/manage/statistics/quiz-statistics-response.model';
import { QuestionStatisticComponent } from 'app/quiz/manage/statistics/question-statistic.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ImageComponent } from 'app/shared-ui/image/image.component';
import { QuizStatisticsFooterComponent } from '../quiz-statistics-footer/quiz-statistics-footer.component';
import { addPublicFilePrefix } from 'app/app.constants';

@Component({
    selector: 'jhi-drag-and-drop-question-statistic',
    templateUrl: './drag-and-drop-question-statistic.component.html',
    providers: [QuizStatisticUtil, DragAndDropQuestionUtil],
    styleUrls: ['../quiz-point-statistic/quiz-point-statistic.component.css', './drag-and-drop-question-statistic.component.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [QuestionStatisticsChartComponent, TranslateDirective, ImageComponent, DragItemComponent, QuizStatisticsFooterComponent],
})
export class DragAndDropQuestionStatisticComponent extends QuestionStatisticComponent {
    private dragAndDropQuestionUtil = inject(DragAndDropQuestionUtil);
    private artemisMarkdown = inject(ArtemisMarkdownService);

    protected readonly addPublicFilePrefix = addPublicFilePrefix;

    declare question: DragAndDropQuestion;

    readonly rows = signal<QuestionStatisticRow[]>([]);

    loadQuiz(quiz: QuizQuestionStatisticResponse, refresh: boolean) {
        const updatedQuestion = super.loadQuizCommon(quiz);
        if (!updatedQuestion) {
            return;
        }
        // render the text only at the opening (not if the websocket refreshed the data)
        if (!refresh) {
            this.questionTextRendered = this.artemisMarkdown.safeHtmlForMarkdown(this.question.text);
        }
        this.loadLayout();
        this.loadData();
    }

    /**
     * build the rows, one for each drop location
     */
    loadLayout() {
        this.orderDropLocationByPos();
        this.rows.set(
            this.question.dropLocations!.map((dropLocation, i) => ({
                letter: this.getLetter(i),
                solution: this.correctDragItemForDropLocation(dropLocation)?.text,
                invalid: dropLocation.invalid,
            })),
        );
    }

    /**
     * load the Data from the Json-entity
     */
    loadData() {
        this.resetData();

        // set data based on the dropLocations for each dropLocation
        this.question.dropLocations!.forEach((dropLocation) => {
            // eslint-disable-next-line @typescript-eslint/no-non-null-asserted-optional-chain
            const dropLocationCounter = (this.questionStatistic as DragAndDropQuestionStatistic).dropLocationCounters?.find(
                (dlCounter) => dropLocation.id === dlCounter.dropLocationId,
            )!;
            this.addData(dropLocationCounter.ratedCounter!, dropLocationCounter.unRatedCounter!);
        });
        this.loadDataInDiagram();
    }

    /**
     * order DropLocations by Position
     */
    orderDropLocationByPos() {
        let change = true;
        while (change) {
            change = false;
            if (this.question.dropLocations && this.question.dropLocations.length > 0) {
                for (let i = 0; i < this.question.dropLocations.length - 1; i++) {
                    if (this.question.dropLocations[i].posX! > this.question.dropLocations[i + 1].posX!) {
                        // switch DropLocations
                        const temp = this.question.dropLocations[i];
                        this.question.dropLocations[i] = this.question.dropLocations[i + 1];
                        this.question.dropLocations[i + 1] = temp;
                        change = true;
                    }
                }
            }
        }
    }

    /**
     * Get the drag item that was mapped to the given drop location in the sample solution
     *
     * @param dropLocation the drop location that the drag item should be mapped to
     * @return the mapped drag item, or undefined if no drag item has been mapped to this location
     */
    correctDragItemForDropLocation(dropLocation: DropLocation) {
        const currMapping = this.dragAndDropQuestionUtil.solve(this.question, undefined).filter((mapping) => mapping.dropLocation!.id === dropLocation.id)[0];
        return currMapping?.dragItem;
    }
}
