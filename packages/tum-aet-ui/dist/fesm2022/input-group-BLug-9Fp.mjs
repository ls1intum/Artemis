import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component } from "@angular/core";
var TumAetUiInputGroupAddonComponent = class TumAetUiInputGroupAddonComponent {
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiInputGroupAddonComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "14.0.0",
		version: "22.3.2",
		type: TumAetUiInputGroupAddonComponent,
		isStandalone: true,
		selector: "tumaet-ui-input-group-addon",
		host: { classAttribute: "tumaet-ui-input-group-addon tumaet:bg-control-background tumaet:text-muted tumaet:border-y tumaet:first:border-s tumaet:first:rounded-s-md tumaet:last:border-e tumaet:last:rounded-e-md" },
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:flex;align-items:center;justify-content:center;padding:calc(var(--tumaet-ui-spacing) * 2);min-width:calc(var(--tumaet-ui-spacing) * 10);white-space:nowrap;border-color:var(--_tumaet-ui-input-group-border-color, var(--tumaet-ui-control-border-color));transition:border-color .2s}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiInputGroupAddonComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-input-group-addon",
			template: "<ng-content />",
			host: { class: "tumaet-ui-input-group-addon tumaet:bg-control-background tumaet:text-muted tumaet:border-y tumaet:first:border-s tumaet:first:rounded-s-md tumaet:last:border-e tumaet:last:rounded-e-md" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{display:flex;align-items:center;justify-content:center;padding:calc(var(--tumaet-ui-spacing) * 2);min-width:calc(var(--tumaet-ui-spacing) * 10);white-space:nowrap;border-color:var(--_tumaet-ui-input-group-border-color, var(--tumaet-ui-control-border-color));transition:border-color .2s}}\n"]
		}]
	}]
});
var TumAetUiInputGroupComponent = class TumAetUiInputGroupComponent {
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiInputGroupComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "14.0.0",
		version: "22.3.2",
		type: TumAetUiInputGroupComponent,
		isStandalone: true,
		selector: "tumaet-ui-input-group",
		host: { classAttribute: "tumaet-ui-input-group" },
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:flex;align-items:stretch;--_tumaet-ui-input-group-border-color: var(--tumaet-ui-control-border-color)}:host:has(:is(input,select,textarea):enabled:hover){--_tumaet-ui-input-group-border-color: var(--tumaet-ui-control-border-hover-color)}:host:has(:is(input,select,textarea):enabled:focus){--_tumaet-ui-input-group-border-color: var(--tumaet-ui-focus-color)}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiInputGroupComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-input-group",
			template: "<ng-content />",
			host: { class: "tumaet-ui-input-group" },
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{display:flex;align-items:stretch;--_tumaet-ui-input-group-border-color: var(--tumaet-ui-control-border-color)}:host:has(:is(input,select,textarea):enabled:hover){--_tumaet-ui-input-group-border-color: var(--tumaet-ui-control-border-hover-color)}:host:has(:is(input,select,textarea):enabled:focus){--_tumaet-ui-input-group-border-color: var(--tumaet-ui-focus-color)}}\n"]
		}]
	}]
});
export { TumAetUiInputGroupAddonComponent as n, TumAetUiInputGroupComponent as t };

//# sourceMappingURL=input-group-BLug-9Fp.mjs.map