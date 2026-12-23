import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

@Component({
    template: `
        <jhi-form-section titleKey="some.section" [helpKey]="helpKey()">
            <button formSectionActions>Action</button>
            <input />
        </jhi-form-section>
    `,
    imports: [FormSectionComponent],
})
class HostComponent {
    readonly helpKey = signal<string | undefined>(undefined);
}

describe('FormSectionComponent', () => {
    let fixture: ComponentFixture<HostComponent>;

    beforeEach(async () => {
        TestBed.configureTestingModule({ imports: [HostComponent], providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(HostComponent);
        await fixture.whenStable();
    });

    it('is a region named by its heading, which can receive the focus', () => {
        const section: HTMLElement = fixture.nativeElement.querySelector('section');
        const heading = section.querySelector('h3')!;
        expect(section.getAttribute('aria-labelledby')).toBe('some.section');
        expect(heading.id).toBe('some.section');
        expect(heading.textContent).toContain('some.section');
        expect(heading.tabIndex).toBe(-1);
        expect(heading.hasAttribute('tabindex')).toBe(true);
    });

    it('shows the actions in the header row and the fields below it', () => {
        const header: HTMLElement = fixture.nativeElement.querySelector('h3').parentElement;
        expect(header.querySelector('button')).not.toBeNull();
        expect(header.querySelector('input')).toBeNull();
        expect(fixture.nativeElement.querySelector('.form-section-content > input')).not.toBeNull();
    });

    it('shows a help icon only with a help text', async () => {
        expect(fixture.debugElement.query(By.directive(HelpIconComponent))).toBeNull();
        fixture.componentInstance.helpKey.set('some.help');
        await fixture.whenStable();
        expect(fixture.debugElement.query(By.directive(HelpIconComponent)).componentInstance.text()).toBe('some.help');
    });
});
