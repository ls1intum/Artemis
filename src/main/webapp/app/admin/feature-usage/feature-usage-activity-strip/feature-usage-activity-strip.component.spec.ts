import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { FeatureUsageActivityStripComponent } from './feature-usage-activity-strip.component';

describe('FeatureUsageActivityStripComponent', () => {
    let fixture: ComponentFixture<FeatureUsageActivityStripComponent>;

    const cells = (): HTMLElement[] => Array.from(fixture.nativeElement.querySelectorAll('span'));
    const opacities = () => cells().map((cell) => Number(cell.style.opacity));

    const render = (inputs: { values: number[]; label?: string }) => {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
    };

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [FeatureUsageActivityStripComponent] });
        fixture = TestBed.createComponent(FeatureUsageActivityStripComponent);
    });

    it('should draw one cell per slice', () => {
        render({ values: [0, 3, 0, 9, 1] });

        expect(cells()).toHaveLength(5);
    });

    it('should shade a slice by its share of the busiest one and keep a slice without use faint', () => {
        render({ values: [0, 5, 10] });

        const [empty, half, busiest] = opacities();
        expect(busiest).toBe(1);
        expect(half).toBeGreaterThan(empty);
        expect(half).toBeLessThan(busiest);
        // a single call must still be told apart from none
        expect(empty).toBeLessThan(0.2);
    });

    it('should not tell one call from none just because the busiest slice is huge', () => {
        render({ values: [1, 100000] });

        expect(opacities()[0]).toBeGreaterThanOrEqual(0.35);
    });

    it('should state what it shows for assistive technology', () => {
        render({ values: [1, 2], label: 'Use of FAQs over the period' });

        expect(fixture.nativeElement.getAttribute('role')).toBe('img');
        expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Use of FAQs over the period');
    });
});
