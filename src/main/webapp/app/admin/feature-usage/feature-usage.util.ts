import { TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';

import {
    AreaSummary,
    FeatureAdoption,
    FeatureInteraction,
    FeatureKind,
    FeatureSortField,
    FeatureStatusFilter,
    FeatureTableRow,
    FeatureUsageEndpoint,
    FeatureUsageStatus,
    FeatureUsageTrendPoint,
    NotUsedReason,
    PRODUCT_AREAS,
    UserFeatureUsage,
} from './feature-usage.model';

const MILLISECONDS_PER_DAY = 24 * 60 * 60 * 1000;

const INTERACTION_SEVERITY: Record<FeatureInteraction, TumAetUiTagSeverity> = {
    [FeatureInteraction.ACTION]: 'info',
    [FeatureInteraction.VIEW]: 'secondary',
    [FeatureInteraction.AUTOMATIC]: 'contrast',
    [FeatureInteraction.SYSTEM]: 'contrast',
};

/** The tag colour of an interaction: actions stand out, and what does not count as use is kept neutral. */
export function interactionSeverity(interaction: FeatureInteraction): TumAetUiTagSeverity {
    return INTERACTION_SEVERITY[interaction];
}

/** The translation key of a catalogue feature's name or description. */
export function featureTranslationKey(feature: string, field: 'name' | 'description'): string {
    return `artemisApp.featureUsage.catalog.feature.${feature}.${field}`;
}

/** The translation key of a product area's name. */
export function areaTranslationKey(area: string): string {
    return `artemisApp.featureUsage.catalog.area.${area}`;
}

/** Whether calls of this interaction are use of a feature, as opposed to automatic calls by the client or other systems. */
export function countsAsUse(interaction: FeatureInteraction): boolean {
    return interaction === FeatureInteraction.ACTION || interaction === FeatureInteraction.VIEW;
}

/** The HTTP verb of a REST identifier (`GET api/...`), or undefined for git and background entries. */
export function verbOf(endpoint: FeatureUsageEndpoint): string | undefined {
    return endpoint.featureKind === FeatureKind.REST ? endpoint.identifier.slice(0, endpoint.identifier.indexOf(' ')) : undefined;
}

/** The path of a REST identifier, or the whole identifier of a git or background entry. */
export function pathOf(endpoint: FeatureUsageEndpoint): string {
    return endpoint.featureKind === FeatureKind.REST ? endpoint.identifier.slice(endpoint.identifier.indexOf(' ') + 1) : endpoint.identifier;
}

/**
 * Groups the endpoints by the catalogue feature they serve. Endpoints whose label resolves to no feature, which only
 * happens for rows this version no longer offers, are left out: they belong to no feature and are only listed on the
 * endpoints tab.
 */
export function groupEndpointsByFeature(endpoints: FeatureUsageEndpoint[], features: UserFeatureUsage[]): Map<string, FeatureUsageEndpoint[]> {
    const known = new Set(features.map((feature) => feature.feature));
    const grouped = new Map<string, FeatureUsageEndpoint[]>();
    for (const endpoint of endpoints) {
        if (endpoint.featureLabel && known.has(endpoint.featureLabel)) {
            grouped.set(endpoint.featureLabel, [...(grouped.get(endpoint.featureLabel) ?? []), endpoint]);
        }
    }
    return grouped;
}

/** Groups adoption entries by the feature they switch on. */
export function groupAdoptionByFeature(adoption: FeatureAdoption[]): Map<string, FeatureAdoption[]> {
    const grouped = new Map<string, FeatureAdoption[]>();
    for (const entry of adoption) {
        if (entry.feature) {
            grouped.set(entry.feature, [...(grouped.get(entry.feature) ?? []), entry]);
        }
    }
    return grouped;
}

/** Busiest first by use, then by automatic traffic, then by identifier so the order is stable. */
export function sortEndpointsByUse(endpoints: FeatureUsageEndpoint[]): FeatureUsageEndpoint[] {
    const useOf = (endpoint: FeatureUsageEndpoint) => (countsAsUse(endpoint.interaction) ? (endpoint.callCount ?? 0) : 0);
    return [...endpoints].sort(
        (first, second) => useOf(second) - useOf(first) || (second.callCount ?? 0) - (first.callCount ?? 0) || first.identifier.localeCompare(second.identifier),
    );
}

/** Actions and views, which is what use means everywhere on the page. */
export function useCountOf(feature: UserFeatureUsage): number {
    return (feature.actionCount ?? 0) + (feature.viewCount ?? 0);
}

/** The change against the previous period in percent, or undefined when that period saw no use and there is nothing to compare against. */
export function percentChange(current: number, previous: number): number | undefined {
    return previous > 0 ? Math.round(((current - previous) * 100) / previous) : undefined;
}

/** Whether nobody used the feature: it was offered, and saw no action and no view, however many automatic calls it received. */
export function isNotUsed(feature: UserFeatureUsage): boolean {
    return feature.status === FeatureUsageStatus.UNUSED || feature.status === FeatureUsageStatus.ONLY_AUTOMATIC;
}

/**
 * Features nobody used need a decision, so they are told apart by what became of them. A feature stopped when it was used in
 * the period before, enough to have been relied on, and not at all in this one. Mirrors the weekly email.
 */
export function notUsedReason(feature: UserFeatureUsage, comparable: boolean): NotUsedReason {
    if (comparable && (feature.previousUseCount ?? 0) >= MIN_USES_FOR_CHANGE) {
        return NotUsedReason.STOPPED;
    }
    return feature.status === FeatureUsageStatus.ONLY_AUTOMATIC ? NotUsedReason.ONLY_AUTOMATIC : NotUsedReason.NOT_USED;
}

const NOT_USED_ORDER: Record<NotUsedReason, number> = { [NotUsedReason.STOPPED]: 0, [NotUsedReason.ONLY_AUTOMATIC]: 1, [NotUsedReason.NOT_USED]: 2 };

/** The features nobody used, the ones that stopped first because they are the ones somebody would have noticed, then by name. */
export function orderNotUsed(features: UserFeatureUsage[], comparable: boolean, nameOf: (feature: UserFeatureUsage) => string): UserFeatureUsage[] {
    const rank = (feature: UserFeatureUsage) => NOT_USED_ORDER[notUsedReason(feature, comparable)];
    return [...features].sort(
        (first, second) => rank(first) - rank(second) || (second.previousUseCount ?? 0) - (first.previousUseCount ?? 0) || nameOf(first).localeCompare(nameOf(second)),
    );
}

/** Whether a feature belongs in the list the status chip selects. */
export function matchesStatusFilter(feature: UserFeatureUsage, filter: FeatureStatusFilter): boolean {
    switch (filter) {
        case FeatureStatusFilter.USED:
            return feature.status === FeatureUsageStatus.USED;
        case FeatureStatusFilter.NOT_USED:
            return isNotUsed(feature);
        case FeatureStatusFilter.ONLY_VIEWED:
            return feature.noActions;
        default:
            return true;
    }
}

/** What a feature row is ranked by when the column is sorted: percent would put a jump from 1 to 3 above one from 500 to 900. */
function sortValue(feature: UserFeatureUsage, field: FeatureSortField, nameOf: (feature: UserFeatureUsage) => string): string | number | undefined {
    switch (field) {
        case 'name':
            return nameOf(feature);
        case 'uses':
            return useCountOf(feature);
        case 'change':
            return useCountOf(feature) - (feature.previousUseCount ?? 0);
        default:
            return undefined;
    }
}

/**
 * Sorts features by one column. Features without a value, such as an unused one with no last-used day, go last whatever
 * the direction: floating them to the top of a descending sort would bury the rows the column is being sorted for.
 */
export function sortFeatures(features: UserFeatureUsage[], field: FeatureSortField, ascending: boolean, nameOf: (feature: UserFeatureUsage) => string): UserFeatureUsage[] {
    const direction = ascending ? 1 : -1;
    return [...features].sort((first, second) => {
        const firstValue = sortValue(first, field, nameOf);
        const secondValue = sortValue(second, field, nameOf);
        if (firstValue === undefined || secondValue === undefined) {
            return firstValue === secondValue ? nameOf(first).localeCompare(nameOf(second)) : firstValue === undefined ? 1 : -1;
        }
        const order = typeof firstValue === 'number' && typeof secondValue === 'number' ? firstValue - secondValue : String(firstValue).localeCompare(String(secondValue));
        return order * direction || nameOf(first).localeCompare(nameOf(second));
    });
}

/** The knobs that decide which rows the feature table shows and in which order. */
export interface FeatureRowOptions {
    groupByArea: boolean;
    sortField: FeatureSortField;
    ascending: boolean;
    /** Areas whose features are hidden, only meaningful when grouping. */
    collapsedAreas: ReadonlySet<string>;
    /** Features whose detail panel is open. */
    expandedFeatures: ReadonlySet<string>;
    /** Whether the previous period was recorded in full, which decides whether a feature can be said to have stopped. */
    comparable: boolean;
    /** Whether the features nobody used follow the used ones under a heading of their own, which only a mixed list needs. */
    sectioned: boolean;
    nameOf: (feature: UserFeatureUsage) => string;
}

/**
 * Flattens the features into the rows of the table: the used ones ordered by the sorted column, then the ones nobody used,
 * then the ones this deployment does not offer. The same features can be listed under a heading per product area instead.
 * An opened feature is followed by its detail row, so the template renders a plain table instead of a recursive component.
 *
 * @param features the features to show, already filtered
 * @param options  grouping, sorting and which rows are open
 */
export function buildFeatureRows(features: UserFeatureUsage[], options: FeatureRowOptions): FeatureTableRow[] {
    const rows: FeatureTableRow[] = [];
    const pushFeature = (feature: UserFeatureUsage) => {
        const expanded = options.expandedFeatures.has(feature.feature);
        rows.push({ key: feature.feature, kind: 'feature', area: feature.area, feature, expanded });
        if (expanded) {
            rows.push({ key: `${feature.feature}/detail`, kind: 'detail', area: feature.area, feature });
        }
    };
    const parts = (list: UserFeatureUsage[]) => ({
        used: sortFeatures(
            list.filter((feature) => !isNotUsed(feature) && feature.status !== FeatureUsageStatus.NOT_AVAILABLE),
            options.sortField,
            options.ascending,
            options.nameOf,
        ),
        notUsed: orderNotUsed(list.filter(isNotUsed), options.comparable, options.nameOf),
        notOffered: list
            .filter((feature) => feature.status === FeatureUsageStatus.NOT_AVAILABLE)
            .sort((first, second) => options.nameOf(first).localeCompare(options.nameOf(second))),
    });
    if (!options.groupByArea) {
        const { used, notUsed, notOffered } = parts(features);
        used.forEach(pushFeature);
        if (options.sectioned && notUsed.length) {
            rows.push({ key: 'section/not-used', kind: 'section', area: '', count: notUsed.length });
        }
        notUsed.forEach(pushFeature);
        notOffered.forEach(pushFeature);
        return rows;
    }
    for (const area of PRODUCT_AREAS) {
        const areaFeatures = features.filter((feature) => feature.area === area);
        if (!areaFeatures.length) {
            continue;
        }
        const offered = areaFeatures.filter((feature) => feature.status !== FeatureUsageStatus.NOT_AVAILABLE);
        const collapsed = options.collapsedAreas.has(area);
        rows.push({
            key: area,
            kind: 'area',
            area,
            usedFeatures: offered.filter((feature) => feature.status === FeatureUsageStatus.USED).length,
            availableFeatures: offered.length,
            useCount: areaFeatures.reduce((total, feature) => total + useCountOf(feature), 0),
            collapsed,
        });
        if (!collapsed) {
            const { used, notUsed, notOffered } = parts(areaFeatures);
            [...used, ...notUsed, ...notOffered].forEach(pushFeature);
        }
    }
    return rows;
}

/** How many uses either period needs for a change to mean something: three uses against two is not a trend. */
export const MIN_USES_FOR_CHANGE = 10;

/** What a feature has to change by, in percent, to count as growing or declining. Mirrors the weekly email. */
export const MIN_CHANGE_PERCENT = 10;

/** Whether a feature's change against the period before is big enough to be worth a line, in relative and in absolute terms. */
function isNoticeable(feature: UserFeatureUsage): boolean {
    const current = useCountOf(feature);
    const previous = feature.previousUseCount ?? 0;
    if (Math.max(current, previous) < MIN_USES_FOR_CHANGE) {
        return false;
    }
    // Compared unrounded: 219 against 200 is 9.5 percent, which the displayed 10 must not let through
    return previous === 0 || Math.abs(current - previous) * 100 >= MIN_CHANGE_PERCENT * previous;
}

/**
 * The features whose use grew and fell the most against the period before, ranked by the absolute change: a jump from 500
 * to 900 matters more than one from 1 to 3, whatever the percentages say. A feature that dropped to nothing is not among
 * the declining ones, it stopped, and is listed with the ones nobody used.
 */
export function biggestChanges(features: UserFeatureUsage[], limit: number): { growing: UserFeatureUsage[]; declining: UserFeatureUsage[] } {
    const offered = features.filter((feature) => feature.status !== FeatureUsageStatus.NOT_AVAILABLE && isNoticeable(feature));
    const difference = (feature: UserFeatureUsage) => useCountOf(feature) - (feature.previousUseCount ?? 0);
    return {
        growing: offered
            .filter((feature) => difference(feature) > 0)
            .sort((first, second) => difference(second) - difference(first))
            .slice(0, limit),
        declining: offered
            .filter((feature) => useCountOf(feature) > 0 && difference(feature) < 0)
            .sort((first, second) => difference(first) - difference(second))
            .slice(0, limit),
    };
}

/** One summary per product area that offers features or saw use, busiest first. */
export function summarizeAreas(features: UserFeatureUsage[]): AreaSummary[] {
    const summaries: AreaSummary[] = [];
    for (const area of PRODUCT_AREAS) {
        const ofArea = features.filter((feature) => feature.area === area);
        const offered = ofArea.filter((feature) => feature.status !== FeatureUsageStatus.NOT_AVAILABLE);
        const useCount = ofArea.reduce((total, feature) => total + useCountOf(feature), 0);
        const previousUseCount = ofArea.reduce((total, feature) => total + (feature.previousUseCount ?? 0), 0);
        if (offered.length || useCount || previousUseCount) {
            summaries.push({
                area,
                usedFeatures: offered.filter((feature) => feature.status === FeatureUsageStatus.USED).length,
                availableFeatures: offered.length,
                useCount,
                previousUseCount,
            });
        }
    }
    return summaries.sort((first, second) => second.useCount - first.useCount);
}

/**
 * Expands the trend into one point per day of the window and series, filling the days the server left out with zero.
 *
 * The query returns only the days that saw calls, and the chart's axis is categorical: it draws the points it is given,
 * evenly spaced, whatever their dates. A feature used on the first and last day of a week would otherwise render as two
 * adjacent points, which reads as steady use across the week instead of two isolated bursts with five silent days
 * between them.
 *
 * The window is materialised from the overview's `from`, which the server derived from its own clock, rather than from the
 * browser's. A viewer whose clock is off by a day would otherwise generate day keys that match none of the server's
 * buckets, and the chart would show a flat zero line for a feature that is in fact used.
 *
 * @param points       the trend as the server returned it
 * @param from         the first day of the window, as `YYYY-MM-DD`
 * @param days         the length of the window
 * @param interactions the interactions to sum into this series
 */
export function dailySeries(points: FeatureUsageTrendPoint[], from: string, days: number, interactions: FeatureInteraction[]): { name: string; value: number }[] {
    const callsByDay = new Map<string, number>();
    for (const point of points) {
        if (interactions.includes(point.interaction)) {
            callsByDay.set(point.usageDay, (callsByDay.get(point.usageDay) ?? 0) + point.callCount);
        }
    }
    const firstDay = Date.parse(`${from}T00:00:00Z`);
    const series: { name: string; value: number }[] = [];
    for (let offset = 0; offset < days; offset++) {
        const day = new Date(firstDay + offset * MILLISECONDS_PER_DAY).toISOString().slice(0, 10);
        series.push({ name: day, value: callsByDay.get(day) ?? 0 });
    }
    return series;
}
