import { Component, input, model, output } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { faTrashCan } from '@fortawesome/free-regular-svg-icons/faTrashCan';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/** A translation key with its parameters. */
export interface SandboxTranslatable {
    key: string;
    params?: Record<string, string | number>;
}

/** One line of the details of the item a destructive action affects, e.g. the path of a row. */
export interface SandboxConfirmDetail {
    labelKey: string;
    value: string;
}

/**
 * Asks before a destructive action of the Advanced view: deleting a permission or a policy, removing a test case or a test class, or discarding the unsaved
 * changes. It names what is affected, warns what changes for student code, and states that nothing reaches the repository until the next commit.
 */
@Component({
    selector: 'jhi-sandbox-confirm-dialog',
    templateUrl: './sandbox-confirm-dialog.component.html',
    styleUrl: './sandbox-policy-editor.scss',
    imports: [TumAetUiDialogComponent, TumAetUiButtonDirective, TumAetUiMessageComponent, FaIconComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class SandboxConfirmDialogComponent {
    protected readonly faTrashCan = faTrashCan;
    protected readonly faTriangleExclamation = faTriangleExclamation;

    readonly visible = model(false);
    readonly header = input.required<SandboxTranslatable>();
    readonly question = input.required<SandboxTranslatable>();
    readonly details = input<SandboxConfirmDetail[]>([]);
    /** The affected entry, shown boxed, e.g. a test case. */
    readonly entry = input<string | undefined>(undefined);
    readonly warning = input<SandboxTranslatable | undefined>(undefined);
    readonly note = input<SandboxTranslatable | undefined>(undefined);
    readonly confirmLabel = input.required<string>();

    readonly confirmed = output<void>();

    protected confirm(): void {
        this.visible.set(false);
        this.confirmed.emit();
    }
}
