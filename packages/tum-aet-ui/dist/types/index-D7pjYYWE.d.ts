import * as i0 from "@angular/core";
import { InputSignalWithTransform, OnDestroy, TemplateRef, Type } from "@angular/core";
import { DialogRole } from "@angular/cdk/dialog";
import { Observable } from "rxjs";
type TumAetUiDialogSize = 'small' | 'medium' | 'large' | 'full';
/** Controlled modal dialog built on Angular CDK Dialog. */
declare class TumAetUiDialogComponent implements OnDestroy {
  private readonly dialog;
  private readonly overlay;
  private readonly viewContainerRef;
  /** Controlled open state; dismissal writes `false`. */
  readonly visible: import("@angular/core").ModelSignal<boolean>;
  /** Visible title and default accessible name. */
  readonly header: import("@angular/core").InputSignal<string | undefined>;
  /** Hides the header; an `ariaLabel` is then required. */
  readonly showHeader: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Shows the close button without changing Escape or backdrop behavior. */
  readonly closable: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Allows Escape to close the dialog. */
  readonly closeOnEscape: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Allows a backdrop click to close the dialog. */
  readonly dismissableMask: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Responsive dialog dimensions. Omit for content-sized dialogs. */
  readonly size: import("@angular/core").InputSignal<TumAetUiDialogSize | undefined>;
  /** Body spacing only; `none` supports edge-to-edge illustrations or media. Header and footer keep their spacing. */
  readonly contentPadding: import("@angular/core").InputSignal<"default" | "none">;
  /** Accessible name used when no visible header or header template is present. */
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly closeButtonAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly role: import("@angular/core").InputSignal<DialogRole>;
  readonly ariaDescribedBy: import("@angular/core").InputSignal<string | undefined>;
  /** Initial focus target. Dialog focus keeps long content at its starting scroll position. */
  readonly autoFocus: import("@angular/core").InputSignal<"dialog" | "first-tabbable">;
  readonly shown: import("@angular/core").OutputEmitterRef<void>;
  readonly hidden: import("@angular/core").OutputEmitterRef<void>;
  private readonly panel;
  protected readonly headerTemplate: import("@angular/core").Signal<TemplateRef<any> | undefined>;
  protected readonly footerTemplate: import("@angular/core").Signal<TemplateRef<any> | undefined>;
  protected readonly titleId: string;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly labelledBy: import("@angular/core").Signal<string | undefined>;
  protected readonly sizeClasses: import("@angular/core").Signal<string>;
  private dialogRef?;
  private readonly visibilitySync;
  close(): void;
  private open;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiDialogComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiDialogComponent, "tumaet-ui-dialog", never, {
    "visible": {
      "alias": "visible";
      "required": false;
      "isSignal": true;
    };
    "header": {
      "alias": "header";
      "required": false;
      "isSignal": true;
    };
    "showHeader": {
      "alias": "showHeader";
      "required": false;
      "isSignal": true;
    };
    "closable": {
      "alias": "closable";
      "required": false;
      "isSignal": true;
    };
    "closeOnEscape": {
      "alias": "closeOnEscape";
      "required": false;
      "isSignal": true;
    };
    "dismissableMask": {
      "alias": "dismissableMask";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "contentPadding": {
      "alias": "contentPadding";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "closeButtonAriaLabel": {
      "alias": "closeButtonAriaLabel";
      "required": false;
      "isSignal": true;
    };
    "role": {
      "alias": "role";
      "required": false;
      "isSignal": true;
    };
    "ariaDescribedBy": {
      "alias": "ariaDescribedBy";
      "required": false;
      "isSignal": true;
    };
    "autoFocus": {
      "alias": "autoFocus";
      "required": false;
      "isSignal": true;
    };
  }, {
    "visible": "visibleChange";
    "shown": "shown";
    "hidden": "hidden";
  }, ["headerTemplate", "footerTemplate"], ["*"], true, never>;
}
/** Values writable to the signal inputs of one dialog content component. */
type TumAetUiDialogInputs<T> = { [K in keyof T as T[K] extends InputSignalWithTransform<infer _Read, infer _Write> ? K : never]?: T[K] extends InputSignalWithTransform<infer _Read, infer Write> ? Write : never; };
/** Options for a programmatically created, modal TUM AET UI dialog. */
interface TumAetUiDialogOptions<D = Record<string, unknown>, T = unknown> {
  header?: string;
  ariaLabel?: string;
  size?: TumAetUiDialogSize;
  showHeader?: boolean;
  closable?: boolean;
  closeOnEscape?: boolean;
  dismissableMask?: boolean;
  autoFocus?: 'dialog' | 'first-tabbable';
  /** `none` removes the content inset for content that lays out its own edges, such as a full-bleed canvas. */
  contentPadding?: 'default' | 'none';
  inputValues?: TumAetUiDialogInputs<T>;
  data?: D;
  templates?: {
    header?: Type<unknown>;
    footer?: Type<unknown>;
  };
}
/** Per-dialog data available to dynamically created content, header and footer components. */
declare class TumAetUiDialogConfig<D = Record<string, unknown>, T = unknown> {
  readonly options: TumAetUiDialogOptions<D, T>;
  constructor(options: TumAetUiDialogOptions<D, T>);
  get data(): D | undefined;
  get header(): string | undefined;
}
/** Handle shared by the opener and the content of one programmatic dialog. */
declare class TumAetUiDialogRef<R = unknown, T = unknown> {
  private readonly dispose;
  private readonly updateInputs;
  private readonly closeEvents;
  private readonly dismissEvents;
  readonly onClose: Observable<R | undefined>;
  readonly closed: Observable<R | undefined>;
  readonly dismissed: Observable<unknown>;
  readonly result: Promise<R | undefined>;
  componentInstance: T;
  private resolveResult;
  private rejectResult;
  private settled;
  constructor(dispose: () => void, updateInputs: (values: TumAetUiDialogInputs<T>) => void);
  /** Set an Angular input, including signal inputs, on the dialog's content component. */
  setInputs(values: TumAetUiDialogInputs<T>): void;
  close(value?: R): void;
  dismiss(reason?: unknown): void;
  private finish;
}
/** Opens component content with the same accessible modal shell as `tumaet-ui-dialog`. */
declare class TumAetUiDialogService implements OnDestroy {
  private readonly applicationRef;
  private readonly environmentInjector;
  private readonly injector;
  private readonly document;
  private readonly openDialogs;
  open<T, R = unknown, D = Record<string, unknown>>(component: Type<T>, options?: TumAetUiDialogOptions<D, T>): TumAetUiDialogRef<R, T>;
  private applyInputs;
  hasOpenDialogs(): boolean;
  closeAll(): void;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiDialogService, never>;
  static ɵprov: i0.ɵɵInjectableDeclaration<any>;
}
export { TumAetUiDialogRef as a, TumAetUiDialogOptions as i, TumAetUiDialogConfig as n, TumAetUiDialogComponent as o, TumAetUiDialogInputs as r, TumAetUiDialogSize as s, TumAetUiDialogService as t };