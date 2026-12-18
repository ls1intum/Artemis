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

    it('shows the unsaved version with its changed lines, and the committed version', () => {
        expect(comp.fileName()).toBe('SecurityPolicy.yaml');
        expect(comp.lines().map((line) => [line.text, line.highlighted])).toEqual([
            ['a: 1', false],
            ['b: 3', true],
            ['c: 4', true],
        ]);
        expect(comp.changedLines()).toBe(2);
        expect(root().querySelector('[data-testid="sandbox-yaml-changed-lines"]')?.textContent).toContain('artemisApp.sandbox.editor.yaml.unsavedLines');
        expect(root().querySelector('[data-testid="sandbox-yaml-view-committed"]')?.textContent).toContain('abc1234');

        root().querySelector<HTMLButtonElement>('[data-testid="sandbox-yaml-view-committed"]')!.click();
        fixture.detectChanges();

        expect(comp.lines().map((line) => line.text)).toEqual(['a: 1', 'b: 2']);
        expect(comp.changedLines()).toBe(0);
        expect(root().querySelector('[data-testid="sandbox-yaml-changed-lines"]')).toBeNull();
    });

    it('colours the key of a line, also of a list entry, and leaves comments and plain values as they are', () => {
        fixture.componentRef.setInput('unsavedContent', '# comment: kept\nregardingThreadCreations:\n  - createTheFollowingNumberOfThreads: 1\n  - "test.ClassTest"\n');
        fixture.detectChanges();

        expect(comp.lines().map((line) => [line.lead, line.key, line.rest])).toEqual([
            ['# comment: kept', '', ''],
            ['', 'regardingThreadCreations', ':'],
            ['  - ', 'createTheFollowingNumberOfThreads', ': 1'],
            ['  - "test.ClassTest"', '', ''],
        ]);
        const rows = root().querySelectorAll('[data-testid="sandbox-yaml-line"]');
        expect(rows[2].textContent).toBe('3  - createTheFollowingNumberOfThreads: 1');
    });

    it('asks for the unsaved version when it is not rendered yet and shows that it renders', () => {
        const requested = vi.fn();
        comp.unsavedRequested.subscribe(requested);
        fixture.componentRef.setInput('unsavedContent', undefined);

        handlers.setView('unsaved');
        fixture.detectChanges();

        expect(requested).toHaveBeenCalledOnce();
        expect(comp.lines()).toEqual([]);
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
        // Every line of a new policy is unsaved.
        expect(comp.changedLines()).toBe(3);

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
