import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, forwardRef, input, output, signal } from "@angular/core";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
const UNSET = Symbol("tumaet-ui-radio-unset");
var TumAetUiRadioButtonComponent = class TumAetUiRadioButtonComponent {
	value = input(...ngDevMode ? [void 0, { debugName: "value" }] : /* istanbul ignore next */ []);
	checked = input(...ngDevMode ? [void 0, { debugName: "checked" }] : /* istanbul ignore next */ []);
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	selected = output();
	cvaValue = signal(UNSET, ...ngDevMode ? [{ debugName: "cvaValue" }] : /* istanbul ignore next */ []);
	isChecked = computed(() => this.checked() ?? (this.cvaValue() !== UNSET && this.cvaValue() === this.value()), ...ngDevMode ? [{ debugName: "isChecked" }] : /* istanbul ignore next */ []);
	cvaDisabled = signal(false, ...ngDevMode ? [{ debugName: "cvaDisabled" }] : /* istanbul ignore next */ []);
	isDisabled = computed(() => this.disabled() || this.cvaDisabled(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	boxClasses = computed(() => {
		if (this.isDisabled()) return "tumaet:bg-disabled-background tumaet:border-control-border";
		if (this.isChecked()) return "tumaet:bg-primary tumaet:border-primary";
		return "tumaet:bg-control-background tumaet:border-control-border";
	}, ...ngDevMode ? [{ debugName: "boxClasses" }] : /* istanbul ignore next */ []);
	iconClasses = computed(() => this.isDisabled() ? "tumaet:bg-disabled" : "tumaet:bg-primary-contrast", ...ngDevMode ? [{ debugName: "iconClasses" }] : /* istanbul ignore next */ []);
	onModelChange = () => {};
	onModelTouched = () => {};
	onInputClick(event) {
		if (this.isDisabled()) return;
		this.cvaValue.set(this.value());
		this.onModelChange(this.value());
		this.onModelTouched();
		this.selected.emit({
			originalEvent: event,
			value: this.value()
		});
	}
	onBlur() {
		this.onModelTouched();
	}
	writeValue(value) {
		this.cvaValue.set(value);
	}
	registerOnChange(fn) {
		this.onModelChange = fn;
	}
	registerOnTouched(fn) {
		this.onModelTouched = fn;
	}
	setDisabledState(isDisabled) {
		this.cvaDisabled.set(isDisabled);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiRadioButtonComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiRadioButtonComponent,
		isStandalone: true,
		selector: "tumaet-ui-radio-button",
		inputs: {
			value: {
				classPropertyName: "value",
				publicName: "value",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			checked: {
				classPropertyName: "checked",
				publicName: "checked",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			name: {
				classPropertyName: "name",
				publicName: "name",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			inputId: {
				classPropertyName: "inputId",
				publicName: "inputId",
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
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { selected: "selected" },
		host: { classAttribute: "tumaet-ui-radio-button" },
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiRadioButtonComponent),
			multi: true
		}],
		ngImport: i0,
		template: "<input\n    type=\"radio\"\n    class=\"tumaet-ui-radio-button-input\"\n    [attr.id]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [checked]=\"isChecked()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    (click)=\"onInputClick($event)\"\n    (blur)=\"onBlur()\"\n/>\n<div class=\"tumaet-ui-radio-button-box\" [class]=\"boxClasses()\" aria-hidden=\"true\">\n    <span class=\"tumaet-ui-radio-button-icon\" [class]=\"iconClasses()\"></span>\n</div>\n",
		styles: ["@layer tumaet-ui{:host{position:relative;display:inline-flex;width:calc(var(--tumaet-ui-spacing, .25rem) * 5);height:calc(var(--tumaet-ui-spacing, .25rem) * 5);flex:0 0 auto;vertical-align:bottom;-webkit-user-select:none;user-select:none}.tumaet-ui-radio-button-input{position:absolute;inset:0;width:100%;height:100%;margin:0;padding:0;z-index:1;opacity:0;cursor:pointer;appearance:none;border-radius:50%}.tumaet-ui-radio-button-input:disabled{cursor:default}.tumaet-ui-radio-button-box{box-sizing:border-box;position:relative;display:flex;align-items:center;justify-content:center;width:100%;height:100%;border-width:1px;border-style:solid;border-radius:50%;box-shadow:0 0 transparent,0 0 transparent,0 1px 2px color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent);transition:background-color .2s,border-color .2s,box-shadow .2s,outline-color .2s}.tumaet-ui-radio-button-box:after{content:\"\";position:absolute;inset:0;border-radius:inherit;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-radio-button-icon{width:calc(var(--tumaet-ui-spacing, .25rem) * 3);height:calc(var(--tumaet-ui-spacing, .25rem) * 3);border-radius:50%;visibility:hidden}:host:has(.tumaet-ui-radio-button-input:checked) .tumaet-ui-radio-button-icon{visibility:visible}:host:has(.tumaet-ui-radio-button-input:hover:not(:disabled)) .tumaet-ui-radio-button-box:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}:host:has(.tumaet-ui-radio-button-input:focus-visible) .tumaet-ui-radio-button-box{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}@media(forced-colors:active){.tumaet-ui-radio-button-input{appearance:auto;opacity:1}.tumaet-ui-radio-button-box{display:none}}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiRadioButtonComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-radio-button",
			host: { class: "tumaet-ui-radio-button" },
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiRadioButtonComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<input\n    type=\"radio\"\n    class=\"tumaet-ui-radio-button-input\"\n    [attr.id]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [checked]=\"isChecked()\"\n    [disabled]=\"isDisabled()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    (click)=\"onInputClick($event)\"\n    (blur)=\"onBlur()\"\n/>\n<div class=\"tumaet-ui-radio-button-box\" [class]=\"boxClasses()\" aria-hidden=\"true\">\n    <span class=\"tumaet-ui-radio-button-icon\" [class]=\"iconClasses()\"></span>\n</div>\n",
			styles: ["@layer tumaet-ui{:host{position:relative;display:inline-flex;width:calc(var(--tumaet-ui-spacing, .25rem) * 5);height:calc(var(--tumaet-ui-spacing, .25rem) * 5);flex:0 0 auto;vertical-align:bottom;-webkit-user-select:none;user-select:none}.tumaet-ui-radio-button-input{position:absolute;inset:0;width:100%;height:100%;margin:0;padding:0;z-index:1;opacity:0;cursor:pointer;appearance:none;border-radius:50%}.tumaet-ui-radio-button-input:disabled{cursor:default}.tumaet-ui-radio-button-box{box-sizing:border-box;position:relative;display:flex;align-items:center;justify-content:center;width:100%;height:100%;border-width:1px;border-style:solid;border-radius:50%;box-shadow:0 0 transparent,0 0 transparent,0 1px 2px color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent);transition:background-color .2s,border-color .2s,box-shadow .2s,outline-color .2s}.tumaet-ui-radio-button-box:after{content:\"\";position:absolute;inset:0;border-radius:inherit;background-color:transparent;pointer-events:none;transition:background-color .15s ease}.tumaet-ui-radio-button-icon{width:calc(var(--tumaet-ui-spacing, .25rem) * 3);height:calc(var(--tumaet-ui-spacing, .25rem) * 3);border-radius:50%;visibility:hidden}:host:has(.tumaet-ui-radio-button-input:checked) .tumaet-ui-radio-button-icon{visibility:visible}:host:has(.tumaet-ui-radio-button-input:hover:not(:disabled)) .tumaet-ui-radio-button-box:after{background-color:color-mix(in srgb,var(--tumaet-ui-text-color) 5%,transparent)}:host:has(.tumaet-ui-radio-button-input:focus-visible) .tumaet-ui-radio-button-box{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}@media(forced-colors:active){.tumaet-ui-radio-button-input{appearance:auto;opacity:1}.tumaet-ui-radio-button-box{display:none}}}\n"]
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
		checked: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "checked",
				required: false
			}]
		}],
		name: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "name",
				required: false
			}]
		}],
		inputId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "inputId",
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
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		selected: [{
			type: i0.Output,
			args: ["selected"]
		}]
	}
});
export { TumAetUiRadioButtonComponent as t };

//# sourceMappingURL=radio-button-fisRvv8-.mjs.map