import { Component, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

export interface CancelTutorialGroupSessionData {
    tutorialGroupSessionId: number;
    /** Why the session does not take place, absent if the user gave no reason. */
    explanation?: string;
}

/** Asks for confirmation and an optional reason before an upcoming session is cancelled, because the registered students are notified. */
@Component({
    selector: 'jhi-tutorial-session-cancel-modal',
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiDialogComponent, TumAetUiFormFieldComponent, TumAetUiInputDirective, TranslateDirective, ArtemisTranslatePipe],
    templateUrl: './tutorial-session-cancel-modal.component.html',
})
export class TutorialSessionCancelModalComponent {
    // The column of the explanation holds 255 characters
    protected readonly REASON_MAX_LENGTH = 255;

    private readonly sessionId = signal<number | undefined>(undefined);

    readonly isOpen = signal(false);
    readonly reason = signal('');
    readonly onConfirm = output<CancelTutorialGroupSessionData>();

    open(sessionId: number) {
        this.sessionId.set(sessionId);
        this.reason.set('');
        this.isOpen.set(true);
    }

    confirm() {
        const tutorialGroupSessionId = this.sessionId();
        if (tutorialGroupSessionId === undefined) return;
        this.isOpen.set(false);
        this.onConfirm.emit({ tutorialGroupSessionId, explanation: this.reason().trim() || undefined });
    }
}
