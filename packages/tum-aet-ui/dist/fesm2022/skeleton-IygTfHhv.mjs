import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, input } from "@angular/core";
var TumAetUiSkeletonComponent = class TumAetUiSkeletonComponent {
	shape = input("rectangle", ...ngDevMode ? [{ debugName: "shape" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiSkeletonComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiSkeletonComponent,
		isStandalone: true,
		selector: "tumaet-ui-skeleton",
		inputs: { shape: {
			classPropertyName: "shape",
			publicName: "shape",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		host: {
			attributes: { "aria-hidden": "true" },
			properties: { "class.tumaet-ui-skeleton-circle": "shape() === 'circle'" },
			classAttribute: "tumaet-ui-skeleton"
		},
		ngImport: i0,
		template: "",
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:block;border-radius:.25rem;background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 10%,transparent);animation:tumaet-ui-skeleton-pulse 1.2s ease-in-out infinite}:host(.tumaet-ui-skeleton-circle){border-radius:9999px}@keyframes tumaet-ui-skeleton-pulse{50%{opacity:.5}}@media(prefers-reduced-motion:reduce){:host{animation:none}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiSkeletonComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-skeleton",
			template: "",
			host: {
				class: "tumaet-ui-skeleton",
				"aria-hidden": "true",
				"[class.tumaet-ui-skeleton-circle]": "shape() === 'circle'"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			styles: ["@layer tumaet-ui{:host{display:block;border-radius:.25rem;background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 10%,transparent);animation:tumaet-ui-skeleton-pulse 1.2s ease-in-out infinite}:host(.tumaet-ui-skeleton-circle){border-radius:9999px}@keyframes tumaet-ui-skeleton-pulse{50%{opacity:.5}}@media(prefers-reduced-motion:reduce){:host{animation:none}}}\n"]
		}]
	}],
	propDecorators: { shape: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "shape",
			required: false
		}]
	}] }
});
export { TumAetUiSkeletonComponent as t };

//# sourceMappingURL=skeleton-IygTfHhv.mjs.map