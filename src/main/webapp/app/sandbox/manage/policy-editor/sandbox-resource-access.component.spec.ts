import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { PolicyDocument } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { RowSource, SourcedRow, withRows } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPermissionDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-permission-dialog.component';
import { SandboxResourceAccessComponent } from 'app/sandbox/manage/policy-editor/sandbox-resource-access.component';

const READ = { read: true, overwrite: false, create: false, execute: false, delete: false };

const BASE: PolicyDocument = {
    policyPath: 'SecurityPolicy.yaml',
    files: [
        { path: 'a.txt', ...READ },
        { path: 'b.txt', ...READ },
        { path: 'c.txt', ...READ },
    ],
};

type Handlers = {
    openAdd(): void;
    openEdit(row: SourcedRow): void;
    openDelete(row: SourcedRow): void;
    onSaved(rows: unknown[]): void;
    onDeleteConfirmed(): void;
    undoDelete(row: SourcedRow): void;
};

describe('SandboxResourceAccessComponent', () => {
    let fixture: ComponentFixture<SandboxResourceAccessComponent>;
    let comp: SandboxResourceAccessComponent;
    let handlers: Handlers;
    let emitted: PolicyDocument[];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxResourceAccessComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        emitted = [];
        comp.documentChange.subscribe((document) => {
            emitted.push(document);
            fixture.componentRef.setInput('document', document);
        });
        fixture.componentRef.setInput('base', BASE);
        fixture.componentRef.setInput('document', BASE);
        fixture.detectChanges();
    });

    function rows(): HTMLElement[] {
        return Array.from(fixture.nativeElement.querySelectorAll('[data-testid="sandbox-resource-row"]'));
    }

    it('lists the rows of the active category with their source', () => {
        fixture.componentRef.setInput(
            'document',
            withRows(BASE, 'files', [
                { path: 'a.txt', ...READ, overwrite: true },
                { path: 'c.txt', ...READ },
            ]),
        );
        fixture.detectChanges();

        expect(comp.activeRows().map((row) => [row.key, row.source])).toEqual([
            ['a.txt', RowSource.CHANGED],
            ['c.txt', RowSource.COMMITTED],
            ['b.txt', RowSource.REMOVED],
        ]);
        expect(comp.kindCounts().files).toEqual({ rows: 2, changed: true });
        expect(rows()).toHaveLength(3);
        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-resource-undo"]')).not.toBeNull();
    });

    it('adds rows, replaces the edited row and keeps the order', () => {
        handlers.openAdd();
        handlers.onSaved([{ path: 'd.txt', ...READ }]);
        expect(emitted.at(-1)?.files?.map((file) => file.path)).toEqual(['a.txt', 'b.txt', 'c.txt', 'd.txt']);

        handlers.openEdit(comp.activeRows()[1]);
        handlers.onSaved([{ path: 'b2.txt', ...READ }]);
        expect(emitted.at(-1)?.files?.map((file) => file.path)).toEqual(['a.txt', 'b2.txt', 'c.txt', 'd.txt']);
    });

    it('passes the lock of the editor to an open dialog and changes nothing while locked, e.g. while the editor reloads', () => {
        handlers.openAdd();
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();
        const dialog = fixture.debugElement.query(By.directive(SandboxPermissionDialogComponent)).componentInstance as SandboxPermissionDialogComponent;
        expect(dialog.locked()).toBe(true);

        handlers.onSaved([{ path: 'd.txt', ...READ }]);
        expect(emitted).toEqual([]);
    });

    it('deletes a row after confirming and restores it at its committed position', () => {
        handlers.openDelete(comp.activeRows()[1]);
        expect(comp.confirmOpen()).toBe(true);
        expect(comp.deleteDetails().map((detail) => detail.value)).toEqual(['b.txt', 'artemisApp.sandbox.editor.resources.granted.read']);
        expect(comp.deleteWarning()).toEqual({ key: 'artemisApp.sandbox.editor.resources.delete.warning.files', params: { target: 'b.txt' } });

        handlers.onDeleteConfirmed();
        expect(emitted.at(-1)?.files?.map((file) => file.path)).toEqual(['a.txt', 'c.txt']);

        const removed = comp.activeRows().find((row) => row.source === RowSource.REMOVED)!;
        handlers.undoDelete(removed);
        expect(emitted.at(-1)?.files?.map((file) => file.path)).toEqual(['a.txt', 'b.txt', 'c.txt']);
    });

    it('switches categories and shows the empty state of a category without rows', () => {
        const button = fixture.nativeElement.querySelector('[data-testid="sandbox-resource-kind-packages"]') as HTMLButtonElement;
        expect(button.getAttribute('aria-pressed')).toBe('false');
        button.click();
        fixture.detectChanges();

        expect(comp.activeKind()).toBe('packages');
        expect(button.getAttribute('aria-pressed')).toBe('true');
        expect(rows()).toHaveLength(0);
        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-resource-empty"]')).not.toBeNull();
    });

    it('renders the rows of every category and names their fields when deleting them', () => {
        let document = withRows(BASE, 'network', [{ host: 'localhost', port: 8080, open: true, send: true, receive: false }]);
        document = withRows(document, 'commands', [{ command: 'python3', arguments: [] }]);
        document = withRows(document, 'threads', [{ threadClass: 'java.lang.Thread', maxThreads: 2 }]);
        document = withRows(document, 'packages', [{ packageName: 'org.apache.commons' }]);
        fixture.componentRef.setInput('document', document);
        const details: Record<string, string[]> = {};

        for (const kind of ['network', 'commands', 'threads', 'packages'] as const) {
            comp.activeKind.set(kind);
            fixture.detectChanges();
            expect(rows()).toHaveLength(1);
            handlers.openDelete(comp.activeRows()[0]);
            details[kind] = comp.deleteDetails().map((detail) => detail.value);
        }

        expect(details).toEqual({
            network: ['localhost', '8080', 'artemisApp.sandbox.editor.resources.granted.open, artemisApp.sandbox.editor.resources.granted.send'],
            commands: ['python3', 'artemisApp.sandbox.editor.resources.noArguments'],
            threads: ['2', 'java.lang.Thread'],
            packages: ['org.apache.commons'],
        });
    });

    it('names the row in the deletion title and in the sentence of the question in the form of each language', () => {
        const row = 'artemisApp.sandbox.editor.row.files';

        expect(comp.deleteHeader().params).toEqual({ noun: `${row}.noun` });
        expect(comp.deleteQuestion().params).toEqual({ noun: `${row}.nounInSentence` });
    });

    it('shows the columns and the granted actions of each row and knows which rows exist', () => {
        let document = withRows(BASE, 'commands', [{ command: 'bash', arguments: ['run.sh', 'two words'] }]);
        document = withRows(document, 'threads', [{ threadClass: 'java.lang.Thread', maxThreads: 1 }]);
        fixture.componentRef.setInput('document', withRows(document, 'files', [{ path: 'a.txt', ...READ, create: true }]));

        expect(comp.activeRowViews()[0].cells).toEqual(['a.txt']);
        expect(comp.activeRowViews()[0].tags.map((tag) => tag.labelKey)).toEqual([
            'artemisApp.sandbox.editor.resources.granted.read',
            'artemisApp.sandbox.editor.resources.granted.create',
        ]);
        // A deleted row can be added again, so it is no existing row.
        expect([...comp.existingKeys()]).toEqual(['a.txt']);

        comp.activeKind.set('commands');
        expect(comp.activeRowViews()[0].cells).toEqual(['bash', 'run.sh "two words"']);
        expect([...comp.existingKeys()]).toEqual(['bash run.sh "two words"']);

        comp.activeKind.set('threads');
        expect(comp.activeRowViews()[0].tags).toEqual([
            { labelKey: 'artemisApp.sandbox.editor.resources.granted.create', tooltipKey: 'artemisApp.sandbox.editor.resources.grantedHelp.threads.one', params: { count: 1 } },
        ]);
    });
});
