import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxScanDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-scan-dialog.component';

describe('SandboxScanDialogComponent', () => {
    let fixture: ComponentFixture<SandboxScanDialogComponent>;
    let comp: SandboxScanDialogComponent;
    let events: string[];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxScanDialogComponent);
        comp = fixture.componentInstance;
        events = [];
        comp.confirmed.subscribe(() => events.push('confirmed'));
        comp.cancelled.subscribe(() => events.push('cancelled'));
        comp.visible.set(true);
        fixture.detectChanges();
    });

    function root(): Document {
        // The dialog renders in an overlay outside the host element.
        return (fixture.nativeElement as HTMLElement).ownerDocument;
    }

    it('names what scanning changes and confirms it', () => {
        expect(root().body.textContent).toContain('artemisApp.sandbox.editor.scanOn.before');
        expect(root().querySelector('[data-testid="sandbox-scan-warning"]')?.textContent).toContain('artemisApp.sandbox.editor.scanOn.warningTitle');

        root().querySelector<HTMLButtonElement>('[data-testid="sandbox-scan-confirm"]')!.click();
        fixture.detectChanges();

        expect(events).toEqual(['confirmed']);
        expect(comp.visible()).toBe(false);
    });

    it('names the risk of stopping and reports a cancellation', () => {
        fixture.componentRef.setInput('scanning', false);
        fixture.detectChanges();
        expect(root().querySelector('[data-testid="sandbox-scan-warning"]')?.textContent).toContain('artemisApp.sandbox.editor.scanOff.warningTitle');

        (comp as unknown as { cancel(): void }).cancel();
        expect(events).toEqual(['cancelled']);
        expect(comp.visible()).toBe(false);

        // Closing the dialog itself, e.g. with Escape, cancels as well.
        (comp as unknown as { onVisibleChange(visible: boolean): void }).onVisibleChange(false);
        (comp as unknown as { onVisibleChange(visible: boolean): void }).onVisibleChange(true);
        expect(events).toEqual(['cancelled', 'cancelled']);
    });
});
