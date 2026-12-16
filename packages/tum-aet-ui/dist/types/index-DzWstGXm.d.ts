import * as i0 from "@angular/core";
import * as i1 from "@angular/aria/accordion";
/**
 * One section of a {@link TumAetUiAccordionComponent}: a header button and the content it shows or hides.
 *
 * The Angular Aria accordion trigger and panel own the button semantics, `aria-expanded`, `aria-controls`, the region
 * role and its label, and they make collapsed content inert. Collapsed content stays in the document, so it keeps its
 * state and the height animates in both directions; the animation is skipped for users who prefer reduced motion.
 *
 * Give the header as text, or project markup with `tumAetUiAccordionHeader`:
 *
 * ```html
 * <tumaet-ui-accordion-panel [(expanded)]="open">
 *     <span tumAetUiAccordionHeader>Grading <tumaet-ui-tag value="New" /></span>
 *     Submissions are graded automatically.
 * </tumaet-ui-accordion-panel>
 * ```
 *
 * The header inherits font and text colour from the host, and the host carries the border, radius and background, so
 * an application styles those with classes on the host; `data-expanded` reflects the state. The inner spacing and
 * the chevron follow four custom properties, each with a default: `--tumaet-ui-accordion-header-padding`,
 * `--tumaet-ui-accordion-content-padding`, `--tumaet-ui-accordion-icon-color` and `--tumaet-ui-accordion-icon-size`.
 */
declare class TumAetUiAccordionPanelComponent {
  private readonly accordion;
  /** Header text. Omit it when projecting a `[tumAetUiAccordionHeader]` element instead. */
  readonly header: import("@angular/core").InputSignal<string>;
  /** Whether the content is shown. In an accordion that is not `multiExpandable`, opening a panel closes the others. */
  readonly expanded: import("@angular/core").ModelSignal<boolean>;
  /** Keeps the panel from being toggled. The header stays focusable and is announced as unavailable. */
  readonly disabled: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  /** Level of the heading that wraps the header button, between 1 and 6, matching the surrounding document outline. */
  readonly headingLevel: import("@angular/core").InputSignalWithTransform<number, unknown>;
  protected readonly faChevronDown: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  constructor();
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiAccordionPanelComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiAccordionPanelComponent, "tumaet-ui-accordion-panel", never, {
    "header": {
      "alias": "header";
      "required": false;
      "isSignal": true;
    };
    "expanded": {
      "alias": "expanded";
      "required": false;
      "isSignal": true;
    };
    "disabled": {
      "alias": "disabled";
      "required": false;
      "isSignal": true;
    };
    "headingLevel": {
      "alias": "headingLevel";
      "required": false;
      "isSignal": true;
    };
  }, {
    "expanded": "expandedChange";
  }, never, ["[tumAetUiAccordionHeader]", "*"], true, never>;
}
/**
 * A vertical stack of {@link TumAetUiAccordionPanelComponent}s, each with a header that shows or hides its content.
 *
 * The arrow-key, Home and End navigation between the headers and the expansion mode come from the Angular Aria
 * accordion group; this component owns the layout. One panel is open at a time unless `multiExpandable` is set:
 *
 * ```html
 * <tumaet-ui-accordion>
 *     <tumaet-ui-accordion-panel header="Which languages are supported?">Java, Python, C, and more.</tumaet-ui-accordion-panel>
 *     <tumaet-ui-accordion-panel header="Is it free to use?" [(expanded)]="pricingOpen">Yes.</tumaet-ui-accordion-panel>
 * </tumaet-ui-accordion>
 * ```
 *
 * `disabled` disables every panel, and `wrap` lets the arrow keys continue from the last header to the first. Both
 * take a boolean binding, as does `multiExpandable`. Use `tumaet-ui-panel` instead for a single collapsible section.
 */
declare class TumAetUiAccordionComponent {
  /**
   * Whether several panels may be open at once. By default opening a panel closes the others.
   *
   * The aria group allows several open panels and reads that setting once while it is constructed, so it cannot be
   * given another default. The accordion therefore leaves aria in its permissive mode and closes the other panels
   * itself.
   */
  readonly multiExpandable: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  private readonly panels;
  constructor();
  /** @internal Adds a panel of this accordion and returns the function that removes it again. */
  register(panel: TumAetUiAccordionPanel): () => void;
  /** @internal Closes every other panel once `opened` was expanded, unless several may be open. */
  panelOpened(opened: TumAetUiAccordionPanel): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiAccordionComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiAccordionComponent, "tumaet-ui-accordion", never, {
    "multiExpandable": {
      "alias": "multiExpandable";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["*"], true, [{
    directive: typeof i1.AccordionGroup;
    inputs: {
      "disabled": "disabled";
      "wrap": "wrap";
    };
    outputs: {};
  }]>;
}
/** @internal What the accordion needs from one of its panels. */
interface TumAetUiAccordionPanel {
  readonly expanded: {
    (): boolean;
    set(value: boolean): void;
  };
}
export { TumAetUiAccordionPanelComponent as n, TumAetUiAccordionComponent as t };