import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { FeatureUsageUsesChartComponent } from './feature-usage-uses-chart.component';

describe('FeatureUsageUsesChartComponent', () => {
    let fixture: ComponentFixture<FeatureUsageUsesChartComponent>;

    const render = (inputs: { current: number[]; previous?: number[]; from: string; days: number }) => {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    };

    const pointsOf = (element: HTMLElement, testId: string): number[][] =>
        element
            .querySelector(`[data-testid="${testId}"]`)!
            .getAttribute('points')!
            .split(' ')
            .map((point) => point.split(',').map(Number));

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageUsesChartComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(FeatureUsageUsesChartComponent);
    });

    it('should draw the period and, dashed, the one before on the same axis', () => {
        const element = render({ current: [10, 20, 40], previous: [40, 20, 10], from: '2026-12-01', days: 3 });

        const current = pointsOf(element, 'uses-chart-current');
        const previous = pointsOf(element, 'uses-chart-previous');
        expect(current).toHaveLength(3);
        // the highest value of either period is the top of the axis, so the two lines are comparable
        expect(current[2][1]).toBe(previous[0][1]);
        expect(current[0][1]).toBe(previous[2][1]);
    });

    it('should leave the previous period out when there is none to compare with', () => {
        const element = render({ current: [1, 2, 3], from: '2026-12-01', days: 3 });

        expect(element.querySelector('[data-testid="uses-chart-previous"]')).toBeNull();
        expect(element.querySelector('[data-testid="uses-chart-current"]')).not.toBeNull();
    });

    it('should end the axis on a round number above the highest value', () => {
        const element = render({ current: [0, 4300], from: '2026-12-01', days: 2 });

        const labels = Array.from(element.querySelectorAll('[aria-hidden="true"] span')).map((label) => label.textContent!.trim());
        expect(labels.slice(0, 3)).toEqual(['5,000', '2,500', '0']);
    });

    it('should draw a flat line at the bottom when nothing was used', () => {
        const element = render({ current: [0, 0, 0], from: '2026-12-01', days: 3 });

        expect(new Set(pointsOf(element, 'uses-chart-current').map((point) => point[1])).size).toBe(1);
    });

    it('should label the axis with the first day of a few slices', () => {
        const element = render({ current: Array.from({ length: 30 }, () => 1), from: '2026-12-01', days: 90 });

        const labels = Array.from(element.querySelectorAll('[data-testid="uses-chart-x-labels"] span')).map((label) => label.textContent!.trim());
        expect(labels).toHaveLength(5);
        // 30 slices of three days: the first label is the first day of the window
        expect(labels[0]).toMatch(/Dec/);
        // the first label is at the start of the line and the last at its end, so a date can be read off the point above it
        const positions = Array.from(element.querySelectorAll('[data-testid="uses-chart-x-labels"] span')).map((label) => (label as HTMLElement).style.left);
        expect(positions[0]).toBe('0%');
        expect(positions.at(-1)).toBe('100%');
    });
});
