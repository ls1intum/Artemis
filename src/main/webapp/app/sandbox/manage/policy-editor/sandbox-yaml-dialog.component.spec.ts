import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxYamlDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-yaml-dialog.component';

type Handlers = { setView(view: 'committed' | 'unsaved'): void };

describe('SandboxYamlDialogComponent', () => {
    let fixture: ComponentFixture<SandboxYamlDialogComponent>;
    let comp: SandboxYamlDialogComponent;
    let handlers: Handlers;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxYamlDialogComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        fixture.componentRef.setInput('policyPath', 'test/SecurityPolicy.yaml');
        fixture.componentRef.setInput('label', 'Security Policy');
        fixture.componentRef.setInput('commitHash', 'abc1234');
        fixture.componentRef.setInput('committedContent', 'a: 1\nb: 2\n');
        fixture.componentRef.setInput('unsavedContent', 'a: 1\nb: 3\nc: 4\n');
        comp.visible.set(true);
        fixture.detectChanges();
    });

    function root(): Document {
        // The dialog renders in an overlay outside the host element.
        return (fixture.nativeElement as HTMLElement).ownerDocument;
    }

    it('shows the unsaved and the committed version', () => {
        expect(comp.fileName()).toBe('SecurityPolicy.yaml');
        expect(root().querySelector('[data-testid="sandbox-yaml-code"]')?.textContent).toBe('a: 1\nb: 3\nc: 4\n');
        expect(root().querySelector('[data-testid="sandbox-yaml-view-committed"]')?.textContent).toContain('abc1234');

        root().querySelector<HTMLButtonElement>('[data-testid="sandbox-yaml-view-committed"]')!.click();
        fixture.detectChanges();

        expect(root().querySelector('[data-testid="sandbox-yaml-code"]')?.textContent).toBe('a: 1\nb: 2\n');
    });

    it('asks for the unsaved version when it is not rendered yet and shows that it renders', () => {
        const requested = vi.fn();
        comp.unsavedRequested.subscribe(requested);
        fixture.componentRef.setInput('unsavedContent', undefined);

        handlers.setView('unsaved');
        fixture.detectChanges();

        expect(requested).toHaveBeenCalledOnce();
        expect(root().querySelector('[data-testid="sandbox-yaml-code"]')).toBeNull();
        expect(root().querySelector('[data-testid="sandbox-yaml-rendering"]')).not.toBeNull();

        fixture.componentRef.setInput('unsavedFailed', true);
        fixture.detectChanges();
        expect(root().querySelector('[data-testid="sandbox-yaml-render-failed"]')).not.toBeNull();
    });

    it('offers no committed version of a new policy', () => {
        fixture.componentRef.setInput('committedContent', undefined);
        fixture.detectChanges();

        expect(comp.viewOptions()[0].disabled).toBe(true);
        expect(root().querySelector<HTMLButtonElement>('[data-testid="sandbox-yaml-view-committed"]')?.disabled).toBe(true);

        handlers.setView('committed');
        fixture.detectChanges();
        expect(root().querySelector('[data-testid="sandbox-yaml-code"]')).toBeNull();
    });

    it('opens on the unsaved version again', () => {
        handlers.setView('committed');
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();

        expect(comp.view()).toBe('unsaved');
    });
});
