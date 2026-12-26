import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { CommandPermission, FilePermission } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { ResourceKind, ResourceRow, joinArguments, splitArguments } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPermissionDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-permission-dialog.component';

const PROBLEM = 'artemisApp.sandbox.editor.row.problem.';

/** Exposes the protected handlers the template calls. */
type Handlers = { setFileAction(action: string, granted: boolean): void; setNetworkAction(action: string, granted: boolean): void; save(): void };

describe('SandboxPermissionDialogComponent', () => {
    let fixture: ComponentFixture<SandboxPermissionDialogComponent>;
    let comp: SandboxPermissionDialogComponent;
    let handlers: Handlers;
    let saved: ResourceRow[][];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    function open(kind: ResourceKind, editing?: ResourceRow, existingKeys: string[] = []): void {
        fixture = TestBed.createComponent(SandboxPermissionDialogComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        saved = [];
        comp.saved.subscribe((rows) => saved.push(rows));
        fixture.componentRef.setInput('kind', kind);
        fixture.componentRef.setInput('editing', editing);
        fixture.componentRef.setInput('existingKeys', new Set(existingKeys));
        comp.visible.set(true);
        fixture.detectChanges();
    }

    it('adds one row per comma-separated path with the chosen actions', () => {
        open('files');
        comp.path.set('data/input.txt, logs/ ,');
        expect(comp.grantsNothing()).toBe(true);
        handlers.setFileAction('read', true);
        handlers.setFileAction('create', true);
        fixture.detectChanges();

        handlers.save();

        expect(saved).toEqual([
            [
                { path: 'data/input.txt', read: true, overwrite: false, create: true, execute: false, delete: false },
                { path: 'logs/', read: true, overwrite: false, create: true, execute: false, delete: false },
            ],
        ]);
        expect(comp.visible()).toBe(false);
        expect(comp.summaryText()).toBe('artemisApp.sandbox.editor.row.warning');
    });

    it('disables adding a path until an action is chosen and shows a hint instead of the summary', () => {
        open('files');
        comp.path.set('data/input.txt');
        fixture.detectChanges();
        const document = fixture.nativeElement.ownerDocument as Document;
        const save = document.querySelector<HTMLButtonElement>('[data-testid="sandbox-permission-save"]')!;

        expect(save.disabled).toBe(true);
        expect(document.querySelector('[data-testid="sandbox-permission-grants-nothing"]')).not.toBeNull();
        expect(document.querySelector('[data-testid="sandbox-permission-summary"]')).toBeNull();

        handlers.setFileAction('read', true);
        fixture.detectChanges();

        expect(save.disabled).toBe(false);
        expect(document.querySelector('[data-testid="sandbox-permission-grants-nothing"]')).toBeNull();
        expect(document.querySelector('[data-testid="sandbox-permission-summary"]')).not.toBeNull();
    });

    it('does not save a path that already has a row, but keeps the edited row itself', () => {
        open('files', undefined, ['data/input.txt']);
        comp.path.set('data/input.txt');
        handlers.setFileAction('read', true);
        handlers.save();
        fixture.detectChanges();

        expect(saved).toEqual([]);
        expect(comp.problem()).toBe(PROBLEM + 'duplicate');
        expect(fixture.nativeElement.ownerDocument.querySelector('[data-testid="sandbox-permission-problem"]')).not.toBeNull();

        const edited: FilePermission = { path: 'data/input.txt', read: true, overwrite: false, create: false, execute: false, delete: false };
        open('files', edited, ['data/input.txt']);
        expect(comp.path()).toBe('data/input.txt');
        expect(comp.fileActions().read).toBe(true);
        handlers.setFileAction('overwrite', true);
        handlers.save();
        expect(saved[0]).toEqual([{ ...edited, overwrite: true }]);
    });

    it('keeps the exact path and command of an edited row, also with surrounding spaces, and still refuses a blank one', () => {
        const added: FilePermission = { path: ' data/input, old.csv ', read: true, overwrite: false, create: false, execute: false, delete: false };
        open('files', added);
        handlers.setFileAction('overwrite', true);
        handlers.save();
        expect(saved[0]).toEqual([{ ...added, overwrite: true }]);

        const command: CommandPermission = { command: 'run.sh ', arguments: ['-v'] };
        open('commands', command);
        comp.argumentsText.set('-q');
        handlers.save();
        expect(saved[0]).toEqual([{ command: 'run.sh ', arguments: ['-q'] }]);

        open('files', added);
        comp.path.set('   ');
        expect(comp.problem()).toBe(PROBLEM + 'pathRequired');
    });

    it('refuses the same entry twice in one save', () => {
        open('files');
        comp.path.set('a.txt, a.txt');
        handlers.setFileAction('read', true);

        expect(comp.problem()).toBe(PROBLEM + 'duplicate');
        expect(comp.problemEntry()).toBe('a.txt');
    });

    it('names only the entries that are already listed, so the others can stay', () => {
        open('files', undefined, ['a.txt']);
        comp.path.set('a.txt, b.txt, c.txt');
        handlers.setFileAction('read', true);
        handlers.save();
        fixture.detectChanges();

        expect(comp.problem()).toBe(PROBLEM + 'duplicate');
        expect(comp.problemEntry()).toBe('a.txt');
        expect(saved).toEqual([]);
    });

    it('checks the host and the port of an endpoint', () => {
        open('network');
        comp.host.set('  ');
        expect(comp.problem()).toBe(PROBLEM + 'hostRequired');
        comp.host.set('localhost');
        comp.portText.set('80.');
        expect(comp.portText()).toBe('80.');
        expect(comp.problem()).toBe(PROBLEM + 'portRange');
        comp.portText.set('70000');
        expect(comp.problem()).toBe(PROBLEM + 'portRange');
        comp.portText.set('8080');
        handlers.setNetworkAction('open', true);

        handlers.save();

        expect(saved).toEqual([[{ host: 'localhost', port: 8080, open: true, send: false, receive: false }]]);
    });

    it('adds commands with their exact arguments, thread classes and packages', () => {
        open('commands');
        comp.command.set('python3, bash');
        comp.argumentsText.set('  run.py   --fast ');
        handlers.save();
        expect(saved[0]).toEqual([
            { command: 'python3', arguments: ['run.py', '--fast'] },
            { command: 'bash', arguments: ['run.py', '--fast'] },
        ]);

        open('threads');
        comp.threadClass.set('java.lang.Thread');
        comp.maxThreadsText.set('-1');
        expect(comp.problem()).toBe(PROBLEM + 'threadCount');
        // Like the server, a limit of zero is accepted, so an existing row with it can be edited without changing it.
        comp.maxThreadsText.set('0');
        expect(comp.problem()).toBeUndefined();
        // The server stores the count as a Java int.
        comp.maxThreadsText.set('2147483648');
        expect(comp.problem()).toBe(PROBLEM + 'threadCount');
        comp.maxThreadsText.set('2147483647');
        expect(comp.problem()).toBeUndefined();
        comp.maxThreadsText.set('4');
        handlers.save();
        expect(saved[0]).toEqual([{ threadClass: 'java.lang.Thread', maxThreads: 4 }]);

        open('packages');
        comp.packageName.set('  ');
        expect(comp.problem()).toBe(PROBLEM + 'packageName');
        comp.packageName.set('org.apache.commons.lang3');
        handlers.save();
        expect(saved[0]).toEqual([{ packageName: 'org.apache.commons.lang3' }]);
    });

    it('keeps what was entered but does not save while the editor is locked', () => {
        open('files');
        comp.path.set('data/input.txt');
        handlers.setFileAction('read', true);
        fixture.componentRef.setInput('locked', true);
        fixture.detectChanges();

        handlers.save();
        expect(saved).toEqual([]);
        expect(comp.visible()).toBe(true);
        expect(comp.path()).toBe('data/input.txt');

        fixture.componentRef.setInput('locked', false);
        handlers.save();
        expect(saved).toHaveLength(1);
    });

    it('accepts a command without arguments', () => {
        open('commands');
        comp.command.set('python3');
        comp.argumentsText.set('');

        expect(comp.problem()).toBeUndefined();
    });

    it('marks the arguments, not the command, as invalid when the arguments have an unclosed quote', () => {
        open('commands');
        comp.command.set('python3');
        comp.argumentsText.set('run.py "fast');
        expect(comp.problem()).toBe(PROBLEM + 'argumentsQuote');

        handlers.save();
        fixture.detectChanges();

        const document = fixture.nativeElement.ownerDocument as Document;
        expect(saved).toEqual([]);
        expect(document.querySelector('[data-testid="sandbox-permission-arguments"]')?.getAttribute('aria-invalid')).toBe('true');
        expect(document.querySelector('[data-testid="sandbox-permission-command"]')?.getAttribute('aria-invalid')).toBeNull();
        // The invalid field names the message that explains it, so a screen reader reads it when the field gets the focus again.
        const describedBy = document.querySelector('[data-testid="sandbox-permission-arguments"]')?.getAttribute('aria-describedby');
        expect(describedBy).toBeTruthy();
        expect(document.getElementById(describedBy!)?.getAttribute('data-testid')).toBe('sandbox-permission-problem');
        expect(document.querySelector('[data-testid="sandbox-permission-command"]')?.getAttribute('aria-describedby')).toBeNull();
    });

    it('names a missing command and thread class', () => {
        open('commands');
        comp.command.set(' , ');
        expect(comp.problem()).toBe(PROBLEM + 'commandRequired');
        comp.command.set('python3');
        expect(comp.problem()).toBeUndefined();

        open('threads');
        comp.threadClass.set(' ');
        expect(comp.problem()).toBe(PROBLEM + 'className');
        comp.maxThreadsText.set('2');
        comp.threadClass.set('java.lang.Thread');
        expect(comp.problem()).toBeUndefined();
    });

    it('splits arguments', () => {
        expect(splitArguments('')).toEqual([]);
        expect(splitArguments(' -c  "x y" "" a\\ b ')).toEqual(['-c', 'x y', '', 'a b']);
        expect(splitArguments('"open')).toBeUndefined();
        // A backslash escapes only a quote, a backslash or a space, so a pattern such as \d+ keeps its backslash.
        expect(splitArguments('\\d+ "a\\"b" a\\\\b')).toEqual(['\\d+', 'a"b', 'a\\b']);
        for (const argumentList of [['data/input file.txt'], ['', 'a"b', 'c\\d'], ['--fast'], ['\\d+', '\\']]) {
            expect(splitArguments(joinArguments(argumentList))).toEqual(argumentList);
        }
    });
});
