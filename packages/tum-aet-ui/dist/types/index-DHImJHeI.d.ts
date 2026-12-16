import { t as TumAetUiButtonSeverity } from "./tumaet-ui-button.variants-CTXQbZG6.js";
import * as i0 from "@angular/core";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
/** Content and callbacks for one confirmation decision. */
interface TumAetUiConfirmationRequest {
  /** Dialog title. */
  header: string;
  /** Body text shown next to the optional icon. */
  message: string;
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
/** Coordinates confirmation requests with dialogs in the same injector scope. */
declare class TumAetUiConfirmationService {
  private readonly requests;
  request(key: string | undefined): TumAetUiConfirmationRequest | undefined;
  confirm(request: TumAetUiConfirmationRequest): void;
  close(key: string | undefined): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiConfirmationService, never>;
  static ɵprov: i0.ɵɵInjectableDeclaration<any>;
}
/** Renders requests from the nearest `TumAetUiConfirmationService` as modal decisions. */
declare class TumAetUiConfirmDialogComponent {
  private readonly confirmationService;
  /** Static key used to select this dialog's confirmation requests. */
  readonly key: import("@angular/core").InputSignal<string | undefined>;
  protected readonly messageId: string;
  protected readonly request: import("@angular/core").Signal<TumAetUiConfirmationRequest | undefined>;
  protected readonly visible: import("@angular/core").Signal<boolean>;
  protected accept(): void;
  protected reject(): void;
  protected onDialogHide(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiConfirmDialogComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiConfirmDialogComponent, "tumaet-ui-confirm-dialog", never, {
    "key": {
      "alias": "key";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiConfirmationRequest as n, TumAetUiConfirmationService as r, TumAetUiConfirmDialogComponent as t };