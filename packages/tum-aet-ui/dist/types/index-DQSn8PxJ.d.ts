import { n as TumAetUiOverlayPlacement } from "./tumaet-ui-overlay.service-BZT-Hb3h.js";
import * as i0 from "@angular/core";
import { OnDestroy, TemplateRef } from "@angular/core";
/** Tooltip shown on hover or focus and associated with its host through `aria-describedby`. */
declare class TumAetUiTooltipDirective implements OnDestroy {
  private readonly overlayService;
  private readonly elementRef;
  /** A plain hint, or several items to render as a bulleted list. */
  readonly content: import("@angular/core").InputSignal<string | TemplateRef<unknown> | readonly string[] | undefined>;
  readonly placement: import("@angular/core").InputSignal<TumAetUiOverlayPlacement>;
  /**
   * Whether the tooltip adds itself to the host's `aria-describedby` while open. Turn this off on a host that is
   * already described by permanent markup carrying the same text, so the description is not announced twice.
   */
  readonly describesHost: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly showDelayMs: import("@angular/core").InputSignalWithTransform<number, unknown>;
  readonly hideDelayMs: import("@angular/core").InputSignalWithTransform<number, unknown>;
  private readonly text;
  private readonly template;
  private readonly items;
  private readonly isEmpty;
  private overlayRef?;
  private contentRef?;
  private positionSub?;
  private showTimer?;
  private hideTimer?;
  private readonly tooltipId;
  private interactionSub?;
  private appliedPlacement;
  private triggerHovered;
  private tooltipHovered;
  private focused;
  private pointerFocus;
  constructor();
  protected onHoverStart(): void;
  protected onHoverEnd(): void;
  /** Clicking a trigger focuses it, and focus outlives the pointer — so that focus must not hold the tooltip open. */
  protected onPointerDown(): void;
  protected onFocusStart(): void;
  protected onFocusEnd(): void;
  private scheduleHideIfInactive;
  private scheduleShow;
  private scheduleHide;
  protected hideNow(): void;
  private show;
  /**
   * Points the arrow at the host rather than at the middle of the bubble.
   *
   * The overlay is created with `withPush`, so a bubble that would leave the viewport is shoved sideways: an arrow
   * centred on the bubble then points at empty space beside the host. Measure where the host sits along the bubble's
   * edge and report that instead, clamped so the arrow stays clear of the rounded corners.
   */
  private updateArrowOffset;
  private addDescribedBy;
  private removeDescribedBy;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiTooltipDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiTooltipDirective, "[tumAetUiTooltip]", never, {
    "content": {
      "alias": "tumAetUiTooltip";
      "required": true;
      "isSignal": true;
    };
    "placement": {
      "alias": "tumAetUiTooltipPlacement";
      "required": false;
      "isSignal": true;
    };
    "describesHost": {
      "alias": "tumAetUiTooltipDescribesHost";
      "required": false;
      "isSignal": true;
    };
    "showDelayMs": {
      "alias": "showDelayMs";
      "required": false;
      "isSignal": true;
    };
    "hideDelayMs": {
      "alias": "hideDelayMs";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiTooltipDirective as t };