import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, numberAttribute } from "@angular/core";
var TumAetUiProgressBarComponent = class TumAetUiProgressBarComponent {
	value = input(0, {
		...ngDevMode ? { debugName: "value" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	showValue = input(true, {
		...ngDevMode ? { debugName: "showValue" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	size = input("default", ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	severity = input("primary", ...ngDevMode ? [{ debugName: "severity" }] : /* istanbul ignore next */ []);
	unit = input("%", ...ngDevMode ? [{ debugName: "unit" }] : /* istanbul ignore next */ []);
	normalizedValue = computed(() => {
		const value = this.value();
		return Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : 0;
	}, ...ngDevMode ? [{ debugName: "normalizedValue" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiProgressBarComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiProgressBarComponent,
		isStandalone: true,
		selector: "tumaet-ui-progress-bar",
		inputs: {
			value: {
				classPropertyName: "value",
				publicName: "value",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showValue: {
				classPropertyName: "showValue",
				publicName: "showValue",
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
			severity: {
				classPropertyName: "severity",
				publicName: "severity",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			unit: {
				classPropertyName: "unit",
				publicName: "unit",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			attributes: { "role": "progressbar" },
			properties: {
				"attr.data-size": "size()",
				"attr.aria-valuemin": "0",
				"attr.aria-valuemax": "100",
				"attr.aria-valuenow": "normalizedValue()",
				"attr.aria-label": "ariaLabel()"
			},
			classAttribute: "tumaet-ui-progress-bar tumaet:bg-border"
		},
		ngImport: i0,
		template: "<div class=\"tumaet-ui-progress-bar-value\" [attr.data-severity]=\"severity()\" [style.width.%]=\"normalizedValue()\">\n    <span class=\"tumaet-ui-progress-bar-label\">\n        <ng-content>\n            @if (showValue() && normalizedValue() !== 0) {\n                {{ normalizedValue() }}{{ unit() }}\n            }\n        </ng-content>\n    </span>\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:block;position:relative;overflow:hidden;height:calc(var(--tumaet-ui-spacing) * 5);border-radius:var(--tumaet-ui-radius-md)}:host([data-size=\"small\"]){height:calc(var(--tumaet-ui-spacing) * 1.5)}:host([data-size=\"small\"]) .tumaet-ui-progress-bar-label{display:none}.tumaet-ui-progress-bar-value{height:100%;width:0;position:absolute;display:flex;align-items:center;justify-content:center;overflow:hidden;background:var(--tumaet-ui-primary-color);transition:width var(--tumaet-ui-progress-bar-transition-duration, 1s) ease-in-out}.tumaet-ui-progress-bar-value[data-severity=success]{background:var(--tumaet-ui-state-success)}.tumaet-ui-progress-bar-value[data-severity=warn]{background:var(--tumaet-ui-state-warning)}.tumaet-ui-progress-bar-value[data-severity=danger]{background:var(--tumaet-ui-state-danger)}.tumaet-ui-progress-bar-value[data-severity=info]{background:var(--tumaet-ui-state-info)}.tumaet-ui-progress-bar-label{font-size:var(--tumaet-ui-font-size-xs);font-weight:600;color:var(--tumaet-ui-primary-contrast-color)}.tumaet-ui-progress-bar-value[data-severity=success] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-success-contrast)}.tumaet-ui-progress-bar-value[data-severity=warn] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-warning-contrast)}.tumaet-ui-progress-bar-value[data-severity=danger] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-danger-contrast)}.tumaet-ui-progress-bar-value[data-severity=info] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-info-contrast)}@media(prefers-reduced-motion:reduce){.tumaet-ui-progress-bar-value{transition:none}}@media(forced-colors:active){:host{border:1px solid CanvasText}.tumaet-ui-progress-bar-value{background:Highlight}.tumaet-ui-progress-bar-label{color:HighlightText}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiProgressBarComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-progress-bar",
			host: {
				class: "tumaet-ui-progress-bar tumaet:bg-border",
				role: "progressbar",
				"[attr.data-size]": "size()",
				"[attr.aria-valuemin]": "0",
				"[attr.aria-valuemax]": "100",
				"[attr.aria-valuenow]": "normalizedValue()",
				"[attr.aria-label]": "ariaLabel()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-progress-bar-value\" [attr.data-severity]=\"severity()\" [style.width.%]=\"normalizedValue()\">\n    <span class=\"tumaet-ui-progress-bar-label\">\n        <ng-content>\n            @if (showValue() && normalizedValue() !== 0) {\n                {{ normalizedValue() }}{{ unit() }}\n            }\n        </ng-content>\n    </span>\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:block;position:relative;overflow:hidden;height:calc(var(--tumaet-ui-spacing) * 5);border-radius:var(--tumaet-ui-radius-md)}:host([data-size=\"small\"]){height:calc(var(--tumaet-ui-spacing) * 1.5)}:host([data-size=\"small\"]) .tumaet-ui-progress-bar-label{display:none}.tumaet-ui-progress-bar-value{height:100%;width:0;position:absolute;display:flex;align-items:center;justify-content:center;overflow:hidden;background:var(--tumaet-ui-primary-color);transition:width var(--tumaet-ui-progress-bar-transition-duration, 1s) ease-in-out}.tumaet-ui-progress-bar-value[data-severity=success]{background:var(--tumaet-ui-state-success)}.tumaet-ui-progress-bar-value[data-severity=warn]{background:var(--tumaet-ui-state-warning)}.tumaet-ui-progress-bar-value[data-severity=danger]{background:var(--tumaet-ui-state-danger)}.tumaet-ui-progress-bar-value[data-severity=info]{background:var(--tumaet-ui-state-info)}.tumaet-ui-progress-bar-label{font-size:var(--tumaet-ui-font-size-xs);font-weight:600;color:var(--tumaet-ui-primary-contrast-color)}.tumaet-ui-progress-bar-value[data-severity=success] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-success-contrast)}.tumaet-ui-progress-bar-value[data-severity=warn] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-warning-contrast)}.tumaet-ui-progress-bar-value[data-severity=danger] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-danger-contrast)}.tumaet-ui-progress-bar-value[data-severity=info] .tumaet-ui-progress-bar-label{color:var(--tumaet-ui-state-info-contrast)}@media(prefers-reduced-motion:reduce){.tumaet-ui-progress-bar-value{transition:none}}@media(forced-colors:active){:host{border:1px solid CanvasText}.tumaet-ui-progress-bar-value{background:Highlight}.tumaet-ui-progress-bar-label{color:HighlightText}}}\n"]
		}]
	}],
	propDecorators: {
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		showValue: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showValue",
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
		severity: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "severity",
				required: false
			}]
		}],
		unit: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "unit",
				required: false
			}]
		}]
	}
});
export { TumAetUiProgressBarComponent as t };

//# sourceMappingURL=progress-bar-DoH2mffd.mjs.map