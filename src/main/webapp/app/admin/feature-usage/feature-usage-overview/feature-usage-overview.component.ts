import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { TranslateService } from '@ngx-translate/core';
import { map } from 'rxjs';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';

import { AreaSummary, FeatureUsageOverview, FeatureUsageStatus, NotUsedReason, UserFeatureUsage } from '../feature-usage.model';
import { areaTranslationKey, biggestChanges, featureTranslationKey, isNotUsed, notUsedReason, orderNotUsed, summarizeAreas, useCountOf } from '../feature-usage.util';
import { FeatureUsageChangeComponent } from '../feature-usage-change/feature-usage-change.component';
import { FeatureUsageUsesChartComponent } from '../feature-usage-uses-chart/feature-usage-uses-chart.component';

/** How many features each of the lists names. The rest is one click away in the features tab. */
const LIST_LENGTH = 4;
const NOT_USED_LIST_LENGTH = 5;

/**
 * What the page opens on: whether use is going up or down, which areas are alive, which features grew, shrank or stopped, and
 * which are offered and not used. It is the page's twin of the weekly email, so the two tell the same story.
 *
 * Everything here is arithmetic on the report the page already has. Nothing is a second source of truth, so the overview and
 * the table cannot disagree.
 */
@Component({
    selector: 'jhi-feature-usage-overview',
    templateUrl: './feature-usage-overview.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        DecimalPipe,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        TumAetUiCardComponent,
        TumAetUiTagComponent,
        FeatureUsageChangeComponent,
        FeatureUsageUsesChartComponent,
    ],
})
export class FeatureUsageOverviewComponent {
    private readonly translateService = inject(TranslateService);

    readonly overview = input.required<FeatureUsageOverview>();
    /** Whether the previous period was recorded in full. Without it nothing is compared, because every number would read as growth. */
    readonly comparable = input<boolean>(true);
    /** Asked for when the reader wants the whole list of features nobody used. */
    readonly showNotUsed = output<void>();

    /** The current language, so the lists that are ordered by name are ordered again when it changes. */
    private readonly language = toSignal(this.translateService.onLangChange.pipe(map((event) => event.lang)), { initialValue: this.translateService.getCurrentLang() ?? '' });

    protected readonly faArrowRight = faArrowRight;
    protected readonly NotUsedReason = NotUsedReason;
    protected readonly areaTranslationKey = areaTranslationKey;
    protected readonly featureTranslationKey = featureTranslationKey;
    protected readonly useCountOf = useCountOf;

    protected readonly features = computed<UserFeatureUsage[]>(() => this.overview().features ?? []);

    protected readonly useCount = computed(() => this.overview().actionCount + this.overview().viewCount);

    protected readonly notUsedCount = computed(() => this.overview().unusedFeatures + this.overview().onlyAutomatic);

    /** The features offered now that the period before did not use either, which is what the not used count is compared with. */
    protected readonly previousNotUsedCount = computed(() => this.overview().availableFeatures - this.overview().previousUsedFeatures);

    protected readonly areas = computed<AreaSummary[]>(() => summarizeAreas(this.features()));

    protected readonly changes = computed(() => biggestChanges(this.features(), LIST_LENGTH));

    /** The features nobody used, the ones that stopped first, and only as many as fit beside the other lists. */
    private readonly notUsed = computed<UserFeatureUsage[]>(() => {
        this.language();
        return orderNotUsed(
            this.features().filter((feature) => isNotUsed(feature) && feature.status !== FeatureUsageStatus.NOT_AVAILABLE),
            this.comparable(),
            (feature) => this.translateService.instant(featureTranslationKey(feature.feature, 'name')),
        );
    });

    protected readonly notUsedList = computed(() => this.notUsed().slice(0, NOT_USED_LIST_LENGTH));

    protected readonly notUsedRemaining = computed(() => this.notUsed().length - NOT_USED_LIST_LENGTH);

    protected reasonOf(feature: UserFeatureUsage): NotUsedReason {
        return notUsedReason(feature, this.comparable());
    }

    /** One entry per offered feature of the area, whether it was used, for the segments of the bar. */
    protected segmentsOf(area: AreaSummary): boolean[] {
        return Array.from({ length: area.availableFeatures }, (_, index) => index < area.usedFeatures);
    }
}
