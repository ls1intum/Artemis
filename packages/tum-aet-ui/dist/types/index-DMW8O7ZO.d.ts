import * as i0 from "@angular/core";
import { TemplateRef } from "@angular/core";
/**
 * Two persistent panels separated by a keyboard and pointer operated separator.
 * Sizes and minimums are percentages of the available space excluding the gutter.
 * Arrow keys adjust by two percentage points (ten with Shift); Home/End reach the limits.
 */
declare class TumAetUiSplitterComponent {
  private readonly element;
  private readonly document;
  private readonly destroyRef;
  private readonly renderer;
  private readonly translator;
  readonly layout: import("@angular/core").InputSignal<"horizontal" | "vertical">;
  /** Initial nonnegative relative weights, normalized to 100; user resizes are retained until these inputs change. */
  readonly panelSizes: import("@angular/core").InputSignal<readonly number[]>;
  /** Impossible minimums whose sum exceeds 100 are proportionally normalized. */
  readonly minSizes: import("@angular/core").InputSignal<readonly number[]>;
  /** Optional local-storage key. Each orientation retains an independent size. */
  readonly stateKey: import("@angular/core").InputSignal<string | undefined>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Explicit gutter width in pixels; otherwise the splitter divider CSS token applies. */
  readonly gutterSize: import("@angular/core").InputSignal<number | undefined>;
  /** Fix the second panel to a CSS size and hide the separator while retaining both panel views. */
  readonly collapsedSecondSize: import("@angular/core").InputSignal<string | undefined>;
  readonly sizesChange: import("@angular/core").OutputEmitterRef<number[]>;
  readonly resizeEnd: import("@angular/core").OutputEmitterRef<number[]>;
  protected readonly panels: import("@angular/core").Signal<readonly TemplateRef<any>[]>;
  protected readonly size: import("@angular/core").WritableSignal<number>;
  protected readonly minimums: import("@angular/core").Signal<number[]>;
  protected readonly minimum: import("@angular/core").Signal<number>;
  protected readonly maximum: import("@angular/core").Signal<number>;
  protected readonly safeGutterSize: import("@angular/core").Signal<number | undefined>;
  protected readonly separatorLabel: import("@angular/core").Signal<string>;
  private dragCleanup?;
  constructor();
  protected resizeWithKeyboard(event: KeyboardEvent): void;
  protected startResize(event: PointerEvent): void;
  private percentage;
  private clamp;
  private values;
  private update;
  private storageKey;
  private persist;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiSplitterComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiSplitterComponent, "tumaet-ui-splitter", never, {
    "layout": {
      "alias": "layout";
      "required": false;
      "isSignal": true;
    };
    "panelSizes": {
      "alias": "panelSizes";
      "required": false;
      "isSignal": true;
    };
    "minSizes": {
      "alias": "minSizes";
      "required": false;
      "isSignal": true;
    };
    "stateKey": {
      "alias": "stateKey";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "gutterSize": {
      "alias": "gutterSize";
      "required": false;
      "isSignal": true;
    };
    "collapsedSecondSize": {
      "alias": "collapsedSecondSize";
      "required": false;
      "isSignal": true;
    };
  }, {
    "sizesChange": "sizesChange";
    "resizeEnd": "resizeEnd";
  }, ["panels"], never, true, never>;
}
export { TumAetUiSplitterComponent as t };