import { Dialog } from '@angular/cdk/dialog';
import { DOCUMENT } from '@angular/common';
import { Directive, ElementRef, Injector, afterNextRender, inject } from '@angular/core';
import { OsDetectorService } from 'app/core/navbar/global-search/services/os-detector.service';

/**
 * Lets Ctrl+S (Cmd+S on macOS) press the save button of a form. The shortcut clicks the button, so whatever blocks a click,
 * such as an invalid field or a running save, blocks the shortcut as well.
 */
@Directive({
    selector: 'button[jhiSaveShortcut]',
    host: {
        '[attr.aria-keyshortcuts]': "osDetector.isMac() ? 'Meta+S' : 'Control+S'",
        '(document:keydown)': 'onKeydown($event)',
    },
})
export class SaveShortcutDirective {
    private readonly button = inject<ElementRef<HTMLButtonElement>>(ElementRef).nativeElement;
    private readonly document = inject(DOCUMENT);
    private readonly dialog = inject(Dialog);
    private readonly injector = inject(Injector);
    protected readonly osDetector = inject(OsDetectorService);

    protected onKeydown(event: KeyboardEvent): void {
        if (event.defaultPrevented || !this.isSaveKey(event) || !this.osDetector.isActionKey(event) || event.shiftKey || event.altKey) {
            return;
        }
        // The browser would offer to save the page as a file, which nobody wants in a form.
        event.preventDefault();
        // A held key saves once, and a dialog in front of the form has its own buttons.
        if (event.repeat || this.dialog.openDialogs.length) {
            return;
        }
        // Some fields only take over their text when they lose the focus, as they do on a click.
        const focused = this.document.activeElement;
        this.button.focus({ preventScroll: true });
        if (focused instanceof HTMLElement) {
            focused.focus({ preventScroll: true });
        }
        // Right after typing, the button still shows whether the previous text could be saved.
        afterNextRender(() => this.button.click(), { injector: this.injector });
    }

    /** The S key, or its position on a keyboard whose layout has no Latin letters, such as a Russian one. */
    private isSaveKey(event: KeyboardEvent): boolean {
        const key = event.key?.toLowerCase();
        return key === 's' || (event.code === 'KeyS' && !/^[a-z]$/.test(key ?? ''));
    }
}
