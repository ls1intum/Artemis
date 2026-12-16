import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input } from "@angular/core";
const TAG_BASE = "tumaet:inline-flex tumaet:items-center tumaet:gap-1";
const TAG_SIZE = {
	sm: "tumaet:px-2 tumaet:py-0.5 tumaet:text-xs tumaet:font-semibold",
	md: "tumaet:px-2 tumaet:py-1 tumaet:text-sm tumaet:font-bold"
};
const TAG_SEVERITY = {
	secondary: "tumaet:bg-hover-background tumaet:text-text",
	success: "",
	info: "",
	warn: "",
	danger: "",
	contrast: "tumaet:bg-contrast-background tumaet:text-contrast"
};
var TumAetUiTagComponent = class TumAetUiTagComponent {
	severity = input("secondary", ...ngDevMode ? [{ debugName: "severity" }] : /* istanbul ignore next */ []);
	size = input("md", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	value = input(...ngDevMode ? [void 0, { debugName: "value" }] : /* istanbul ignore next */ []);
	rounded = input(false, {
		...ngDevMode ? { debugName: "rounded" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	tagClasses = computed(() => `${TAG_BASE} ${TAG_SIZE[this.size()]} ${this.rounded() ? "tumaet:rounded-full" : "tumaet:rounded-md"} ${TAG_SEVERITY[this.severity()]}`.replace(/\s+/g, " ").trim(), ...ngDevMode ? [{ debugName: "tagClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTagComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTagComponent,
		isStandalone: true,
		selector: "tumaet-ui-tag",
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
			value: {
				classPropertyName: "value",
				publicName: "value",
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
		ngImport: i0,
		template: "<span [class]=\"tagClasses()\" [attr.data-severity]=\"severity()\">\n    @if (value(); as tagValue) {\n        {{ tagValue }}\n    } @else {\n        <ng-content />\n    }\n</span>\n",
		styles: ["@layer tumaet-ui{:host span[data-severity=success]{background:color-mix(in srgb,var(--tumaet-ui-state-success) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-success-foreground)}:host span[data-severity=info]{background:color-mix(in srgb,var(--tumaet-ui-state-info) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-info-foreground)}:host span[data-severity=warn]{background:color-mix(in srgb,var(--tumaet-ui-state-warning) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-warning-foreground)}:host span[data-severity=danger]{background:color-mix(in srgb,var(--tumaet-ui-state-danger) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-danger-foreground)}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTagComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tag",
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<span [class]=\"tagClasses()\" [attr.data-severity]=\"severity()\">\n    @if (value(); as tagValue) {\n        {{ tagValue }}\n    } @else {\n        <ng-content />\n    }\n</span>\n",
			styles: ["@layer tumaet-ui{:host span[data-severity=success]{background:color-mix(in srgb,var(--tumaet-ui-state-success) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-success-foreground)}:host span[data-severity=info]{background:color-mix(in srgb,var(--tumaet-ui-state-info) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-info-foreground)}:host span[data-severity=warn]{background:color-mix(in srgb,var(--tumaet-ui-state-warning) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-warning-foreground)}:host span[data-severity=danger]{background:color-mix(in srgb,var(--tumaet-ui-state-danger) 20%,var(--tumaet-ui-content-background));color:var(--tumaet-ui-state-danger-foreground)}}\n"]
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
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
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
export { TumAetUiTagComponent as t };

//# sourceMappingURL=tag-v-EJWwEP.mjs.map