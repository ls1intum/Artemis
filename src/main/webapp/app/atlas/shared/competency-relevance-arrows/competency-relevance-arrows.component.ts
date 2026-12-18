import { Component, computed, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FaIconComponent, FaLayersComponent } from '@fortawesome/angular-fontawesome';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { getCompetencyRelevance } from 'app/atlas/shared/entities/competency.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

/**
 * One to three green arrows that show how relevant an exercise or lecture unit is for a competency (low, medium, high).
 */
@Component({
    selector: 'jhi-competency-relevance-arrows',
    imports: [NgTemplateOutlet, FaIconComponent, FaLayersComponent, TumAetUiTooltipDirective, ArtemisTranslatePipe],
    templateUrl: './competency-relevance-arrows.component.html',
    host: { class: 'inline-flex shrink-0' },
})
export class CompetencyRelevanceArrowsComponent {
    /** The weight of the link between the competency and the exercise or lecture unit */
    readonly weight = input.required<number>();
    /** Whether the arrows explain themselves in a tooltip; off when a surrounding element already has one */
    readonly showTooltip = input(true);

    readonly relevance = computed(() => getCompetencyRelevance(this.weight()));
    readonly offsetEm = computed(() => ({ low: 0, medium: 0.5, high: 1 })[this.relevance()]);

    protected readonly faArrowRight = faArrowRight;
}
