import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FormToggleComponent } from './form-toggle.component';

describe('FormToggleComponent', () => {
    let fixture: ComponentFixture<FormToggleComponent>;
    const button = (state: string) => fixture.nativeElement.querySelector(`[data-testid="field_feature-${state}"]`) as HTMLButtonElement;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(FormToggleComponent);
        fixture.componentRef.setInput('labelKey', 'feature.title');
        fixture.componentRef.setInput('descriptionKey', 'feature.description');
        fixture.componentRef.setInput('enabled', false);
        fixture.componentRef.setInput('toggleId', 'field_feature');
        fixture.detectChanges();
    });

    it('names the feature, says what it does and shows its state', () => {
        expect(fixture.nativeElement.querySelector('#field_feature').textContent).toContain('feature.title');
        expect(fixture.nativeElement.textContent).toContain('feature.description');
        expect(fixture.nativeElement.querySelector('[role="group"]').getAttribute('aria-label')).toBe('feature.title');
        expect(button('disable').getAttribute('aria-pressed')).toBe('true');
    });

    it('emits the other state, but nothing for the button of the current state', () => {
        const changed = vi.fn();
        fixture.componentInstance.enabledChange.subscribe(changed);

        button('disable').click();
        expect(changed).not.toHaveBeenCalled();

        button('enable').click();
        expect(changed).toHaveBeenCalledExactlyOnceWith(true);
    });
});
