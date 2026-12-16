import { n as TumAetUiOverlayPlacement, t as TumAetUiOverlayAlignment } from "./tumaet-ui-overlay.service-BZT-Hb3h.js";
import * as i0 from "@angular/core";
import { ElementRef, OnDestroy } from "@angular/core";
type TumAetUiPopoverPaddingOption = 'default' | 'none';
/** What opens a popover through its trigger: a click, or hovering or focusing the trigger. */
type TumAetUiPopoverOpenOn = 'click' | 'hover';
/**
 * Anchored panel for rich or interactive content, opened via {@link TumAetUiPopoverTriggerDirective}. Use the
 * tooltip instead for a short, non-interactive hint.
 *
 * Built on the shared overlay substrate, so it inherits collision-aware positioning with a flipped fallback.
 * Renders nothing inline: the projected content is captured in an `ng-template` and portaled on open.
 *
 * With `openOn="click"` (the default) the popover is modal: it closes on backdrop click and Escape, and traps then
 * restores focus.
 *
 * With `openOn="hover"` it is a non-modal companion of its trigger, for a few secondary controls next to an element
 * that keeps its own click action. It opens when the pointer enters the trigger or the trigger receives focus, and
 * stays open while the pointer or the focus is on the trigger or the panel. It closes shortly after both left, on
 * Escape and on a click anywhere else. Opened by touch, it stays until one of the latter two. There is no backdrop and no focus trap: Tab moves from the trigger into the
 * panel, and Tab at the end of the panel continues with the element after the trigger. A touch device has no hover,
 * so there the popover opens once the trigger is tapped and thereby focused; make sure the trigger is focusable.
 */
