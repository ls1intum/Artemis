import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiLineChartComponent, TumAetUiLineChartConfig } from '@tumaet/ui-angular/chart';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TranslateService } from '@ngx-translate/core';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { GraphColors } from 'app/exercise/shared/entities/statistics.model';
import { multiSeriesLineChart } from 'app/shared-ui/chart/tum-aet-ui-chart-adapters';

import { FeatureUsageService } from '../feature-usage.service';
import { FeatureInteraction } from '../feature-usage.model';
import { dailySeries } from '../feature-usage.util';

/**
 * The daily calls of one feature, or of one endpoint, split into actions, views and the calls that do not count as use.
 *
 * Fetches its own data when it is shown and again when its inputs change, so a table row only pays for the chart when it
 * is opened, and the request is cancelled when the row is closed or the window changes before the answer arrives.
 */
@Component({
    selector: 'jhi-feature-usage-trend',
    templateUrl: './feature-usage-trend.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [FaIconComponent, TranslateDirective, ArtemisTranslatePipe, TumAetUiLineChartComponent, TumAetUiMessageComponent],
})
export class FeatureUsageTrendComponent {
    private readonly featureUsageService = inject(FeatureUsageService);
    private readonly translateService = inject(TranslateService);

    /** The catalogue feature to chart, summed over its endpoints. Exactly one of this and {@link featureId} is set. */
    readonly feature = input<string>();
    /** The inventory row of the endpoint to chart. */
    readonly featureId = input<number>();
    readonly days = input.required<number>();
    /** The first day of the window, as the server derived it, so the chart does not depend on the viewer's clock. */
    readonly from = input.required<string>();
    readonly callerRole = input<string>();

    protected readonly faSpinner = faSpinner;

    /** Not a computed: it depends on nothing, so recomputing it would only pretend to be reactive. */
    protected readonly chartConfig: TumAetUiLineChartConfig = { yAxis: { min: 0 }, legend: true };

    protected readonly trend = rxResource({
        params: () => ({ feature: this.feature(), featureId: this.featureId(), days: this.days(), callerRole: this.callerRole() }),
        stream: ({ params }) =>
            params.feature !== undefined
                ? this.featureUsageService.getFeatureTrend(params.feature, params.days, params.callerRole)
                : this.featureUsageService.getEndpointTrend([params.featureId ?? -1], params.days, params.callerRole),
    });

    protected readonly chartData = computed(() => {
        if (!this.trend.hasValue()) {
            return undefined;
        }
        const points = this.trend.value();
        const series = (interactions: FeatureInteraction[]) => dailySeries(points, this.from(), this.days(), interactions);
        return multiSeriesLineChart(
            [
                { name: this.translateService.instant('artemisApp.featureUsage.column.actions'), series: series([FeatureInteraction.ACTION]) },
                { name: this.translateService.instant('artemisApp.featureUsage.column.views'), series: series([FeatureInteraction.VIEW]) },
                { name: this.translateService.instant('artemisApp.featureUsage.column.automatic'), series: series([FeatureInteraction.AUTOMATIC]) },
                { name: this.translateService.instant('artemisApp.featureUsage.column.system'), series: series([FeatureInteraction.SYSTEM]) },
            ],
            [GraphColors.DARK_BLUE, GraphColors.GREEN, GraphColors.GREY, GraphColors.LIGHT_GREY],
        );
    });
}
