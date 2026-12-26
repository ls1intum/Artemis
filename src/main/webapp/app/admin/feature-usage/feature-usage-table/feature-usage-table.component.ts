import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { map } from 'rxjs';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TranslateService } from '@ngx-translate/core';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

import { FeatureAdoption, FeatureSortField, FeatureTableRow, FeatureUsageEndpoint, FeatureUsageStatus, NotUsedReason, UserFeatureUsage } from '../feature-usage.model';
import { areaTranslationKey, buildFeatureRows, featureTranslationKey, isNotUsed, notUsedReason, useCountOf } from '../feature-usage.util';
import { FeatureUsageChangeComponent } from '../feature-usage-change/feature-usage-change.component';
import { FeatureUsageDetailComponent } from '../feature-usage-detail/feature-usage-detail.component';
import { FeatureUsageActivityStripComponent } from '../feature-usage-activity-strip/feature-usage-activity-strip.component';

/** The share of failed actions and views from which a feature is flagged. Below it, errors are the ordinary noise of a busy server. */
const ERROR_RATE_FLAGGED_FROM_PERCENT = 5;

/**
 * The one table the page is about: a row per feature with how much it was used, whether that is more or less than before,
 * and on which days. Anything further opens under the row.
 *
 * The features that were used come first, busiest on top, and the ones nobody used follow under a heading of their own, so
 * one scroll answers "what do people use" and "what do they not". Filtered to the features nobody used, the table tells them
 * apart by what became of them instead. The same features can be listed under a heading per product area.
 */
@Component({
    selector: 'jhi-feature-usage-table',
    templateUrl: './feature-usage-table.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        DecimalPipe,
        NgTemplateOutlet,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiTableLayoutComponent,
        TumAetUiTableDirective,
        TumAetUiTableSortableColumnComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        FeatureUsageChangeComponent,
        FeatureUsageDetailComponent,
        FeatureUsageActivityStripComponent,
    ],
})
export class FeatureUsageTableComponent {
    private readonly translateService = inject(TranslateService);

    readonly features = input.required<UserFeatureUsage[]>();
    readonly endpointsByFeature = input.required<Map<string, FeatureUsageEndpoint[]>>();
    readonly adoptionByFeature = input.required<Map<string, FeatureAdoption[]>>();
    readonly groupByArea = input<boolean>(false);
    /** Whether the previous period was recorded in full. Without it a change would only reflect the missing data. */
    readonly comparable = input<boolean>(true);
    /** Whether the table lists nothing but the features nobody used, which then get the columns that tell them apart. */
    readonly notUsedView = input<boolean>(false);
    readonly days = input.required<number>();
    readonly from = input.required<string>();
    readonly callerRole = input<string>();

    protected readonly FeatureUsageStatus = FeatureUsageStatus;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faChevronRight = faChevronRight;
    protected readonly featureTranslationKey = featureTranslationKey;
    protected readonly areaTranslationKey = areaTranslationKey;
    protected readonly NotUsedReason = NotUsedReason;
    protected readonly useCountOf = useCountOf;
    protected readonly noAdoption: FeatureAdoption[] = [];
    protected readonly noEndpoints: FeatureUsageEndpoint[] = [];

    readonly sortField = signal<FeatureSortField>('uses');
    readonly sortAscending = signal<boolean>(false);
    readonly expandedFeatures = signal<ReadonlySet<string>>(new Set());
    readonly collapsedAreas = signal<ReadonlySet<string>>(new Set());

    /** The current language, so the names rows are ordered by are translated again when it changes. */
    private readonly language = toSignal(this.translateService.onLangChange.pipe(map((event) => event.lang)), { initialValue: this.translateService.getCurrentLang() ?? '' });

    /** The busiest feature of those listed, which the bars in the use column are drawn relative to. */
    protected readonly maxUse = computed(() => Math.max(1, ...this.features().map((feature) => useCountOf(feature))));

    readonly rows = computed<FeatureTableRow[]>(() => {
        this.language();
        return buildFeatureRows(this.features(), {
            groupByArea: this.groupByArea(),
            sortField: this.sortField(),
            ascending: this.sortAscending(),
            collapsedAreas: this.collapsedAreas(),
            expandedFeatures: this.expandedFeatures(),
            comparable: this.comparable(),
            sectioned: !this.notUsedView(),
            nameOf: (feature) => this.translateService.instant(featureTranslationKey(feature.feature, 'name')),
        });
    });

    onSort(event: TumAetUiTableSortEvent): void {
        this.sortField.set(event.field as FeatureSortField);
        this.sortAscending.set(event.order === 1);
    }

    toggleFeature(feature: string): void {
        this.expandedFeatures.update((expanded) => toggled(expanded, feature));
    }

    toggleArea(area: string): void {
        this.collapsedAreas.update((collapsed) => toggled(collapsed, area));
    }

    /** The share of the busiest feature's use, for the width of the bar. */
    protected barWidth(feature: UserFeatureUsage): number {
        return (useCountOf(feature) / this.maxUse()) * 100;
    }

    /** The share of failed actions and views, or undefined when there were none to fail. */
    protected errorRate(feature: UserFeatureUsage): number | undefined {
        const uses = useCountOf(feature);
        return uses ? (feature.errorCount / uses) * 100 : undefined;
    }

    /** Whether so many of the feature's actions and views failed that the row says so. */
    protected hasManyErrors(feature: UserFeatureUsage): boolean {
        return (this.errorRate(feature) ?? 0) >= ERROR_RATE_FLAGGED_FROM_PERCENT;
    }

    /** Whether the row is one of the features nobody used, which is described by what became of it rather than by a number. */
    protected isNotUsedRow(feature: UserFeatureUsage): boolean {
        return isNotUsed(feature) && feature.status !== FeatureUsageStatus.NOT_AVAILABLE;
    }

    protected reasonOf(feature: UserFeatureUsage): NotUsedReason {
        return notUsedReason(feature, this.comparable());
    }

    /** A feature that was not used before and is now has nothing to compare with, which the row marks instead of a percentage. */
    protected isNew(feature: UserFeatureUsage): boolean {
        return this.comparable() && feature.status === FeatureUsageStatus.USED && (feature.previousUseCount ?? 0) === 0;
    }

    /** Calls that were not use: the ones a page made on its own and the ones other systems made. */
    protected otherCalls(feature: UserFeatureUsage): number {
        return (feature.automaticCount ?? 0) + (feature.systemCount ?? 0);
    }

    protected trendLabel(feature: UserFeatureUsage): string {
        return this.translateService.instant('artemisApp.featureUsage.trendLabel', { feature: this.translateService.instant(featureTranslationKey(feature.feature, 'name')) });
    }
}

function toggled(set: ReadonlySet<string>, key: string): ReadonlySet<string> {
    const next = new Set(set);
    if (!next.delete(key)) {
        next.add(key);
    }
    return next;
}
