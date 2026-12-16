import * as i0 from "@angular/core";
/** A portrait with a Unicode initials fallback. Use decorative beside a visible name. */
declare class TumAetUiAvatarComponent {
  private readonly translator;
  readonly name: import("@angular/core").InputSignal<string>;
  readonly imageUrl: import("@angular/core").InputSignal<string | undefined>;
  readonly size: import("@angular/core").InputSignal<"small" | "default" | "large">;
  readonly decorative: import("@angular/core").InputSignal<boolean>;
  protected readonly failed: import("@angular/core").WritableSignal<boolean>;
  protected readonly accessibleName: import("@angular/core").Signal<string>;
  protected readonly initials: import("@angular/core").Signal<string>;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiAvatarComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiAvatarComponent, "tumaet-ui-avatar", never, {
    "name": {
      "alias": "name";
      "required": true;
      "isSignal": true;
    };
    "imageUrl": {
      "alias": "imageUrl";
      "required": false;
      "isSignal": true;
    };
    "size": {
      "alias": "size";
      "required": false;
      "isSignal": true;
    };
    "decorative": {
      "alias": "decorative";
      "required": false;
      "isSignal": true;
    };
  }, {}, never, never, true, never>;
}
export { TumAetUiAvatarComponent as t };