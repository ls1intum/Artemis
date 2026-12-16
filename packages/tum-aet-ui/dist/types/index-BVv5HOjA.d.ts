import * as i0 from "@angular/core";
type TumAetUiSkeletonShape = 'rectangle' | 'circle';
/**
 * Placeholder block shown in the place of content that is still loading.
 *
 * The skeleton has no size of its own: give it the width and height of the content it stands for with layout classes
 * or styles on the host, and compose several of them to sketch a row, a card, or a list.
 *
 * ```html
 * <div aria-busy="true" [attr.aria-label]="'Loading results'">
 *     <tumaet-ui-skeleton shape="circle" class="size-10" />
 *     <tumaet-ui-skeleton class="h-4 w-1/2" />
 *     <tumaet-ui-skeleton class="h-3 w-3/4" />
 * </div>
 * ```
 *
 * A skeleton is decorative and hidden from assistive technology. Announce the loading state on the container, for
 * example with `aria-busy` or a visually hidden status text. The pulse stops when the user prefers reduced motion.
 */
declare class TumAetUiSkeletonComponent {
  /** `rectangle` has slightly rounded corners and suits text lines and blocks; `circle` suits avatars and icons. */
  readonly shape: import("@angular/core").InputSignal<TumAetUiSkeletonShape>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiSkeletonComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiSkeletonComponent, "tumaet-ui-skeleton", never, {
    "shape": {
      "alias": "shape";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiSkeletonShape as n, TumAetUiSkeletonComponent as t };