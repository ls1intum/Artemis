import * as i0 from "@angular/core";
type TumAetUiChipSize = 'small';
declare class TumAetUiChipComponent {
  readonly label: import("@angular/core").InputSignal<string | undefined>;
  readonly removable: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly size: import("@angular/core").InputSignal<"small" | undefined>;
  readonly removeAriaLabel: import("@angular/core").InputSignal<string | undefined>;
  readonly removed: import("@angular/core").OutputEmitterRef<Event>;
  protected readonly faXmark: import("@fortawesome/fontawesome-svg-core").IconDefinition;
  protected readonly chipClasses: import("@angular/core").Signal<string>;
  protected remove(event: Event): void;
  protected onRemoveKeydown(event: KeyboardEvent): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiChipComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiChipComponent, "tumaet-ui-chip", never, {
    "label": {
      "alias": "label";
      "required": false;
      "isSignal": true;
    };
    "removable": {
      "alias": "removable";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "removeAriaLabel": {
      "alias": "removeAriaLabel";
      "required": false;
      "isSignal": true;
    };
  }, {
    "removed": "removed";
  }, never, ["*"], true, never>;
}
export { TumAetUiChipSize as n, TumAetUiChipComponent as t };