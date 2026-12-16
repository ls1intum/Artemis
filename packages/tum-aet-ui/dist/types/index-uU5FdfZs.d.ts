import * as i0 from "@angular/core";
import { IconProp } from "@fortawesome/fontawesome-svg-core";
type TumAetUiEmptyStateVariant = 'outlined' | 'solid' | 'plain';
/**
 * Presents a consistent empty state for views without content, including empty search results, while leaving
 * actions and documentation links to the host application. Both content slots are optional. Project each action
 * with `[tumAetUiEmptyStateActions]` and a documentation link with `[tumAetUiEmptyStateDocumentation]`.
 */
declare class TumAetUiEmptyStateComponent {
  /** Decorative icon shown above the empty state content. */
  readonly icon: import("@angular/core").InputSignal<IconProp | undefined>;
  /** Visual treatment of the decorative icon container. */
  readonly variant: import("@angular/core").InputSignal<TumAetUiEmptyStateVariant>;
  /** Heading that describes what content is missing. */
  readonly title: import("@angular/core").InputSignal<string>;
  /** Optional explanation shown below the heading. */
  readonly description: import("@angular/core").InputSignal<string | undefined>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiEmptyStateComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiEmptyStateComponent, "tumaet-ui-empty-state", never, {
    "icon": {
      "alias": "icon";
      "required": false;
      "isSignal": true;
    };
    "variant": {
      "alias": "variant";
      "required": false;
      "isSignal": true;
    };
    "title": {
      "alias": "title";
      "required": true;
      "isSignal": true;
    };
    "description": {
      "alias": "description";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, ["[tumAetUiEmptyStateActions]", "[tumAetUiEmptyStateDocumentation]"], true, never>;
}
export { TumAetUiEmptyStateVariant as n, TumAetUiEmptyStateComponent as t };