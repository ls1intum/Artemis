import { n as tumAetUiButtonClasses } from "./tumaet-ui-button.component-9ctr-s53.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input } from "@angular/core";
var TumAetUiButtonDirective = class TumAetUiButtonDirective {
	severity = input("primary", ...ngDevMode ? [{ debugName: "severity" }] : /* istanbul ignore next */ []);
	size = input("default", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	variant = input("solid", ...ngDevMode ? [{ debugName: "variant" }] : /* istanbul ignore next */ []);
	rounded = input(false, {
		...ngDevMode ? { debugName: "rounded" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hostClasses = computed(() => {
		const classes = tumAetUiButtonClasses({
			severity: this.severity(),
			size: this.size(),
			variant: this.variant()
		});
		return this.rounded() ? `${classes} tumaet-ui-btn-rounded` : classes;
	}, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiButtonDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiButtonDirective,
		isStandalone: true,
		selector: "a[tumAetUiButton], button[tumAetUiButton]",
		inputs: {
			severity: {
				classPropertyName: "severity",
				publicName: "severity",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			size: {
				classPropertyName: "size",
				publicName: "size",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			variant: {
				classPropertyName: "variant",
				publicName: "variant",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			rounded: {
				classPropertyName: "rounded",
				publicName: "rounded",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { properties: { "class": "hostClasses()" } },
		ngImport: i0,
		template: "<ng-content />",
		isInline: true,
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiButtonDirective,
	decorators: [{
		type: Component,
		args: [{
			selector: "a[tumAetUiButton], button[tumAetUiButton]",
			template: "<ng-content />",
			host: { "[class]": "hostClasses()" },
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}],
	propDecorators: {
		severity: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "severity",
				required: false
			}]
		}],
		size: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "size",
				required: false
			}]
		}],
		variant: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "variant",
				required: false
			}]
		}],
		rounded: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rounded",
				required: false
			}]
		}]
	}
});
export { TumAetUiButtonDirective as t };

//# sourceMappingURL=button-CnYeWFdP.mjs.map