import { DecimalPipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CompetencyRelevanceArrowsComponent } from 'app/atlas/shared/competency-relevance-arrows/competency-relevance-arrows.component';
import { getCompetencyRelevance } from 'app/atlas/shared/entities/competency.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

@Component({
    selector: 'jhi-competency-contribution-card',
    imports: [
        DecimalPipe,
        CompetencyRelevanceArrowsComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        RouterLink,
        TumAetUiCardComponent,
        TumAetUiProgressBarComponent,
    ],
    templateUrl: './competency-contribution-card.component.html',
})
export class CompetencyContributionCardComponent {
    courseId = input.required<number>();
    competencyId = input.required<number>();
    title = input.required<string>();
    weight = input.required<number>();
    mastery = input<number>();

    protected readonly relevance = computed(() => getCompetencyRelevance(this.weight()));
}
