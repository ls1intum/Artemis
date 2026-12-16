import { describe, expect, it } from 'vitest';

import {
    FeatureInteraction,
    FeatureKind,
    FeatureSortField,
    FeatureStatusFilter,
    FeatureUsageEndpoint,
    FeatureUsageStatus,
    FeatureUsageTrendPoint,
    NotUsedReason,
    UserFeatureUsage,
} from './feature-usage.model';
import {
    biggestChanges,
    buildFeatureRows,
    dailySeries,
    groupAdoptionByFeature,
    groupEndpointsByFeature,
    matchesStatusFilter,
    notUsedReason,
    orderNotUsed,
    pathOf,
    percentChange,
    sortEndpointsByUse,
    sortFeatures,
    summarizeAreas,
    useCountOf,
    verbOf,
} from './feature-usage.util';

function endpoint(featureId: number, overrides: Partial<FeatureUsageEndpoint>): FeatureUsageEndpoint {
    return {
        featureId,
        featureKind: FeatureKind.REST,
        module: 'programming',
        identifier: `GET api/programming/endpoint-${featureId}`,
        interaction: FeatureInteraction.VIEW,
        resource: 'SomeResource',
        callCount: 0,
        errorCount: 0,
        durationSumMs: 0,
        durationMaxMs: 0,
        activeDays: 0,
        ...overrides,
    };
}

function feature(name: string, area: string, overrides: Partial<UserFeatureUsage> = {}): UserFeatureUsage {
    return {
        feature: name,
        area,
        status: FeatureUsageStatus.USED,
        noActions: false,
        actionCount: 0,
        viewCount: 0,
        automaticCount: 0,
        systemCount: 0,
        errorCount: 0,
        durationSumMs: 0,
        durationMaxMs: 0,
        activeDays: 0,
        actionDays: 0,
        endpointCount: 1,
        hasActionEndpoints: true,
        previousUseCount: 0,
        ...overrides,
    };
}

