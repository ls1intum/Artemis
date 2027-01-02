import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';
import { DialogStubComponent } from 'src/test/javascript/spec/helpers/stubs/tutorialgroup/dialog-stub.component';
import { TutorialSessionCancelModalComponent } from './tutorial-session-cancel-modal.component';

describe('TutorialSessionCancelModalComponent', () => {
    let component: TutorialSessionCancelModalComponent;
    let fixture: ComponentFixture<TutorialSessionCancelModalComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [TutorialSessionCancelModalComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(TutorialSessionCancelModalComponent, {
                remove: { imports: [TumAetUiDialogComponent] },
                add: { imports: [DialogStubComponent] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(TutorialSessionCancelModalComponent);
        component = fixture.componentInstance;
        await fixture.whenStable();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function reasonInput(): HTMLTextAreaElement {
        return fixture.debugElement.query(By.css('[data-testid="cancel-session-reason"]')).nativeElement;
    }

    async function enterReason(reason: string) {
        reasonInput().value = reason;
        reasonInput().dispatchEvent(new Event('input'));
        await fixture.whenStable();
    }

    function click(testId: string) {
        fixture.debugElement.query(By.css(`[data-testid="${testId}"]`)).nativeElement.click();
    }

    it('should emit the session with the trimmed reason and close', async () => {
        const confirmSpy = vi.spyOn(component.confirmed, 'emit');
        component.open(7);
        await fixture.whenStable();
        expect(reasonInput().maxLength).toBe(255);

        await enterReason('  The tutor is sick ');
        click('confirm-cancel-session-button');

        expect(confirmSpy).toHaveBeenCalledExactlyOnceWith({ tutorialGroupSessionId: 7, explanation: 'The tutor is sick' });
        expect(component.isOpen()).toBe(false);
    });

    it('should emit no reason when only spaces were entered', async () => {
        const confirmSpy = vi.spyOn(component.confirmed, 'emit');
        component.open(7);
        await fixture.whenStable();

        await enterReason('   ');
        click('confirm-cancel-session-button');

        expect(confirmSpy).toHaveBeenCalledExactlyOnceWith({ tutorialGroupSessionId: 7, explanation: undefined });
    });

    it('should keep the session and start with an empty reason the next time', async () => {
        const confirmSpy = vi.spyOn(component.confirmed, 'emit');
        component.open(7);
        await fixture.whenStable();
        await enterReason('The tutor is sick');

        click('keep-session-button');

        expect(component.isOpen()).toBe(false);
        expect(confirmSpy).not.toHaveBeenCalled();
        component.open(8);
        await fixture.whenStable();
        expect(reasonInput().value).toBe('');
    });
});
