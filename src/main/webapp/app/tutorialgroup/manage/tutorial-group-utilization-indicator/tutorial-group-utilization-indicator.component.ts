import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TumAetUiProgressBarComponent, TumAetUiProgressBarSeverity } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TutorialGroup } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { UNDER_ATTENDED_PERCENTAGE, WELL_UTILIZED_PERCENTAGE, formatAverageAttendance, tutorialGroupUtilization } from 'app/tutorialgroup/shared/util/tutorial-group-utilization';

@Component({
    selector: 'jhi-tutorial-group-utilization-indicator',
    templateUrl: './tutorial-group-utilization-indicator.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [TumAetUiProgressBarComponent, TumAetUiTooltipDirective, ArtemisTranslatePipe],
})
export class TutorialGroupUtilizationIndicatorComponent {
    readonly tutorialGroup = input.required<TutorialGroup>();

    readonly utilization = computed(() => tutorialGroupUtilization(this.tutorialGroup()));

    /** The average number of attendees, rounded for display: the server sends it unrounded. */
    protected readonly averageAttendance = computed(() => {
        const averageAttendance = this.tutorialGroup().averageAttendance;
        return averageAttendance === undefined || averageAttendance === null ? undefined : formatAverageAttendance(averageAttendance);
    });

    /** The bar alone carries the state, across three bands; the percentage beside it stays in the body text color. */
    protected readonly severity = computed<TumAetUiProgressBarSeverity>(() => {
        const utilization = this.utilization();
        // The template only instantiates the bar for a known utilization, so an unknown one never reaches a band.
        if (utilization === undefined || utilization < UNDER_ATTENDED_PERCENTAGE) {
            return 'danger';
        }
        return utilization < WELL_UTILIZED_PERCENTAGE ? 'warn' : 'success';
    });
}
