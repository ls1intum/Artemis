import * as i0 from "@angular/core";
declare class TumAetUiPanelComponent {
  private readonly translator;
  /**
   * Header title text. Omit when projecting a `[tumAetUiPanelHeader]` slot instead, and set `toggleAriaLabel`
   * alongside it — projected markup does not label the toggle.
   */
  readonly header: import("@angular/core").InputSignal<string>;
  /** Enables disclosure behavior for the projected content. */
  readonly toggleable: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Overrides the toggle name; otherwise the header or package translation is used. */
  readonly toggleAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Controlled disclosure state, applied only when `toggleable` is enabled. */
  readonly collapsed: import("@angular/core").ModelSignal<boolean>;
  protected readonly headerId: string;
  protected readonly contentId: string;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly faChevronUp: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly isCollapsed: import("@angular/core").Signal<boolean>;
  protected readonly toggleLabelledBy: import("@angular/core").Signal<string | null>;
  protected readonly toggleLabel: import("@angular/core").Signal<string | null>;
  protected toggle(): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiPanelComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiPanelComponent, "tumaet-ui-panel", never, {
    "header": {
      "alias": "header";
      "required": false;
      "isSignal": true;
    };
    "toggleable": {
      "alias": "toggleable";
      "required": false;
      "isSignal": true;
    };
    "toggleAriaLabel": {
      "alias": "toggleAriaLabel";
      "required": false;
      "isSignal": true;
    };
    "collapsed": {
      "alias": "collapsed";
      "required": false;
      "isSignal": true;
    };
  }, {
    "collapsed": "collapsedChange";
  }, never, ["[tumAetUiPanelHeader]", "*", "[tumAetUiPanelFooter]"], true, never>;
}
export { TumAetUiPanelComponent as t };