import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { beforeEach, describe, expect, it } from 'vitest';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('EditorModeSwitchComponent', () => {
    let fixture: ComponentFixture<EditorModeSwitchComponent>;
    let comp: EditorModeSwitchComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [EditorModeSwitchComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(EditorModeSwitchComponent);
        comp = fixture.componentInstance;
    });

    const buttons = () => Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('button'));

    it('names both options and reports only a change', async () => {
        fixture.componentRef.setInput('simple', true);
        const changes: boolean[] = [];
        comp.simpleChange.subscribe((simple) => changes.push(simple));
        await fixture.whenStable();
        const [simple, advanced] = buttons();
        expect(simple.querySelector('.sr-only')?.textContent).toContain('artemisApp.exercise.form.mode.simpleName');
        expect(advanced.querySelector('.sr-only')?.textContent).toContain('artemisApp.exercise.form.mode.advancedName');
        expect(simple.getAttribute('aria-pressed')).toBe('true');
        simple.click();
        advanced.click();
        expect(changes).toEqual([false]);
    });

    it('names the group of the options', async () => {
        fixture.componentRef.setInput('simple', true);
        await fixture.whenStable();
        const groups = fixture.nativeElement.querySelectorAll('[role="group"]');
        expect(groups).toHaveLength(1);
        expect(groups[0].getAttribute('aria-label')).toBe('artemisApp.exercise.form.mode.label');
    });

    it('cannot be used while a reason prevents switching', async () => {
        fixture.componentRef.setInput('simple', false);
        fixture.componentRef.setInput('disabledReason', 'some.reason');
        await fixture.whenStable();
        expect(fixture.nativeElement.querySelectorAll('button:disabled')).toHaveLength(2);
        const switchElement = fixture.debugElement.query(By.directive(TumAetUiSelectButtonComponent));
        expect(switchElement.injector.get(TumAetUiTooltipDirective).content()).toContain('some.reason');
    });

    it('describes the switch with the reason, which a disabled button cannot show to keyboard users', async () => {
        fixture.componentRef.setInput('simple', false);
        await fixture.whenStable();
        const group = fixture.nativeElement.querySelector('[role="group"]') as HTMLElement;
        expect(group.hasAttribute('aria-describedby')).toBe(false);
        fixture.componentRef.setInput('disabledReason', 'some.reason');
        await fixture.whenStable();
        const description = fixture.nativeElement.querySelector(`#${group.getAttribute('aria-describedby')}`) as HTMLElement;
        expect(description.textContent).toContain('some.reason');
        expect(description.classList).toContain('sr-only');
    });
});
