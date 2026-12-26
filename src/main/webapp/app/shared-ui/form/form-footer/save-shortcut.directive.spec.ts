import { Dialog } from '@angular/cdk/dialog';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { OsDetectorService } from 'app/core/navbar/global-search/services/os-detector.service';
import { SaveShortcutDirective } from 'app/shared-ui/form/form-footer/save-shortcut.directive';

@Component({
    template: `<input [formControl]="title" /><button jhiSaveShortcut type="button" [disabled]="isBlocked()" (click)="save(title.value)">Save</button>`,
    imports: [SaveShortcutDirective, ReactiveFormsModule],
})
class TestHostComponent {
    readonly title = new FormControl('', { updateOn: 'blur' });
    readonly isBlocked = signal(false);
    readonly save = vi.fn();
}

describe('SaveShortcutDirective', () => {
    const isMac = signal(false);
    const openDialogs: unknown[] = [];
    let fixture: ComponentFixture<TestHostComponent>;
    let host: TestHostComponent;

    beforeEach(async () => {
        isMac.set(false);
        openDialogs.length = 0;
        TestBed.configureTestingModule({
            imports: [TestHostComponent],
            providers: [
                { provide: Dialog, useValue: { openDialogs } },
                { provide: OsDetectorService, useValue: { isMac, isActionKey: (event: KeyboardEvent) => (isMac() ? event.metaKey : event.ctrlKey) } },
            ],
        });
        fixture = TestBed.createComponent(TestHostComponent);
        host = fixture.componentInstance;
        document.body.appendChild(fixture.nativeElement);
        await fixture.whenStable();
    });

    afterEach(() => {
        fixture.nativeElement.remove();
    });

    const input = (): HTMLInputElement => fixture.nativeElement.querySelector('input');
    const button = (): HTMLButtonElement => fixture.nativeElement.querySelector('button');

    const press = async (init: KeyboardEventInit): Promise<KeyboardEvent> => {
        const event = new KeyboardEvent('keydown', { key: 's', bubbles: true, cancelable: true, ...init });
        (document.activeElement ?? document.body).dispatchEvent(event);
        await fixture.whenStable();
        return event;
    };

    it('saves with Ctrl+S, also with caps lock, instead of saving the page as a file', async () => {
        expect((await press({ ctrlKey: true })).defaultPrevented).toBe(true);
        expect((await press({ ctrlKey: true, key: 'S' })).defaultPrevented).toBe(true);
        expect(host.save).toHaveBeenCalledTimes(2);
        expect(button().getAttribute('aria-keyshortcuts')).toBe('Control+S');
    });

    it('saves with the same key on a keyboard without Latin letters, but not when that key is another letter', async () => {
        expect((await press({ ctrlKey: true, key: 'ы', code: 'KeyS' })).defaultPrevented).toBe(true);
        expect(host.save).toHaveBeenCalledOnce();
        // On a Dvorak keyboard, this key is Ctrl+O.
        expect((await press({ ctrlKey: true, key: 'o', code: 'KeyS' })).defaultPrevented).toBe(false);
        expect(host.save).toHaveBeenCalledOnce();
    });

    it('saves with Cmd+S on macOS and leaves Ctrl+S alone there', async () => {
        isMac.set(true);
        await fixture.whenStable();
        expect((await press({ ctrlKey: true })).defaultPrevented).toBe(false);
        expect(host.save).not.toHaveBeenCalled();

        await press({ metaKey: true });
        expect(host.save).toHaveBeenCalledOnce();
        expect(button().getAttribute('aria-keyshortcuts')).toBe('Meta+S');
    });

    it('takes over the text of the focused field before saving and returns the focus to it', async () => {
        input().focus();
        input().value = 'Sorting';
        input().dispatchEvent(new Event('input'));

        await press({ ctrlKey: true });

        expect(host.save).toHaveBeenCalledExactlyOnceWith('Sorting');
        expect(document.activeElement).toBe(input());
    });

    it('saves right after typing, before the button has been updated', async () => {
        host.isBlocked.set(true);
        await fixture.whenStable();
        host.isBlocked.set(false);

        await press({ ctrlKey: true });

        expect(host.save).toHaveBeenCalledOnce();
    });

    it('does nothing while the button is blocked', async () => {
        host.isBlocked.set(true);
        expect((await press({ ctrlKey: true })).defaultPrevented).toBe(true);
        expect(host.save).not.toHaveBeenCalled();
    });

    it.each([
        ['without the action key', {}],
        ['with Shift', { ctrlKey: true, shiftKey: true }],
        ['with Alt', { ctrlKey: true, altKey: true }],
        ['with another letter', { ctrlKey: true, key: 'a' }],
    ])('leaves the key to the browser %s', async (_description, init) => {
        expect((await press(init)).defaultPrevented).toBe(false);
        expect(host.save).not.toHaveBeenCalled();
    });

    it('saves once while the keys are held', async () => {
        await press({ ctrlKey: true });
        expect((await press({ ctrlKey: true, repeat: true })).defaultPrevented).toBe(true);
        expect(host.save).toHaveBeenCalledOnce();
    });

    it('does not save behind an open dialog', async () => {
        openDialogs.push({});
        expect((await press({ ctrlKey: true })).defaultPrevented).toBe(true);
        expect(host.save).not.toHaveBeenCalled();
    });

    it('does not save if a part of the form already handled the keys', async () => {
        input().addEventListener('keydown', (event) => event.preventDefault());
        input().focus();
        await press({ ctrlKey: true });
        expect(host.save).not.toHaveBeenCalled();
    });
});
