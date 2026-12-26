import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { FeatureUsageChangeComponent } from './feature-usage-change.component';

describe('FeatureUsageChangeComponent', () => {
    let fixture: ComponentFixture<FeatureUsageChangeComponent>;

    const render = (inputs: { current: number; previous: number; mode?: 'percent' | 'absolute'; lowerIsBetter?: boolean }) => {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [FeatureUsageChangeComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(FeatureUsageChangeComponent);
    });

    it('should show growth as a percentage in the colour of good news', () => {
        const element = render({ current: 150, previous: 100 });

        const value = element.querySelector('[data-testid="change-value"]')!;
        expect(value.textContent).toContain('50%');
        expect(value.classList).toContain('text-state-success');
    });

    it('should show a drop in the colour of bad news', () => {
        const value = render({ current: 25, previous: 100 }).querySelector('[data-testid="change-value"]')!;

        expect(value.textContent).toContain('75%');
        expect(value.classList).toContain('text-state-danger');
    });

    it('should call a feature that was not used before new instead of inventing a percentage', () => {
        const element = render({ current: 30, previous: 0 });

        expect(element.querySelector('[data-testid="change-new"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="change-value"]')).toBeNull();
    });

    it('should show a dash where nothing changed or there was nothing to compare', () => {
        expect(render({ current: 5, previous: 5 }).querySelector('[data-testid="change-none"]')).not.toBeNull();
    });

    it('should show the absolute difference of a count, and treat fewer as better when asked to', () => {
        const value = render({ current: 17, previous: 21, mode: 'absolute', lowerIsBetter: true }).querySelector('[data-testid="change-value"]')!;

        expect(value.textContent).toContain('4');
        expect(value.textContent).not.toContain('%');
        expect(value.classList).toContain('text-state-success');
    });

    it('should show nothing for a move that rounds to no change', () => {
        const element = render({ current: 1003, previous: 1000 });

        expect(element.querySelector('[data-testid="change-value"]')).toBeNull();
        expect(element.querySelector('[data-testid="change-none"]')).not.toBeNull();
    });
});
