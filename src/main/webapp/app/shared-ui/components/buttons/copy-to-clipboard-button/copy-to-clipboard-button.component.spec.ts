import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockPipe, MockProvider } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { Clipboard, ClipboardModule } from '@angular/cdk/clipboard';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';

describe('CopyToClipboardButtonComponent', () => {
    let component: CopyToClipboardButtonComponent;
    let fixture: ComponentFixture<CopyToClipboardButtonComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ClipboardModule, CopyToClipboardButtonComponent, MockPipe(ArtemisTranslatePipe)],
            providers: [MockProvider(TranslateService)],
        }).compileComponents();

        fixture = TestBed.createComponent(CopyToClipboardButtonComponent);
        component = fixture.componentInstance;

        fixture.componentRef.setInput('copyText', 'text');
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(component).toBeTruthy();
    });

    it('should not be hidden with text', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        expect(copyButton).toBeTruthy();
    });

    it('should be hidden if text is empty', async () => {
        fixture.componentRef.setInput('copyText', '');
        fixture.detectChanges();
        await fixture.whenStable();

        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        expect(copyButton).toBeNull();
    });

    it('should show it was copied on click', async () => {
        vi.useFakeTimers();
        vi.spyOn(TestBed.inject(Clipboard), 'copy').mockReturnValue(true);
        fixture.detectChanges();
        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        copyButton.click();

        expect(component.wasCopied()).toBeTruthy();
        vi.advanceTimersByTime(3000);
        fixture.detectChanges();
        expect(component.wasCopied()).toBeFalsy();
        vi.useRealTimers();
    });

    it('should not show it was copied if the browser refuses the copy', () => {
        const copySpy = vi.spyOn(TestBed.inject(Clipboard), 'copy').mockReturnValue(false);
        fixture.detectChanges();
        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        copyButton.click();

        expect(copySpy).toHaveBeenCalledWith('text');
        expect(component.wasCopied()).toBeFalsy();
    });

    it('should clear the copied state when a later copy is refused', () => {
        const copySpy = vi.spyOn(TestBed.inject(Clipboard), 'copy').mockReturnValue(true);
        fixture.detectChanges();
        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        copyButton.click();
        expect(component.wasCopied()).toBeTruthy();

        copySpy.mockReturnValue(false);
        copyButton.click();

        expect(component.wasCopied()).toBeFalsy();
    });

    it('should keep the copied state for the full time after a repeated copy', () => {
        vi.useFakeTimers();
        vi.spyOn(TestBed.inject(Clipboard), 'copy').mockReturnValue(true);
        fixture.detectChanges();
        const copyButton = fixture.debugElement.nativeElement.querySelector('#copyButton');
        copyButton.click();
        vi.advanceTimersByTime(1500);
        copyButton.click();

        vi.advanceTimersByTime(1500);
        expect(component.wasCopied()).toBeTruthy();
        vi.advanceTimersByTime(600);
        expect(component.wasCopied()).toBeFalsy();
        vi.useRealTimers();
    });
});
