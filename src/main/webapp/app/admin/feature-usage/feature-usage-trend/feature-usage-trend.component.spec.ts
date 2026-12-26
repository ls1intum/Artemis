import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Subject, of, throwError } from 'rxjs';

import { FeatureUsageTrendComponent } from './feature-usage-trend.component';
import { FeatureUsageService } from '../feature-usage.service';
import { FeatureInteraction, FeatureUsageTrendPoint } from '../feature-usage.model';

describe('FeatureUsageTrendComponent', () => {
    let fixture: ComponentFixture<FeatureUsageTrendComponent>;
    let service: FeatureUsageService;

    const points: FeatureUsageTrendPoint[] = [
        { usageDay: '2026-09-03', interaction: FeatureInteraction.ACTION, callCount: 2 },
        { usageDay: '2026-09-03', interaction: FeatureInteraction.AUTOMATIC, callCount: 400 },
        { usageDay: '2026-09-03', interaction: FeatureInteraction.SYSTEM, callCount: 3 },
    ];

    const element = (testId: string) => (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageTrendComponent],
            providers: [
                MockProvider(FeatureUsageService, { getFeatureTrend: () => of(points), getEndpointTrend: () => of(points) }),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        service = TestBed.inject(FeatureUsageService);
        fixture = TestBed.createComponent(FeatureUsageTrendComponent);
        fixture.componentRef.setInput('days', 3);
        fixture.componentRef.setInput('from', '2026-09-01');
    });

    it('should chart a feature as actions, views, automatic and system calls over every day of the window', async () => {
        const spy = vi.spyOn(service, 'getFeatureTrend');
        fixture.componentRef.setInput('feature', 'FAQ');
        fixture.componentRef.setInput('callerRole', 'STUDENT');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(spy).toHaveBeenCalledWith('FAQ', 3, 'STUDENT');
        expect(element('feature-trend-chart')).not.toBeNull();
        const chart = (fixture.componentInstance as unknown as { chartData: () => { labels: string[]; series: { data: number[] }[] } }).chartData();
        expect(chart.labels).toHaveLength(3);
        // system calls are not made by the page, so they get their own line rather than joining the automatic one
        expect(chart.series.map((series) => series.data.at(-1))).toEqual([2, 0, 400, 3]);
    });

    it('should chart a single endpoint when it is given an inventory row instead of a feature', async () => {
        const spy = vi.spyOn(service, 'getEndpointTrend');
        fixture.componentRef.setInput('featureId', 7);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(spy).toHaveBeenCalledWith([7], 3, undefined);
    });

    it('should spin while the answer is on its way', () => {
        vi.spyOn(service, 'getFeatureTrend').mockReturnValue(new Subject<FeatureUsageTrendPoint[]>());
        fixture.componentRef.setInput('feature', 'FAQ');
        fixture.detectChanges();

        expect(element('feature-trend-loading')).not.toBeNull();
        expect(element('feature-trend-chart')).toBeNull();
    });

    it('should say so when the trend cannot be loaded, instead of spinning forever', async () => {
        vi.spyOn(service, 'getFeatureTrend').mockReturnValue(throwError(() => new Error('boom')));
        fixture.componentRef.setInput('feature', 'FAQ');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(element('feature-trend-error')).not.toBeNull();
        expect(element('feature-trend-loading')).toBeNull();
    });
});