declare class TumAetUiPopoverComponent implements OnDestroy {
  private readonly overlayService;
  private readonly viewContainerRef;
  private readonly document;
  private readonly interactivityChecker;
  readonly placement: import("@angular/core").InputSignal<TumAetUiOverlayPlacement>;
  /** Lines a popover above or below its trigger up with the trigger's centre, start edge or end edge. */
  readonly alignment: import("@angular/core").InputSignal<TumAetUiOverlayAlignment>;
  readonly padding: import("@angular/core").InputSignal<TumAetUiPopoverPaddingOption>;
  /** What opens the popover through {@link TumAetUiPopoverTriggerDirective}; see the class description. */
  readonly openOn: import("@angular/core").InputSignal<TumAetUiPopoverOpenOn>;
  /** Accessible name announced for the role="dialog" panel. Required: a dialog must have a name. */
  readonly ariaLabel: import("@angular/core").InputSignal<string>;
  readonly openChange: import("@angular/core").OutputEmitterRef<boolean>;
  /**
   * Emits once a closed popover is fully gone: its panel has faded out, been disposed and handed focus back to the
   * element that opened it. `openChange(false)` fires earlier, when closing starts. Wait for this event to move
   * focus elsewhere, for example into an editor that a selected item acts on, because the focus restore of the
   * panel would otherwise override it.
   */
  readonly closed: import("@angular/core").OutputEmitterRef<void>;
  private readonly panel;
  private overlayRef?;
  private positionSub?;
  private readonly openState;
  private destroyed;
  private originElement?;
  private hoverCloseTimer?;
  private pointerOverPanel;
  private pointerOverTrigger;
  /** Set once a tap on the trigger opened or kept a hover popover: it then waits for an explicit dismissal. */
  private keptUntilDismissed;
  /** Set while this popover hands focus back to its trigger, which must not count as focusing it anew. */
  private returningFocus;
  /** Whether the open popover blocks the page behind it. Fixed while open, so the panel does not change under the user. */
  protected readonly isModal: import("@angular/core").WritableSignal<boolean>;
  /**
   * Where the panel ended up, which is not always where it was asked to go: CDK flips it when the preferred side
   * has no room. The opening animation grows the panel from the edge nearest its origin, so it has to follow.
   */
  protected readonly appliedPlacement: import("@angular/core").WritableSignal<TumAetUiOverlayPlacement>;
  /** Whether the popover is currently open. Read-only: drive it through open() / close() / toggle(). */
  readonly isOpen: import("@angular/core").Signal<boolean>;
  /** Open the popover anchored to `origin`. No-op if already open. */
  open(origin: ElementRef<HTMLElement> | HTMLElement): void;
  /**
   * Close the popover and dispose its overlay. No-op if already closed.
   *
   * Closed straight away, though the panel fades out first: callers drive their own state off `isOpen`/`openChange`.
   */
  close(): void;
  /** Fades the panel out, then disposes. Disposes at once under reduced motion or without the animation API. */
  private fadeOutAndDispose;
  private disposeAndNotify;
  /** Open the popover if closed, or close it if open. */
  toggle(origin: ElementRef<HTMLElement> | HTMLElement): void;
  /**
   * @internal The pointer entered the trigger of a hover popover, or the trigger received focus.
   * @param keepUntilDismissed set for a tap, which cannot hover: the popover then ignores the pointer and the
   *     focus leaving, and closes on a tap elsewhere, on Escape or when Tab leaves the panel.
   */
  openFromTrigger(origin: ElementRef<HTMLElement>, keepUntilDismissed?: boolean): void;
  /** @internal The pointer entered or left the trigger of a hover popover. */
  setPointerOverTrigger(over: boolean): void;
  /**
   * @internal The trigger of a hover popover is being removed. Nothing reports the pointer or the focus leaving a
   * removed element, so the popover is asked to close as after a normal exit; it stays while the panel is in use.
   */
  triggerRemoved(): void;
  /**
   * @internal The pointer or the focus left the trigger or the panel of a hover popover. It closes after a short
   * delay, unless the pointer or the keyboard focus is on one of the two by then; whichever leaves last asks again.
   */
  scheduleHoverClose(): void;
  /**
   * @internal Moves focus from the trigger of an open hover popover to the first control of the panel.
   * @returns whether focus moved; `false` when the panel has nothing to tab to, so Tab keeps its meaning.
   */
  focusFirstControl(): boolean;
  protected onPanelPointerEnter(): void;
  protected onPanelPointerLeave(): void;
  protected onPanelFocusIn(): void;
  protected onPanelFocusOut(): void;
  protected onPanelKeydown(event: KeyboardEvent): void;
  private panelElement;
  private tabbableElements;
  private focusOrigin;
  /**
   * Whether the trigger is focused from the keyboard. A trigger that was clicked keeps the focus as well, but its
   * popover must still go once the pointer has left, so only a focus the browser shows a focus ring for counts.
   */
  private triggerHoldsKeyboardFocus;
  private panelHoldsFocus;
  private cancelHoverClose;
  ngOnDestroy(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiPopoverComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiPopoverComponent, "tumaet-ui-popover", never, {
    "placement": {
      "alias": "placement";
      "required": false;
      "isSignal": true;
    };
    "alignment": {
      "alias": "alignment";
      "required": false;
      "isSignal": true;
    };
    "padding": {
      "alias": "padding";
      "required": false;
      "isSignal": true;
    };
    "openOn": {
      "alias": "openOn";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": true;
      "isSignal": true;
    };
  }, {
    "openChange": "openChange";
    "closed": "closed";
  }, never, ["*"], true, never>;
}
/**
 * Wires a trigger element to a {@link TumAetUiPopoverComponent}, anchors the popover to the trigger, and reflects
 * `aria-haspopup`/`aria-expanded` on it for accessibility.
 *
 * What opens the popover follows its `openOn` input. By default a click toggles it. With `openOn="hover"` it opens
 * while the pointer or the keyboard focus is on the trigger, a click is left to the trigger's own handler, and Tab
 * moves from the trigger into the open panel. Opened by a tap, it stays until it is dismissed.
 *
 * Usage: `<button [tumAetUiPopoverTrigger]="pop">Details</button> <tumaet-ui-popover #pop>...</tumaet-ui-popover>`
 */
declare class TumAetUiPopoverTriggerDirective implements OnDestroy {
  private readonly elementRef;
  /** When a finger was last lifted on the trigger, in the time base of the events. */
  private touchReleasedAt?;
  /** The popover this trigger last asked to open or close, which is the one to tell when the trigger goes away. */
  private engagedPopover?;
  readonly popover: import("@angular/core").InputSignal<TumAetUiPopoverComponent>;
  protected onClick(event: Event): void;
  protected onPointer(over: boolean, event: PointerEvent): void;
  protected onPointerUp(event: PointerEvent): void;
  protected onEnter(): void;
  protected onLeave(): void;
  protected onTab(event: Event): void;
  ngOnDestroy(): void;
  private opensOnHover;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiPopoverTriggerDirective, never>;
  static ɵdir: i0.ɵɵDirectiveDeclaration<TumAetUiPopoverTriggerDirective, "[tumAetUiPopoverTrigger]", never, {
    "popover": {
      "alias": "tumAetUiPopoverTrigger";
      "required": true;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiPopoverPaddingOption as i, TumAetUiPopoverComponent as n, TumAetUiPopoverOpenOn as r, TumAetUiPopoverTriggerDirective as t };