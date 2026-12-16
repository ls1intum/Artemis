import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, input } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
var TumAetUiIconFieldComponent = class TumAetUiIconFieldComponent {
	icon = input(...ngDevMode ? [void 0, { debugName: "icon" }] : /* istanbul ignore next */ []);
	iconPosition = input("left", ...ngDevMode ? [{ debugName: "iconPosition" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiIconFieldComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiIconFieldComponent,
		isStandalone: true,
		selector: "tumaet-ui-icon-field",
		inputs: {
			icon: {
				classPropertyName: "icon",
				publicName: "icon",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			iconPosition: {
				classPropertyName: "iconPosition",
				publicName: "iconPosition",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			properties: {
				"attr.data-position": "iconPosition()",
				"attr.data-has-icon": "icon() ? \"\" : null"
			},
			classAttribute: "tumaet-ui-icon-field"
		},
		ngImport: i0,
		template: "@if (icon(); as fieldIcon) {\n    <fa-icon [icon]=\"fieldIcon\" class=\"tumaet-ui-input-icon tumaet:text-muted\" aria-hidden=\"true\" />\n}\n<ng-content />\n",
		styles: ["@layer tumaet-ui{:host{position:relative;display:block}.tumaet-ui-input-icon{position:absolute;top:50%;transform:translateY(-50%);line-height:1;z-index:1}:host[data-position=right] .tumaet-ui-input-icon{inset-inline-end:calc(var(--tumaet-ui-spacing) * 3)}:host:not([data-position=right]) .tumaet-ui-input-icon{inset-inline-start:calc(var(--tumaet-ui-spacing) * 3)}}\n"],
		dependencies: [{
			kind: "component",
			type: FaIconComponent,
			selector: "fa-icon",
			inputs: [
				"icon",
				"title",
				"animation",
				"mask",
				"flip",
				"size",
				"pull",
				"border",
				"inverse",
				"symbol",
				"rotate",
				"fixedWidth",
				"transform",
				"a11yRole"
			],
			outputs: [
				"iconChange",
				"titleChange",
				"animationChange",
				"maskChange",
				"flipChange",
				"sizeChange",
				"pullChange",
				"borderChange",
				"inverseChange",
				"symbolChange",
				"rotateChange",
				"fixedWidthChange",
				"transformChange",
				"a11yRoleChange"
			]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiIconFieldComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-icon-field",
			imports: [FaIconComponent],
			host: {
				class: "tumaet-ui-icon-field",
				"[attr.data-position]": "iconPosition()",
				"[attr.data-has-icon]": "icon() ? \"\" : null"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "@if (icon(); as fieldIcon) {\n    <fa-icon [icon]=\"fieldIcon\" class=\"tumaet-ui-input-icon tumaet:text-muted\" aria-hidden=\"true\" />\n}\n<ng-content />\n",
			styles: ["@layer tumaet-ui{:host{position:relative;display:block}.tumaet-ui-input-icon{position:absolute;top:50%;transform:translateY(-50%);line-height:1;z-index:1}:host[data-position=right] .tumaet-ui-input-icon{inset-inline-end:calc(var(--tumaet-ui-spacing) * 3)}:host:not([data-position=right]) .tumaet-ui-input-icon{inset-inline-start:calc(var(--tumaet-ui-spacing) * 3)}}\n"]
		}]
	}],
	propDecorators: {
		icon: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "icon",
				required: false
			}]
		}],
		iconPosition: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "iconPosition",
				required: false
			}]
		}]
	}
});
export { TumAetUiIconFieldComponent as t };

//# sourceMappingURL=icon-field-DIPDXp6H.mjs.map