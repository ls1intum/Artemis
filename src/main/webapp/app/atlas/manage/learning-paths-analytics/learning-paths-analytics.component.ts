import { ChangeDetectionStrategy, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { CompetencyNodeValueType } from 'app/openapi/model/competency-node-value-type';
import { LearningPathCompetencyGraph } from 'app/openapi/model/learning-path-competency-graph';
import { AlertService } from 'app/foundation/service/alert.service';
import { CompetencyGraphComponent } from 'app/atlas/manage/competency-graph/competency-graph.component';
import { onError } from 'app/foundation/util/global.utils';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { lastValueFrom } from 'rxjs';

@Component({
    selector: 'jhi-learning-paths-analytics',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [CompetencyGraphComponent, TranslateDirective, NgTemplateOutlet, FormsModule, ArtemisTranslatePipe, TumAetUiProgressSpinnerComponent, TumAetUiRadioButtonComponent],
    templateUrl: './learning-paths-analytics.component.html',
})
export class LearningPathsAnalyticsComponent {
    private readonly learningPathApi = inject(LearningPathApi);
    private readonly alertService = inject(AlertService);

    protected readonly CompetencyNodeValueType = CompetencyNodeValueType;

    readonly courseId = input.required<number>();

    readonly isLoading = signal<boolean>(false);
    readonly instructorCompetencyGraph = signal<LearningPathCompetencyGraph | undefined>(undefined);

    readonly valueSelection = signal<CompetencyNodeValueType>(CompetencyNodeValueType.AverageMasteryProgress);

    constructor() {
        effect(() => {
            const courseId = this.courseId();
            void untracked(() => this.loadInstructionCompetencyGraph(courseId));
        });
    }

    private async loadInstructionCompetencyGraph(courseId: number): Promise<void> {
        try {
            this.isLoading.set(true);
            const instructorCompetencyGraph = await lastValueFrom(this.learningPathApi.getLearningPathCompetencyInstructorGraph(courseId));
            this.instructorCompetencyGraph.set(instructorCompetencyGraph);
        } catch (error) {
            onError(this.alertService, error);
        } finally {
            this.isLoading.set(false);
        }
    }
}
