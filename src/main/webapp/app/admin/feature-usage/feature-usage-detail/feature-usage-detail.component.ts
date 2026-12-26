import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

import { FeatureAdoption, FeatureUsageEndpoint, UserFeatureUsage } from '../feature-usage.model';
import { featureTranslationKey, interactionSeverity, pathOf, sortEndpointsByUse, useCountOf, verbOf } from '../feature-usage.util';
import { FeatureUsageTrendComponent } from '../feature-usage-trend/feature-usage-trend.component';

/**
 * Everything the table row of a feature leaves out, shown under the row when it is opened: what the feature is, how its
 * use splits into actions and views, what does not count as use, the daily chart, and the endpoints behind it.
 *
 * Keeping this out of the row is what lets the table stay at a handful of columns that can be scanned and sorted.
 */
@Component({
    selector: 'jhi-feature-usage-detail',
    templateUrl: './feature-usage-detail.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [DecimalPipe, TranslateDirective, ArtemisTranslatePipe, TumAetUiTagComponent, FeatureUsageTrendComponent],
})
export class FeatureUsageDetailComponent {
    readonly feature = input.required<UserFeatureUsage>();
    readonly endpoints = input.required<FeatureUsageEndpoint[]>();
    readonly adoption = input.required<FeatureAdoption[]>();
    readonly days = input.required<number>();
    readonly from = input.required<string>();
    readonly callerRole = input<string>();

    protected readonly featureTranslationKey = featureTranslationKey;
    protected readonly interactionSeverity = interactionSeverity;
    protected readonly verbOf = verbOf;
    protected readonly pathOf = pathOf;

    protected readonly sortedEndpoints = computed(() => sortEndpointsByUse(this.endpoints()));

    /** The mean time of the calls that count as use, or undefined when there were none. */
    protected readonly meanDurationMs = computed<number | undefined>(() => {
        const calls = useCountOf(this.feature());
        return calls ? this.feature().durationSumMs / calls : undefined;
    });

    /** Whether there is anything to chart. A feature without a single call has an empty chart, which says nothing. */
    protected readonly hasCalls = computed(() => {
        const feature = this.feature();
        return feature.actionCount + feature.viewCount + feature.automaticCount + feature.systemCount > 0;
    });
}
