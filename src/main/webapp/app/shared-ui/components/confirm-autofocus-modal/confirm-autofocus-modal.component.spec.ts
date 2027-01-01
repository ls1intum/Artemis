import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ConfirmAutofocusModalComponent } from './confirm-autofocus-modal.component';

describe('ConfirmAutofocusModalComponent', () => {
    it('focuses the native confirmation button when the dialog opens', async () => {
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TumAetUiDialogRef, useValue: { close: vi.fn() } },
                { provide: TumAetUiDialogConfig, useValue: { data: { text: 'Restore the repository?' } } },
            ],
        });
        const fixture = TestBed.createComponent(ConfirmAutofocusModalComponent);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(document.activeElement).toBe(fixture.nativeElement.querySelector('[data-testid="confirm-modal-confirm-button"]'));
    });
});
