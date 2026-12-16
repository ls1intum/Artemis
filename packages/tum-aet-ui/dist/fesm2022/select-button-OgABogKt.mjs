import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, forwardRef, input, output, signal } from "@angular/core";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
import { NgTemplateOutlet } from "@angular/common";
function isRecord(value) {
	return value !== null && typeof value === "object";
}
function displayLabel(value) {
	return typeof value === "string" || typeof value === "number" || typeof value === "bigint" || typeof value === "boolean" ? String(value) : void 0;
}
var TumAetUiSelectButtonComponent = class TumAetUiSelectButtonComponent {
	options = input([], ...ngDevMode ? [{ debugName: "options" }] : /* istanbul ignore next */ []);
	optionLabel = input(...ngDevMode ? [void 0, { debugName: "optionLabel" }] : /* istanbul ignore next */ []);
	optionValue = input(...ngDevMode ? [void 0, { debugName: "optionValue" }] : /* istanbul ignore next */ []);
	size = input(...ngDevMode ? [void 0, { debugName: "size" }] : /* istanbul ignore next */ []);
	allowEmpty = input(true, {
		...ngDevMode ? { debugName: "allowEmpty" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	itemTemplate = input(...ngDevMode ? [void 0, { debugName: "itemTemplate" }] : /* istanbul ignore next */ []);
	changed = output();
	value = signal(void 0, ...ngDevMode ? [{ debugName: "value" }] : /* istanbul ignore next */ []);
	cvaDisabled = signal(false, ...ngDevMode ? [{ debugName: "cvaDisabled" }] : /* istanbul ignore next */ []);
	effectiveDisabled = computed(() => this.disabled() || this.cvaDisabled(), ...ngDevMode ? [{ debugName: "effectiveDisabled" }] : /* istanbul ignore next */ []);
	onChange = () => {};
	onTouched = () => {};
	normalizedOptions = computed(() => {
		const labelKey = this.optionLabel();
		const valueKey = this.optionValue();
		const current = this.value();
		return this.options().flatMap((raw) => {
			const record = isRecord(raw) ? raw : void 0;
			if ((labelKey !== void 0 || valueKey !== void 0) && !record) return [];
			const value = valueKey !== void 0 ? record[valueKey] : raw;
			const label = displayLabel(labelKey !== void 0 ? record[labelKey] : raw);
			return label === void 0 && !this.itemTemplate() ? [] : [{
				raw,
				value,
				label: label ?? "",
				selected: value === current
			}];
		});
	}, ...ngDevMode ? [{ debugName: "normalizedOptions" }] : /* istanbul ignore next */ []);
	optionClasses(selected) {
		return `tumaet-ui-select-button-option ${this.size() === "small" ? "tumaet:text-sm" : this.size() === "large" ? "tumaet:text-lg" : "tumaet:text-base"} ${selected ? "tumaet:bg-primary tumaet:text-primary-contrast tumaet:border-primary" : "tumaet:bg-hover-background tumaet:text-text tumaet:border-border"} ${this.effectiveDisabled() ? "tumaet:opacity-60" : ""}`.trim();
	}
	select(option) {
		if (this.effectiveDisabled()) return;
		let next;
		if (option.selected) {
			if (!this.allowEmpty()) return;
			next = void 0;
		} else next = option.value;
		this.value.set(next);
		this.onChange(next);
		this.onTouched();
		this.changed.emit(next);
	}
	writeValue(value) {
		this.value.set(value ?? void 0);
	}
	registerOnChange(fn) {
		this.onChange = fn;
	}
	registerOnTouched(fn) {
		this.onTouched = fn;
	}
	setDisabledState(isDisabled) {
		this.cvaDisabled.set(isDisabled);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiSelectButtonComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiSelectButtonComponent,
		isStandalone: true,
		selector: "tumaet-ui-select-button",
		inputs: {
			options: {
				classPropertyName: "options",
				publicName: "options",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			optionLabel: {
				classPropertyName: "optionLabel",
				publicName: "optionLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			optionValue: {
				classPropertyName: "optionValue",
				publicName: "optionValue",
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
			allowEmpty: {
				classPropertyName: "allowEmpty",
				publicName: "allowEmpty",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			itemTemplate: {
				classPropertyName: "itemTemplate",
				publicName: "itemTemplate",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { changed: "changed" },
		host: {
			attributes: { "role": "group" },
			properties: { "attr.aria-disabled": "effectiveDisabled() || null" },
			classAttribute: "tumaet-ui-select-button"
		},
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiSelectButtonComponent),
			multi: true
		}],
		ngImport: i0,
		template: "@for (option of normalizedOptions(); track option.value) {\n    <button type=\"button\" [class]=\"optionClasses(option.selected)\" [attr.aria-pressed]=\"option.selected\" [disabled]=\"effectiveDisabled()\" (click)=\"select(option)\">\n        @if (itemTemplate(); as template) {\n            <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option.raw }\" />\n        } @else {\n            {{ option.label }}\n        }\n    </button>\n}\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;vertical-align:bottom;-webkit-user-select:none;user-select:none;border-radius:var(--tumaet-ui-radius-md);outline-color:transparent}.tumaet-ui-select-button-option{position:relative;appearance:none;display:inline-flex;align-items:center;justify-content:center;gap:calc(var(--tumaet-ui-spacing) * 2);padding:calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 4);font-weight:500;white-space:nowrap;cursor:pointer;border-block-width:1px;border-inline-start-width:0;border-inline-end-width:1px;border-style:solid;border-radius:0;transition:background-color .2s,color .2s,border-color .2s,box-shadow .2s,outline-color .2s;outline-color:transparent}.tumaet-ui-select-button-option:first-child{border-inline-start-width:1px;border-start-start-radius:var(--tumaet-ui-radius-md);border-end-start-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-select-button-option:last-child{border-start-end-radius:var(--tumaet-ui-radius-md);border-end-end-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-select-button-option:disabled{cursor:default}.tumaet-ui-select-button-option:focus-visible{position:relative;z-index:1;outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-select-button-option:after{content:\"\";position:absolute;inset:0;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-select-button-option:not(:disabled):hover:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}@media(forced-colors:active){.tumaet-ui-select-button-option[aria-pressed=true]{color:HighlightText;background:Highlight;border-color:Highlight}}}\n"],
		dependencies: [{
			kind: "directive",
			type: NgTemplateOutlet,
			selector: "[ngTemplateOutlet]",
			inputs: [
				"ngTemplateOutletContext",
				"ngTemplateOutlet",
				"ngTemplateOutletInjector"
			]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiSelectButtonComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-select-button",
			imports: [NgTemplateOutlet],
			host: {
				role: "group",
				class: "tumaet-ui-select-button",
				"[attr.aria-disabled]": "effectiveDisabled() || null"
			},
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiSelectButtonComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "@for (option of normalizedOptions(); track option.value) {\n    <button type=\"button\" [class]=\"optionClasses(option.selected)\" [attr.aria-pressed]=\"option.selected\" [disabled]=\"effectiveDisabled()\" (click)=\"select(option)\">\n        @if (itemTemplate(); as template) {\n            <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option.raw }\" />\n        } @else {\n            {{ option.label }}\n        }\n    </button>\n}\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;vertical-align:bottom;-webkit-user-select:none;user-select:none;border-radius:var(--tumaet-ui-radius-md);outline-color:transparent}.tumaet-ui-select-button-option{position:relative;appearance:none;display:inline-flex;align-items:center;justify-content:center;gap:calc(var(--tumaet-ui-spacing) * 2);padding:calc(var(--tumaet-ui-spacing) * 2) calc(var(--tumaet-ui-spacing) * 4);font-weight:500;white-space:nowrap;cursor:pointer;border-block-width:1px;border-inline-start-width:0;border-inline-end-width:1px;border-style:solid;border-radius:0;transition:background-color .2s,color .2s,border-color .2s,box-shadow .2s,outline-color .2s;outline-color:transparent}.tumaet-ui-select-button-option:first-child{border-inline-start-width:1px;border-start-start-radius:var(--tumaet-ui-radius-md);border-end-start-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-select-button-option:last-child{border-start-end-radius:var(--tumaet-ui-radius-md);border-end-end-radius:var(--tumaet-ui-radius-md)}.tumaet-ui-select-button-option:disabled{cursor:default}.tumaet-ui-select-button-option:focus-visible{position:relative;z-index:1;outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-select-button-option:after{content:\"\";position:absolute;inset:0;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-select-button-option:not(:disabled):hover:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}@media(forced-colors:active){.tumaet-ui-select-button-option[aria-pressed=true]{color:HighlightText;background:Highlight;border-color:Highlight}}}\n"]
		}]
	}],
	propDecorators: {
		options: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "options",
				required: false
			}]
		}],
		optionLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "optionLabel",
				required: false
			}]
		}],
		optionValue: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "optionValue",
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
		allowEmpty: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "allowEmpty",
				required: false
			}]
		}],
		disabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "disabled",
				required: false
			}]
		}],
		itemTemplate: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "itemTemplate",
				required: false
			}]
		}],
		changed: [{
			type: i0.Output,
			args: ["changed"]
		}]
	}
});
export { TumAetUiSelectButtonComponent as t };

//# sourceMappingURL=select-button-OgABogKt.mjs.map