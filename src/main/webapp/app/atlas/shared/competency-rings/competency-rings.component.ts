import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Component, input } from '@angular/core';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-competency-rings',
    templateUrl: './competency-rings.component.html',
    styleUrls: ['./competency-rings.component.css'],
    standalone: true,
    imports: [TumAetUiTooltipDirective, ArtemisTranslatePipe],
})
export class CompetencyRingsComponent {
    mastery = input(0);
    threshold = input(100);
    mastered = input(false);
    noData = input(false);
    playAnimation = input(true);
    hideTooltip = input(false);

    get masteryPercentage(): number {
        return this.percentageRange(this.mastery());
    }

    get thresholdPercentage(): number {
        return this.percentageRange(this.threshold());
    }

    get tooltipText() {
        return 'artemisApp.competency.competencyCard.ringsTooltip';
    }

    /**
     * Restrict the value to the percentage range (between 0 and 100)
     * @param value
     */
    percentageRange(value: number): number {
        return Math.min(Math.max(value, 0), 100);
    }
}
