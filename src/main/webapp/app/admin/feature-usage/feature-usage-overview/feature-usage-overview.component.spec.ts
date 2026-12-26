import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { FeatureUsageOverviewComponent } from './feature-usage-overview.component';
import { FeatureUsageOverview, FeatureUsageStatus, UserFeatureUsage } from '../feature-usage.model';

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

describe('FeatureUsageOverviewComponent', () => {
    let fixture: ComponentFixture<FeatureUsageOverviewComponent>;

    const growing = feature('PROGRAMMING_ONLINE_EDITOR', 'PROGRAMMING', { actionCount: 500, viewCount: 400, previousUseCount: 500 });
    const shrinking = feature('QUIZ_LIVE', 'QUIZ', { viewCount: 100, previousUseCount: 400 });
    const stopped = feature('EXAMS_ONLINE', 'EXAMS', { status: FeatureUsageStatus.UNUSED, previousUseCount: 300 });
    const automatic = feature('HYPERION_VARIANT_GENERATION', 'AI_AUTHORING', { status: FeatureUsageStatus.ONLY_AUTOMATIC, automaticCount: 700 });
    const idle = (index: number) => feature(`IDLE_${index}`, 'ADMINISTRATION', { status: FeatureUsageStatus.UNUSED });

    const overview: FeatureUsageOverview = {
        days: 7,
        from: '2026-09-18',
        availableFeatures: 4,
        usedFeatures: 2,
        onlyAutomatic: 1,
        unusedFeatures: 1,
        notAvailable: 0,
        noActions: 0,
        retiredEndpoints: 0,
        actionCount: 500,
        viewCount: 500,
        automaticCount: 700,
        systemCount: 0,
        previousUseCount: 1200,
        previousUsedFeatures: 3,
        useTrend: [100, 200, 700],
        previousUseTrend: [500, 400, 300],
        recordingSince: '2026-01-15T08:00:00Z',
        features: [growing, shrinking, stopped, automatic],
        endpoints: [],
        roleDistribution: [],
    };

    const render = (report: FeatureUsageOverview = overview, comparable = true) => {
        fixture.componentRef.setInput('overview', report);
        fixture.componentRef.setInput('comparable', comparable);
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    };
    const kpi = (name: string, element: HTMLElement) => element.querySelector(`[data-testid="${name}"] [data-testid="kpi-value"]`)!.textContent!.trim();

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageOverviewComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(FeatureUsageOverviewComponent);
    });

    it('should lead with the features used, the ones not used and the uses, and count automatic calls as none of them', () => {
        const element = render();

        expect(kpi('kpi-used-features', element)).toBe('2');
        // the feature only automatic calls reached is not used, next to the one nobody called
        expect(kpi('kpi-not-used', element)).toBe('2');
        expect(kpi('kpi-calls', element)).toBe('1,000');
        // 1,000 against 1,200 uses: down a sixth
        expect(element.querySelector('[data-testid="kpi-calls"] [data-testid="change-value"]')!.textContent).toContain('17%');
    });

    it('should draw the use of both periods on one chart', () => {
        const element = render();

        expect(element.querySelector('[data-testid="uses-chart-current"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="uses-chart-previous"]')).not.toBeNull();
    });

    it('should list the areas with the features used of those offered, busiest first', () => {
        const element = render();

        const areas = Array.from(element.querySelectorAll('[data-testid^="overview-area-"]:not([data-testid="overview-area-used"]):not([data-testid="overview-area-list"])')).map(
            (entry) => entry.getAttribute('data-testid')!.slice('overview-area-'.length),
        );
        expect(areas).toEqual(['PROGRAMMING', 'QUIZ', 'EXAMS', 'AI_AUTHORING']);
        expect(element.querySelector('[data-testid="overview-area-PROGRAMMING"] [data-testid="overview-area-used"]')!.textContent!.trim()).toBe('1/1');
        expect(element.querySelector('[data-testid="overview-area-EXAMS"] [data-testid="overview-area-used"]')!.textContent!.trim()).toBe('0/1');
    });

    it('should name what grew and what fell, and list the stopped feature only among those not used', () => {
        const element = render();

        expect(element.querySelector('[data-testid="overview-growing"]')!.textContent).toContain('artemisApp.featureUsage.catalog.feature.PROGRAMMING_ONLINE_EDITOR.name');
        expect(element.querySelector('[data-testid="overview-declining"]')!.textContent).toContain('artemisApp.featureUsage.catalog.feature.QUIZ_LIVE.name');
        expect(element.querySelector('[data-testid="overview-declining"]')!.textContent).not.toContain('EXAMS_ONLINE');
        const notUsed = element.querySelector('[data-testid="overview-not-used"]')!;
        expect(notUsed.textContent).toContain('EXAMS_ONLINE');
        expect(notUsed.textContent).toContain('artemisApp.featureUsage.tag.stoppedWas');
        // stopped features come before the ones that merely have no use
        expect(Array.from(notUsed.querySelectorAll('li')).map((entry) => entry.getAttribute('data-testid'))).toEqual([
            'overview-not-used-EXAMS_ONLINE',
            'overview-not-used-HYPERION_VARIANT_GENERATION',
        ]);
    });

    it('should show five not used features and send the reader to the rest', () => {
        const many = Array.from({ length: 8 }, (_, index) => idle(index));
        const element = render({ ...overview, features: [growing, ...many] });
        let requested = 0;
        fixture.componentInstance.showNotUsed.subscribe(() => requested++);

        expect(element.querySelectorAll('[data-testid="overview-not-used"] li')).toHaveLength(5);
        (element.querySelector('[data-testid="show-more-not-used"]') as HTMLElement).click();
        (element.querySelector('[data-testid="show-not-used"]') as HTMLElement).click();

        expect(requested).toBe(2);
    });

    it('should not compare with a period that was not recorded in full', () => {
        const element = render(overview, false);

        expect(element.querySelector('[data-testid="change-value"]')).toBeNull();
        expect(element.querySelector('[data-testid="change-new"]')).toBeNull();
        expect(element.querySelector('[data-testid="overview-growing"]')).toBeNull();
        expect(element.querySelector('[data-testid="overview-declining"]')).toBeNull();
        expect(element.querySelector('[data-testid="uses-chart-previous"]')).toBeNull();
        // nothing stopped either, since there is no earlier period to have used it in
        expect(element.querySelector('[data-testid="overview-not-used"]')!.textContent).not.toContain('stoppedWas');
        expect(element.querySelector('[data-testid="report-scope"]')!.textContent).toContain('scopeWithoutComparison');
    });
});
