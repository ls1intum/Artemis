import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

@Component({
    template: `<jhi-form-fold titleKey="some.fold" summary="Every push is built" [invalid]="invalid()"><input /></jhi-form-fold>`,
    imports: [FormFoldComponent],
})
class HostComponent {
    readonly invalid = signal(false);
}

describe('FormFoldComponent', () => {
    let fixture: ComponentFixture<HostComponent>;

    beforeEach(async () => {
        TestBed.configureTestingModule({ imports: [HostComponent], providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(HostComponent);
        await fixture.whenStable();
    });

    const trigger = (): HTMLButtonElement => fixture.nativeElement.querySelector('button');
    const setInvalid = async (invalid: boolean) => {
        fixture.componentInstance.invalid.set(invalid);
        await fixture.whenStable();
    };

    it('shows its title and summary and keeps its closed content in the page', () => {
        expect(trigger().textContent).toContain('some.fold');
        expect(trigger().textContent).toContain('Every push is built');
        expect(fixture.nativeElement.querySelector('input')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[role="heading"]').getAttribute('aria-level')).toBe('4');
    });

    it('opens when its content becomes invalid and stays open after the correction', async () => {
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        await setInvalid(true);
        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        await setInvalid(false);
        expect(trigger().getAttribute('aria-expanded')).toBe('true');
    });

    it('can be opened and closed, also while its content is invalid', async () => {
        trigger().click();
        await fixture.whenStable();
        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        await setInvalid(true);
        trigger().click();
        await fixture.whenStable();
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
    });
});
