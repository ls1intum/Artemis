import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { CommandPermission, FilePermission } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { ResourceKind, ResourceRow, joinArguments, splitArguments } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPermissionDialogComponent, splitList } from 'app/sandbox/manage/policy-editor/sandbox-permission-dialog.component';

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
        open('files');
        comp.path.set('" data/input.csv "');
        handlers.setFileAction('read', true);
        handlers.save();
        const added = saved[0][0] as FilePermission;
        expect(added.path).toBe(' data/input.csv ');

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
        comp.host.set('local host');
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
        comp.packageName.set('org apache');
        expect(comp.problem()).toBe(PROBLEM + 'packageName');
        comp.packageName.set('org.apache.commons.lang3');
        handlers.save();
        expect(saved[0]).toEqual([{ packageName: 'org.apache.commons.lang3' }]);

        // Java identifiers are not limited to ASCII, and the server accepts such names as well.
        open('packages');
        comp.packageName.set('de.example.über');
        expect(comp.problem()).toBeUndefined();
        comp.packageName.set('de.1example');
        expect(comp.problem()).toBe(PROBLEM + 'packageName');
        // Like the server, * permits importing every package.
        comp.packageName.set(' * ');
        expect(comp.problem()).toBeUndefined();
        handlers.save();
        expect(saved.at(-1)).toEqual([{ packageName: '*' }]);
        open('threads');
        comp.threadClass.set('de.example.ArbeiterÄ');
        comp.maxThreadsText.set('2');
        expect(comp.problem()).toBeUndefined();
    });

    it.each(['org.class', 'class.example'])('refuses the package %s, whose part is a reserved word, like the server', (packageName) => {
        open('packages');
        comp.packageName.set(packageName);
        expect(comp.problem()).toBe(PROBLEM + 'packageName');
    });

    it('refuses a reserved word or a restricted type name as a thread class, but keeps a package named like a restricted type', () => {
        open('threads');
        comp.maxThreadsText.set('2');
        comp.threadClass.set('org.record');
        expect(comp.problem()).toBe(PROBLEM + 'className');
        comp.threadClass.set('org.class.Worker');
        expect(comp.problem()).toBe(PROBLEM + 'className');
        comp.threadClass.set('org.record.Worker');
        expect(comp.problem()).toBeUndefined();
        comp.threadClass.set('<implicit-thread-op:parallelStream>');
        expect(comp.problem()).toBeUndefined();

        open('packages');
        comp.packageName.set('org.record');
        expect(comp.problem()).toBeUndefined();
    });

    it.each(['../data.txt', 'data/../secret.txt', 'data\\..'])('refuses the path %s, which leads out of its directory, like the server', (path) => {
        open('files');
        comp.path.set(path);
        handlers.setFileAction('read', true);
        expect(comp.problem()).toBe(PROBLEM + 'pathParent');
    });

    it('accepts a path whose name only contains two dots', () => {
        open('files');
        comp.path.set('data/notes..txt');
        handlers.setFileAction('read', true);
        expect(comp.problem()).toBeUndefined();
    });

    it.each(['bad/host', 'exa mple', '-example.org', '256.1.1.1'])('refuses the host %s, which the server does not accept', (host) => {
        open('network');
        comp.host.set(host);
        comp.portText.set('80');
        expect(comp.problem()).toBe(PROBLEM + (host.includes(' ') ? 'hostRequired' : 'hostFormat'));
    });

    it.each(['*', 'localhost', 'example.org', '192.168.0.1', '::1', '2001:db8::1', 'fe80::1:2', '::ffff:10.0.0.1'])('accepts the host %s', (host) => {
        open('network');
        comp.host.set(host);
        comp.portText.set('80');
        handlers.setNetworkAction('open', true);
        expect(comp.problem()).toBeUndefined();
    });

    it.each(['data/*.csv', '${TYPO}/report.txt', '${PROJECT_ROOT'])('refuses the path %s, whose pattern Ares does not accept', (path) => {
        open('files');
        comp.path.set(path);
        handlers.setFileAction('read', true);
        expect(comp.problem()).toBe(PROBLEM + 'pathPattern');
    });

    it.each(['*', '${PROJECT_ROOT}/report.txt', '${java.io.tmpdir}/out', '"data/.. "'])('accepts the path %s', (path) => {
        open('files');
        comp.path.set(path);
        handlers.setFileAction('read', true);
        expect(comp.problem()).toBeUndefined();
    });

    it('refuses an entry longer than Ares reads, and accepts one of exactly that length', () => {
        open('files');
        handlers.setFileAction('read', true);
        comp.path.set('a'.repeat(1025));
        expect(comp.problem()).toBe(PROBLEM + 'tooLong');
        comp.path.set('a'.repeat(1024));
        expect(comp.problem()).toBeUndefined();

        open('packages');
        comp.packageName.set('a'.repeat(1025));
        expect(comp.problem()).toBe(PROBLEM + 'tooLong');

        open('threads');
        comp.maxThreadsText.set('2');
        comp.threadClass.set('a'.repeat(1025));
        expect(comp.problem()).toBe(PROBLEM + 'tooLong');
    });

    it('keeps a quoted path with a comma as one path, so the row grants exactly that file', () => {
        open('files');
        comp.path.set('"data/a,b.csv", src/');
        handlers.setFileAction('read', true);

        handlers.save();

        expect(saved[0].map((row) => (row as FilePermission).path)).toEqual(['data/a,b.csv', 'src/']);
    });

    it('names an unclosed double quote of a list instead of guessing its entries', () => {
        open('commands');
        comp.command.set('"run,me.sh');

        expect(comp.problem()).toBe(PROBLEM + 'listQuote');
        handlers.save();
        expect(saved).toEqual([]);
    });

    it.each(['""', '" "', 'run.py ""'])('refuses the blank argument in %s on the arguments field, like the server', (argumentsText) => {
        open('commands');
        comp.command.set('python3');
        comp.argumentsText.set(argumentsText);

        expect(comp.problem()).toBe(PROBLEM + 'argumentBlank');
        handlers.save();
        fixture.detectChanges();
        expect(saved).toEqual([]);
        expect(comp.problemField()).toBe('arguments');
    });

    it('judges a blank path and command like Java isBlank on the server, and keeps their values', () => {
        open('files');
        // U+001F counts as whitespace in Java, but trim() keeps it.
        comp.path.set('"\u001F"');
        expect(comp.problem()).toBe(PROBLEM + 'pathRequired');
        // A non-breaking space is no whitespace in Java, so the server accepts it as a path.
        comp.path.set('"\u00A0"');
        expect(comp.problem()).not.toBe(PROBLEM + 'pathRequired');

        open('commands');
        comp.command.set('"\u001F"');
        expect(comp.problem()).toBe(PROBLEM + 'commandRequired');
        comp.command.set('"\u00A0"');
        expect(comp.problem()).toBeUndefined();
    });

    it('judges a blank argument like Java isBlank on the server', () => {
        open('commands');
        comp.command.set('python3');
        // U+001F counts as whitespace in Java, but trim() keeps it.
        comp.argumentsText.set('"\u001F"');
        expect(comp.problem()).toBe(PROBLEM + 'argumentBlank');
        // A non-breaking space is no whitespace in Java, so the server accepts it.
        comp.argumentsText.set('"\u00A0"');
        expect(comp.problem()).toBeUndefined();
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

    it('refuses a line break or a NUL character in a path, a command or an argument', () => {
        open('files');
        comp.path.set('data/a\nb.txt');
        handlers.setFileAction('read', true);
        expect(comp.problem()).toBe(PROBLEM + 'pathCharacters');
        // A comma in quotes or spaces around a name stay valid.
        comp.path.set('" data/a,b.txt "');
        expect(comp.problem()).toBeUndefined();

        open('commands');
        comp.command.set('python3');
        comp.argumentsText.set('"a\0b"');
        expect(comp.problem()).toBe(PROBLEM + 'commandCharacters');
        handlers.save();
        expect(comp.problemField()).toBe('arguments');
        expect(saved).toEqual([]);
    });

    it('names a missing command and an invalid thread class', () => {
        open('commands');
        comp.command.set(' , ');
        expect(comp.problem()).toBe(PROBLEM + 'commandRequired');
        comp.command.set('python3');
        expect(comp.problem()).toBeUndefined();

        open('threads');
        comp.threadClass.set('not a class');
        expect(comp.problem()).toBe(PROBLEM + 'className');
        comp.maxThreadsText.set('2');
        comp.threadClass.set('java.lang.Thread');
        expect(comp.problem()).toBeUndefined();
    });

    it('keeps the spaces inside an entry and joins quoted and unquoted text', () => {
        expect(splitList('a  b, c')).toEqual(['a  b', 'c']);
        expect(splitList('pre "quoted" post')).toEqual(['pre quoted post']);
        expect(splitList('"a" , "" , b')).toEqual(['a', 'b']);
        expect(splitList('""""')).toEqual(['"']);
        expect(splitList('')).toEqual([]);
    });

    it('splits lists and arguments', () => {
        expect(splitList(' a , ,b ')).toEqual(['a', 'b']);
        expect(splitList(' "a,b.csv" , " c " ,d e, "x""y"')).toEqual(['a,b.csv', ' c ', 'd e', 'x"y']);
        expect(splitList('"open')).toBeUndefined();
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
