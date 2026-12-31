import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Component, TemplateRef, ViewEncapsulation, computed, inject, input } from '@angular/core';
import { isEmpty } from 'lodash-es';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { ApollonConversionApi } from 'app/openapi/api/apollon-conversion-api';
import { downloadStream } from 'app/foundation/util/download.util';
import { tap } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { Detail } from 'app/shared-ui/detail-overview-list/detail.model';
import { UMLModel } from '@tumaet/apollon/model';
import { addPublicFilePrefix } from 'app/app.constants';
import { DetailOverviewNavigationBarComponent } from '../detail-overview-navigation-bar/detail-overview-navigation-bar.component';
import { HelpIconComponent } from '../components/help-icon/help-icon.component';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { NgOptimizedImage, NgTemplateOutlet } from '@angular/common';
import { StructuredGradingInstructionsAssessmentLayoutComponent } from 'app/assessment/manage/structured-grading-instructions-assessment-layout/structured-grading-instructions-assessment-layout.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { BuildContainersDetailsComponent } from 'app/programming/manage/build-plan-editor/build-containers-details/build-containers-details.component';
import { ExerciseDetailDirective } from './exercise-detail.directive';
import { NoDataComponent } from '../components/no-data/no-data-component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ProgrammingExerciseReadonlyTimelineComponent } from '../../programming/shared/programming-exercise-timeline/programming-exercise-readonly-timeline.component';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

export interface DetailOverviewSection {
    headline: string;
    details: Detail[];
}

export interface DetailOverviewContentSection {
    headline: string;
    content: TemplateRef<unknown>;
}

export enum DetailType {
    Link = 'detail-link',
    Text = 'detail-text',
    DefaultProfilePicture = 'detail-default-profile-picture',
    Image = 'detail-image',
    Date = 'detail-date',
    Boolean = 'detail-boolean',
    Markdown = 'detail-markdown',
    GradingCriteria = 'detail-grading-criteria',
    ModelingEditor = 'detail-modeling-editor',
    ProgrammingRepositoryBuildOverview = 'detail-repository-build-overview',
    ProgrammingDiffReport = 'detail-diff-report',
    ProgrammingProblemStatement = 'detail-problem-statement',
    ProgrammingTimeline = 'detail-timeline',
    ProgrammingBuildContainers = 'detail-build-containers',
    ExerciseCategories = 'detail-exercise-categories',
}

@Component({
    selector: 'jhi-detail-overview-list',
    templateUrl: './detail-overview-list.component.html',
    styleUrls: ['./detail-overview-list.component.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [
        ExerciseStatementStylesDirective,
        ProblemStatementDirective,
        MarkdownDirective,
        TumAetUiButtonDirective,
        NgOptimizedImage,
        DetailOverviewNavigationBarComponent,
        HelpIconComponent,
        ProgrammingExerciseInstructionComponent,
        NgTemplateOutlet,
        StructuredGradingInstructionsAssessmentLayoutComponent,
        TranslateDirective,
        ModelingEditorComponent,
        BuildContainersDetailsComponent,
        ExerciseDetailDirective,
        NoDataComponent,
        ArtemisTranslatePipe,
        ProgrammingExerciseReadonlyTimelineComponent,
    ],
})
export class DetailOverviewListComponent {
    private readonly apollonConversionApi = inject(ApollonConversionApi);
    private readonly alertService = inject(AlertService);

    protected readonly isEmpty = isEmpty;
    protected readonly DetailType = DetailType;
    protected readonly FeatureToggle = FeatureToggle;
    protected readonly ButtonSize = ButtonSize;

    sections = input.required<DetailOverviewSection[]>();
    /** Optional contextual tools rendered alongside a visible section heading. */
    readonly sectionActions = input<Readonly<Record<string, TemplateRef<unknown>>>>({});
    /** A final section with custom content, included in the section navigation. */
    readonly footerSection = input<DetailOverviewContentSection>();

    // headline list for navigation bar
    readonly headlines = computed<{ id: string; translationKey: string }[]>(() =>
        [...this.sections(), ...(this.footerSection() ? [this.footerSection()!] : [])].map((section) => {
            return {
                id: section.headline.replaceAll('.', '-'),
                translationKey: section.headline,
            };
        }),
    );
    // headline record to avoid function call in html
    readonly headlinesRecord = computed<Record<string, string>>(() =>
        this.headlines().reduce((previousValue, currentValue) => {
            return cloneWith(previousValue, { [currentValue.translationKey]: currentValue.id });
        }, {}),
    );

    downloadApollonDiagramAsPDf(umlModel?: UMLModel, title?: string) {
        if (umlModel) {
            this.apollonConversionApi
                .convertApollonModel({ model: JSON.stringify(umlModel) })
                .pipe(tap((response) => downloadStream(response.body, 'application/pdf', `${title}-example-solution`)))
                .subscribe({
                    error: () => {
                        this.alertService.error('artemisApp.modelingExercise.apollonConversion.error');
                    },
                });
        }
    }

    protected readonly addPublicFilePrefix = addPublicFilePrefix;
}
