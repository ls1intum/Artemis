import { Injectable, TemplateRef, signal } from '@angular/core';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { TumAetUiButtonSeverity } from '../button/tumaet-ui-button.variants';

/** Content and callbacks for one confirmation decision. */
export interface TumAetUiConfirmationRequest {
    /** Dialog title. */
    header: string;
    /** Body text shown next to the optional icon; it is also the dialog's accessible description. */
    message: string;
    /** Optional structured content, such as lists or code, shown below the message. */
    details?: TemplateRef<unknown>;
    /** Invoked when the user confirms. */
    accept: () => void;
    /** Invoked when the user cancels or dismisses the dialog. */
    reject?: () => void;
    /** Localized confirm-button label. */
    acceptLabel: string;
    /** Localized cancel-button label. */
    rejectLabel: string;
    /** Confirm button severity (default `'primary'`). */
    acceptSeverity?: TumAetUiButtonSeverity;
    /** Cancel button severity (default `'secondary'`). */
    rejectSeverity?: TumAetUiButtonSeverity;
    /** Optional leading icon shown before the message. */
    icon?: IconProp;
    /** Routes the request to a dialog with the same key. */
    key?: string;
}

/**
 * Coordinates confirmation requests with the `tumaet-ui-confirm-dialog` elements in the same injector scope. It is not
 * provided in root, so provide it where the dialog is rendered.
 */
@Injectable()
export class TumAetUiConfirmationService {
    private readonly requests = signal<ReadonlyMap<string | undefined, TumAetUiConfirmationRequest>>(new Map());

    request(key: string | undefined): TumAetUiConfirmationRequest | undefined {
        return this.requests().get(key);
    }

    /** Shows the request in the dialog with the same `key`. An open request with that key is replaced without calling its `reject`. */
    confirm(request: TumAetUiConfirmationRequest): void {
        const next = new Map(this.requests());
        next.set(request.key, request);
        this.requests.set(next);
    }

    close(key: string | undefined): void {
        const next = new Map(this.requests());
        next.delete(key);
        this.requests.set(next);
    }
}