describe('feature usage utilities', () => {
    const commit = endpoint(1, { identifier: 'POST api/programming/commit', interaction: FeatureInteraction.ACTION, resource: 'RepositoryResource', callCount: 15, errorCount: 3 });
    const files = endpoint(2, { identifier: 'GET api/programming/files', resource: 'RepositoryResource', callCount: 40 });
    const clone = endpoint(3, { featureKind: FeatureKind.GIT, module: 'localvc', identifier: 'fetch/assignment', resource: undefined, callCount: 5 });
    const probe = endpoint(4, {
        module: 'hyperion',
        identifier: 'GET api/hyperion/variant-jobs',
        interaction: FeatureInteraction.AUTOMATIC,
        resource: 'VariantResource',
        callCount: 700,
    });

    const editor = feature('PROGRAMMING_ONLINE_EDITOR', 'PROGRAMMING', { actionCount: 15, viewCount: 45, errorCount: 3, activeDays: 4, lastUsedDay: '2026-09-20' });
    const variants = feature('HYPERION_VARIANT_GENERATION', 'AI_AUTHORING', { status: FeatureUsageStatus.ONLY_AUTOMATIC, automaticCount: 700 });
    const science = feature('SCIENCE', 'COMPETENCIES', { status: FeatureUsageStatus.NOT_AVAILABLE, endpointCount: 0 });

    it('should split a REST identifier into verb and path and leave other kinds whole', () => {
        expect(verbOf(commit)).toBe('POST');
        expect(pathOf(commit)).toBe('api/programming/commit');
        expect(verbOf(clone)).toBeUndefined();
        expect(pathOf(clone)).toBe('fetch/assignment');
    });

    it('should group endpoints by feature and leave out those that belong to no feature', () => {
        const grouped = groupEndpointsByFeature(
            [
                { ...commit, featureLabel: editor.feature },
                { ...probe, featureLabel: variants.feature },
                { ...files, featureLabel: 'configuration/old-label' },
                { ...clone, featureLabel: undefined },
            ],
            [editor, variants],
        );

        expect([...grouped.keys()]).toEqual([editor.feature, variants.feature]);
        expect(grouped.get(editor.feature)).toHaveLength(1);
    });

    it('should group adoption by the feature it switches on', () => {
        const grouped = groupAdoptionByFeature([
            { module: 'programming', key: 'online-editor', feature: editor.feature, count: 3, total: 10 },
            { module: 'programming', key: 'unmapped', count: 1, total: 10 },
        ]);

        expect([...grouped.keys()]).toEqual([editor.feature]);
    });

    it('should fill every day of the window and sum only the requested interactions', () => {
        const points: FeatureUsageTrendPoint[] = [
            { usageDay: '2026-09-01', interaction: FeatureInteraction.ACTION, callCount: 2 },
            { usageDay: '2026-09-01', interaction: FeatureInteraction.AUTOMATIC, callCount: 300 },
            { usageDay: '2026-09-03', interaction: FeatureInteraction.SYSTEM, callCount: 5 },
        ];

        expect(dailySeries(points, '2026-09-01', 3, [FeatureInteraction.ACTION])).toEqual([
            { name: '2026-09-01', value: 2 },
            { name: '2026-09-02', value: 0 },
            { name: '2026-09-03', value: 0 },
        ]);
        expect(dailySeries(points, '2026-09-01', 3, [FeatureInteraction.AUTOMATIC, FeatureInteraction.SYSTEM]).map((point) => point.value)).toEqual([300, 0, 5]);
    });

    describe('the feature table', () => {
        const names: Record<string, string> = { PROGRAMMING_ONLINE_EDITOR: 'Online code editor', FAQ: 'FAQs', QUIZ_LIVE: 'Live quiz', HYPERION_VARIANT_GENERATION: 'Variants' };
        const nameOf = (entry: UserFeatureUsage) => names[entry.feature] ?? entry.feature;
        const faq = feature('FAQ', 'COMMUNICATION', { noActions: true, viewCount: 20, previousUseCount: 5, lastUsedDay: '2026-09-22' });
        const quiz = feature('QUIZ_LIVE', 'QUIZ', { status: FeatureUsageStatus.UNUSED });
        const rows = (features: UserFeatureUsage[], field: FeatureSortField, ascending: boolean, extra: Partial<Parameters<typeof buildFeatureRows>[1]> = {}) =>
            buildFeatureRows(features, {
                groupByArea: false,
                sortField: field,
                ascending,
                collapsedAreas: new Set(),
                expandedFeatures: new Set(),
                comparable: true,
                sectioned: false,
                nameOf,
                ...extra,
            });

        it('should count only actions and views as use', () => {
            expect(useCountOf(editor)).toBe(60);
            expect(useCountOf(variants)).toBe(0);
        });

        it('should say how much a number changed, and nothing where there is nothing to compare', () => {
            expect(percentChange(150, 100)).toBe(50);
            expect(percentChange(25, 100)).toBe(-75);
            expect(percentChange(10, 0)).toBeUndefined();
            expect(percentChange(0, 0)).toBeUndefined();
        });

        it('should let the status chips select what became of a feature, counting automatic calls as no use', () => {
            expect(matchesStatusFilter(editor, FeatureStatusFilter.USED)).toBe(true);
            expect(matchesStatusFilter(variants, FeatureStatusFilter.USED)).toBe(false);
            expect(matchesStatusFilter(variants, FeatureStatusFilter.NOT_USED)).toBe(true);
            expect(matchesStatusFilter(quiz, FeatureStatusFilter.NOT_USED)).toBe(true);
            expect(matchesStatusFilter(editor, FeatureStatusFilter.NOT_USED)).toBe(false);
            expect(matchesStatusFilter(faq, FeatureStatusFilter.ONLY_VIEWED)).toBe(true);
            expect(matchesStatusFilter(editor, FeatureStatusFilter.ONLY_VIEWED)).toBe(false);
            expect(matchesStatusFilter(science, FeatureStatusFilter.ALL)).toBe(true);
        });

        it('should rank by use, busiest first, and by the biggest absolute move rather than the biggest percentage', () => {
            expect(sortFeatures([quiz, faq, editor], 'uses', false, nameOf).map((entry) => entry.feature)).toEqual(['PROGRAMMING_ONLINE_EDITOR', 'FAQ', 'QUIZ_LIVE']);
            // faq grew by 15 (from 5 to 20, +300 percent), the editor by 60 (from nothing)
            expect(sortFeatures([faq, editor], 'change', false, nameOf).map((entry) => entry.feature)).toEqual(['PROGRAMMING_ONLINE_EDITOR', 'FAQ']);
        });

        it('should rank by name alphabetically as the translated names read, not by the constants', () => {
            expect(sortFeatures([quiz, faq, editor], 'name', true, nameOf).map((entry) => entry.feature)).toEqual(['FAQ', 'QUIZ_LIVE', 'PROGRAMMING_ONLINE_EDITOR']);
        });

        it('should list features as one ranked list unless they are grouped', () => {
            expect(rows([quiz, editor], 'uses', false).map((row) => [row.kind, row.key])).toEqual([
                ['feature', 'PROGRAMMING_ONLINE_EDITOR'],
                ['feature', 'QUIZ_LIVE'],
            ]);
        });

        it('should group features under their area in catalogue order and count used of offered features', () => {
            const grouped = rows([variants, editor, science, quiz], 'uses', false, { groupByArea: true });

            expect(grouped.map((row) => `${row.kind}:${row.key}`)).toEqual([
                'area:PROGRAMMING',
                'feature:PROGRAMMING_ONLINE_EDITOR',
                'area:QUIZ',
                'feature:QUIZ_LIVE',
                'area:COMPETENCIES',
                'feature:SCIENCE',
                'area:AI_AUTHORING',
                'feature:HYPERION_VARIANT_GENERATION',
            ]);
            expect(grouped[0].usedFeatures).toBe(1);
            expect(grouped[0].useCount).toBe(60);
            // a feature this deployment does not offer is not counted as offered
            expect(grouped.find((row) => row.key === 'COMPETENCIES')?.availableFeatures).toBe(0);
        });

        it('should hide the features of a collapsed area but keep its heading', () => {
            const grouped = rows([editor, quiz], 'uses', false, { groupByArea: true, collapsedAreas: new Set(['PROGRAMMING']) });

            expect(grouped.map((row) => row.key)).toEqual(['PROGRAMMING', 'QUIZ', 'QUIZ_LIVE']);
            expect(grouped[0].collapsed).toBe(true);
        });

        it('should follow an opened feature with its detail row', () => {
            const opened = rows([editor, quiz], 'uses', false, { expandedFeatures: new Set(['PROGRAMMING_ONLINE_EDITOR']) });

            expect(opened.map((row) => `${row.kind}:${row.key}`)).toEqual(['feature:PROGRAMMING_ONLINE_EDITOR', 'detail:PROGRAMMING_ONLINE_EDITOR/detail', 'feature:QUIZ_LIVE']);
            expect(opened[0].expanded).toBe(true);
        });

        it('should order the endpoints of a feature by use first, then by any other traffic', () => {
            expect(sortEndpointsByUse([probe, commit, files, clone]).map((entry) => entry.featureId)).toEqual([2, 1, 3, 4]);
        });
    });
    describe('the features nobody used', () => {
        const names: Record<string, string> = {
            PROGRAMMING_ONLINE_EDITOR: 'Online code editor',
            FAQ: 'FAQs',
            QUIZ_LIVE: 'Live quiz',
            HYPERION_VARIANT_GENERATION: 'Variants',
            EXAM: 'Exams',
        };
        const nameOf = (entry: UserFeatureUsage) => names[entry.feature] ?? entry.feature;
        const stopped = feature('FAQ', 'COMMUNICATION', { status: FeatureUsageStatus.UNUSED, previousUseCount: 120 });
        const idle = feature('QUIZ_LIVE', 'QUIZ', { status: FeatureUsageStatus.UNUSED });
        const automatic = feature('HYPERION_VARIANT_GENERATION', 'AI_AUTHORING', { status: FeatureUsageStatus.ONLY_AUTOMATIC, automaticCount: 700 });

        it('should tell what became of a feature, and call nothing stopped when the period before was not recorded', () => {
            expect(notUsedReason(stopped, true)).toBe(NotUsedReason.STOPPED);
            expect(notUsedReason(stopped, false)).toBe(NotUsedReason.NOT_USED);
            // a handful of earlier uses is not a feature people relied on, which the weekly email does not report as stopped either
            expect(notUsedReason(feature('FAQ', 'COMMUNICATION', { status: FeatureUsageStatus.UNUSED, previousUseCount: 6 }), true)).toBe(NotUsedReason.NOT_USED);
            expect(notUsedReason(automatic, true)).toBe(NotUsedReason.ONLY_AUTOMATIC);
            expect(notUsedReason(idle, true)).toBe(NotUsedReason.NOT_USED);
        });

        it('should list the ones that stopped first, then those only automatic calls reached, then by name', () => {
            expect(orderNotUsed([idle, automatic, stopped], true, nameOf).map((entry) => entry.feature)).toEqual(['FAQ', 'HYPERION_VARIANT_GENERATION', 'QUIZ_LIVE']);
        });

        it('should put the used features first, then a heading, then the ones nobody used, then those not offered', () => {
            const listed = buildFeatureRows([science, idle, editor, stopped], {
                groupByArea: false,
                sortField: 'uses',
                ascending: false,
                collapsedAreas: new Set(),
                expandedFeatures: new Set(),
                comparable: true,
                sectioned: true,
                nameOf,
            });

            expect(listed.map((row) => `${row.kind}:${row.key}`)).toEqual([
                'feature:PROGRAMMING_ONLINE_EDITOR',
                'section:section/not-used',
                'feature:FAQ',
                'feature:QUIZ_LIVE',
                'feature:SCIENCE',
            ]);
            expect(listed[1].count).toBe(2);
        });

        it('should print no heading when the list holds nothing but the features nobody used', () => {
            const listed = buildFeatureRows([idle, stopped], {
                groupByArea: false,
                sortField: 'uses',
                ascending: false,
                collapsedAreas: new Set(),
                expandedFeatures: new Set(),
                comparable: true,
                sectioned: false,
                nameOf,
            });

            expect(listed.map((row) => row.kind)).toEqual(['feature', 'feature']);
        });
    });

    describe('the overview', () => {
        const growing = feature('PROGRAMMING_ONLINE_EDITOR', 'PROGRAMMING', { actionCount: 500, viewCount: 400, previousUseCount: 500 });
        const tiny = feature('FAQ', 'COMMUNICATION', { viewCount: 3, previousUseCount: 1 });
        const shrinking = feature('QUIZ_LIVE', 'QUIZ', { viewCount: 100, previousUseCount: 400 });
        const stopped = feature('EXAM', 'EXAMS', { status: FeatureUsageStatus.UNUSED, previousUseCount: 300 });
        const arrived = feature('LECTURE_VIEW', 'LECTURES', { viewCount: 50, previousUseCount: 0 });
        const steady = feature('FILE_UPLOAD', 'COMMUNICATION', { viewCount: 104, previousUseCount: 100 });

        it('should name the features that grew and fell most in absolute terms, and leave out noise', () => {
            const changes = biggestChanges([tiny, steady, shrinking, growing, arrived, stopped, science], 4);

            // 400 more beats 50 more; three against one is a 200 percent rise nobody should be told about
            expect(changes.growing.map((entry) => entry.feature)).toEqual(['PROGRAMMING_ONLINE_EDITOR', 'LECTURE_VIEW']);
            expect(changes.declining.map((entry) => entry.feature)).toEqual(['QUIZ_LIVE']);
        });

        it('should apply the percentage threshold before rounding', () => {
            const almost = feature('FILE_UPLOAD', 'COMMUNICATION', { viewCount: 219, previousUseCount: 200 });
            const enough = feature('FAQ', 'COMMUNICATION', { viewCount: 220, previousUseCount: 200 });

            // 9.5 percent displays as 10, but is below the threshold
            expect(biggestChanges([almost], 4).growing).toEqual([]);
            expect(biggestChanges([enough], 4).growing.map((entry) => entry.feature)).toEqual(['FAQ']);
        });

        it('should not call a feature that dropped to nothing declining, because it stopped', () => {
            expect(biggestChanges([stopped], 4).declining).toEqual([]);
        });

        it('should cut each list at the limit', () => {
            const many = Array.from({ length: 6 }, (_, index) => feature(`F${index}`, 'QUIZ', { viewCount: 100 + index * 10, previousUseCount: 20 }));

            expect(biggestChanges(many, 4).growing).toHaveLength(4);
        });

        it('should add up the used and offered features of every area, busiest first, and leave out areas with nothing', () => {
            const summaries = summarizeAreas([growing, shrinking, stopped, science]);

            expect(summaries.map((entry) => entry.area)).toEqual(['PROGRAMMING', 'QUIZ', 'EXAMS']);
            expect(summaries[2]).toMatchObject({ usedFeatures: 0, availableFeatures: 1, useCount: 0, previousUseCount: 300 });
            expect(summaries[0]).toMatchObject({ usedFeatures: 1, availableFeatures: 1, useCount: 900, previousUseCount: 500 });
        });
    });
});
