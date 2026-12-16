import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, input } from "@angular/core";
var TumAetUiProgressSpinnerComponent = class TumAetUiProgressSpinnerComponent {
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiProgressSpinnerComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiProgressSpinnerComponent,
		isStandalone: true,
		selector: "tumaet-ui-progress-spinner",
		inputs: { ariaLabel: {
			classPropertyName: "ariaLabel",
			publicName: "ariaLabel",
			isSignal: true,
			isRequired: false,
			transformFunction: null
		} },
		host: {
			attributes: {
				"role": "status",
				"aria-busy": "true"
			},
			properties: { "attr.aria-label": "ariaLabel()" },
			classAttribute: "tumaet-ui-progress-spinner"
		},
		ngImport: i0,
		template: "<svg class=\"tumaet-ui-progress-spinner-spin\" viewBox=\"25 25 50 50\">\n    <circle class=\"tumaet-ui-progress-spinner-circle\" cx=\"50\" cy=\"50\" r=\"20\" fill=\"none\" stroke-width=\"2\" stroke-miterlimit=\"10\" />\n</svg>\n",
		styles: ["@layer tumaet-ui{:host{position:relative;margin:0 auto;width:100px;height:100px;display:inline-block}:host:before{content:\"\";display:block;padding-top:100%}.tumaet-ui-progress-spinner-spin{height:100%;width:100%;transform-origin:center center;position:absolute;inset:0;margin:auto;animation:tumaet-ui-progress-spinner-rotate 2s linear infinite}.tumaet-ui-progress-spinner-circle{stroke-dasharray:89,200;stroke-dashoffset:0;stroke:var(--tumaet-ui-primary-color);stroke-linecap:round;animation:tumaet-ui-progress-spinner-dash 1.5s ease-in-out infinite}@keyframes tumaet-ui-progress-spinner-rotate{to{transform:rotate(360deg)}}@keyframes tumaet-ui-progress-spinner-dash{0%{stroke-dasharray:1,200;stroke-dashoffset:0}50%{stroke-dasharray:89,200;stroke-dashoffset:-35px}to{stroke-dasharray:89,200;stroke-dashoffset:-124px}}@media(prefers-reduced-motion:reduce){.tumaet-ui-progress-spinner-spin,.tumaet-ui-progress-spinner-circle{animation:none}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiProgressSpinnerComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-progress-spinner",
			host: {
				class: "tumaet-ui-progress-spinner",
				role: "status",
				"aria-busy": "true",
				"[attr.aria-label]": "ariaLabel()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<svg class=\"tumaet-ui-progress-spinner-spin\" viewBox=\"25 25 50 50\">\n    <circle class=\"tumaet-ui-progress-spinner-circle\" cx=\"50\" cy=\"50\" r=\"20\" fill=\"none\" stroke-width=\"2\" stroke-miterlimit=\"10\" />\n</svg>\n",
			styles: ["@layer tumaet-ui{:host{position:relative;margin:0 auto;width:100px;height:100px;display:inline-block}:host:before{content:\"\";display:block;padding-top:100%}.tumaet-ui-progress-spinner-spin{height:100%;width:100%;transform-origin:center center;position:absolute;inset:0;margin:auto;animation:tumaet-ui-progress-spinner-rotate 2s linear infinite}.tumaet-ui-progress-spinner-circle{stroke-dasharray:89,200;stroke-dashoffset:0;stroke:var(--tumaet-ui-primary-color);stroke-linecap:round;animation:tumaet-ui-progress-spinner-dash 1.5s ease-in-out infinite}@keyframes tumaet-ui-progress-spinner-rotate{to{transform:rotate(360deg)}}@keyframes tumaet-ui-progress-spinner-dash{0%{stroke-dasharray:1,200;stroke-dashoffset:0}50%{stroke-dasharray:89,200;stroke-dashoffset:-35px}to{stroke-dasharray:89,200;stroke-dashoffset:-124px}}@media(prefers-reduced-motion:reduce){.tumaet-ui-progress-spinner-spin,.tumaet-ui-progress-spinner-circle{animation:none}}}\n"]
		}]
	}],
	propDecorators: { ariaLabel: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "ariaLabel",
			required: false
		}]
	}] }
});
export { TumAetUiProgressSpinnerComponent as t };

//# sourceMappingURL=tumaet-ui-progress-spinner.component-BQCQYM6u.mjs.map