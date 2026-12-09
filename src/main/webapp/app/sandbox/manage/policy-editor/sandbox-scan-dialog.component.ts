import { Component, input, model, output } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faMagnifyingGlass } from '@fortawesome/free-solid-svg-icons/faMagnifyingGlass';
import { faShieldHalved } from '@fortawesome/free-solid-svg-icons/faShieldHalved';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/**
 * Asks before the libraries students use are scanned or no longer scanned. It names what changes for the tests: scanning makes every test case run much
 * slower, and stopping it lets an access through a library go unnoticed. Confirming saves the change at once in one commit.
 */
@Component({
    selector: 'jhi-sandbox-scan-dialog',
    templateUrl: './sandbox-scan-dialog.component.html',
    styleUrl: './sandbox-policy-editor.scss',
    imports: [TumAetUiDialogComponent, TumAetUiButtonDirective, TumAetUiMessageComponent, FaIconComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxScanDialogComponent {
    protected readonly faMagnifyingGlass = faMagnifyingGlass;
    protected readonly faShieldHalved = faShieldHalved;
    protected readonly faTriangleExclamation = faTriangleExclamation;

    readonly visible = model(false);
    /** Whether the dialog asks to start scanning; otherwise it asks to stop. */
    readonly scanning = input(true);

    readonly confirmed = output<void>();
    /** Emits when the dialog closes without a confirmation. */
    readonly cancelled = output<void>();

    protected confirm(): void {
        this.visible.set(false);
        this.confirmed.emit();
    }

    protected cancel(): void {
        this.visible.set(false);
        this.cancelled.emit();
    }

    /** The dialog closes itself, e.g. through its close button or Escape, only without a confirmation. */
    protected onVisibleChange(visible: boolean): void {
        if (!visible) {
            this.cancelled.emit();
        }
    }
}
