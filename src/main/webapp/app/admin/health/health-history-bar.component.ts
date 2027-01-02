import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ServiceHealthHistoryEnum } from 'app/openapi/model/service-health';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

interface Beat {
    status: ServiceHealthHistoryEnum;
    minutesAgo: number;
}

/**
 * The strip of small bars that shows how a service was doing in the last 30 minutes, one bar per minute, the oldest on the left.
 * Like the status page of the AET, a green bar is a minute in which the service worked and a red one a minute in which it did not.
 */
@Component({
    selector: 'jhi-health-history-bar',
    templateUrl: './health-history-bar.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ArtemisTranslatePipe],
})
export class HealthHistoryBarComponent {
    /** The status of each minute, oldest first. */
    readonly history = input.required<ServiceHealthHistoryEnum[]>();

    /** How many minutes one bar covers. */
    readonly intervalMinutes = input(1);

    protected readonly beats = computed<Beat[]>(() => {
        const history = this.history();
        return history.map((status, index) => ({ status, minutesAgo: (history.length - 1 - index) * this.intervalMinutes() }));
    });

    /** A summary for assistive technology, which cannot read colors: how many minutes were up, degraded and down, and how many had no result. */
    protected readonly summary = computed(() => {
        const counts = { UP: 0, DEGRADED: 0, DOWN: 0, noData: 0 };
        for (const status of this.history()) {
            if (status === 'UP' || status === 'DEGRADED' || status === 'DOWN') {
                counts[status]++;
            } else {
                counts.noData++;
            }
        }
        return counts;
    });

    protected barClass(status: ServiceHealthHistoryEnum): string {
        switch (status) {
            case 'UP':
                return 'bg-state-success';
            case 'DEGRADED':
                return 'bg-state-warning';
            case 'DOWN':
                return 'bg-state-danger';
            case 'UNKNOWN':
                return 'bg-surface-hover';
            case 'NO_DATA':
                return 'bg-border';
            default:
                return 'bg-border';
        }
    }
}
