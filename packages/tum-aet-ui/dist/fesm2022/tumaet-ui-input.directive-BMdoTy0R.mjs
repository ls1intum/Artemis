import { t as TUM_AET_UI_FORM_FIELD } from "./tumaet-ui-form-field.token-DvLv3qGF.mjs";
import * as i0 from "@angular/core";
import { Directive, ElementRef, booleanAttribute, computed, effect, inject, input } from "@angular/core";
const INPUT_BASE = "tumaet-ui-input tumaet:box-border tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:bg-control-background tumaet:text-text tumaet:shadow-xs tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2 tumaet:transition-colors tumaet:duration-200 tumaet:placeholder:text-muted tumaet:disabled:opacity-100 tumaet:disabled:bg-disabled-background tumaet:disabled:text-disabled";
const INPUT_BORDER = "tumaet:border-control-border tumaet:enabled:hover:border-control-border-hover tumaet:enabled:focus:border-focus";
const INPUT_BORDER_INVALID = "tumaet:border-state-danger";
const INPUT_SIZE = {
	small: "tumaet:text-sm tumaet:px-2.5 tumaet:py-1.5",
	large: "tumaet:text-lg tumaet:px-3.5 tumaet:py-2.5"
};
const INPUT_SIZE_NORMAL = "tumaet:text-base tumaet:px-3 tumaet:py-2";
function tumAetUiInputClasses(options) {
	const size = options.size ? INPUT_SIZE[options.size] : INPUT_SIZE_NORMAL;
	const border = options.invalid ? INPUT_BORDER_INVALID : INPUT_BORDER;
	return `${INPUT_BASE} ${size} ${border}`;
}
let nextInputId = 0;
var TumAetUiInputDirective = class TumAetUiInputDirective {
	elementRef = inject(ElementRef);
	formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });
	tumAetUiInputSize = input(void 0, ...ngDevMode ? [{ debugName: "tumAetUiInputSize" }] : /* istanbul ignore next */ []);
	tumAetUiInputInvalid = input(false, {
		...ngDevMode ? { debugName: "tumAetUiInputInvalid" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	tumAetUiInputId = input(...ngDevMode ? [void 0, { debugName: "tumAetUiInputId" }] : /* istanbul ignore next */ []);
	tumAetUiInputDescribedBy = input(...ngDevMode ? [void 0, { debugName: "tumAetUiInputDescribedBy" }] : /* istanbul ignore next */ []);
	staticId = this.elementRef.nativeElement.getAttribute("id");
	staticDescribedBy = this.elementRef.nativeElement.getAttribute("aria-describedby");
	fallbackId = `tumaet-ui-input-${nextInputId++}`;
	ownId = computed(() => this.tumAetUiInputId() ?? this.staticId ?? void 0, ...ngDevMode ? [{ debugName: "ownId" }] : /* istanbul ignore next */ []);
	controlId = computed(() => this.formField?.explicitControlId() ?? this.ownId() ?? this.formField?.labelTargetId() ?? this.fallbackId, ...ngDevMode ? [{ debugName: "controlId" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => {
		const ids = [
			this.tumAetUiInputDescribedBy(),
			this.staticDescribedBy,
			this.formField?.describedBy()
		].filter(Boolean);
		return ids.length ? ids.join(" ") : null;
	}, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	isInvalid = computed(() => this.tumAetUiInputInvalid() || (this.formField?.invalid() ?? false), ...ngDevMode ? [{ debugName: "isInvalid" }] : /* istanbul ignore next */ []);
	hostClasses = computed(() => tumAetUiInputClasses({
		size: this.tumAetUiInputSize(),
		invalid: this.isInvalid()
	}), ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	constructor() {
		effect(() => {
			const ownId = this.ownId();
			if (ownId) this.formField?.adoptControlId(ownId);
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiInputDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiInputDirective,
		isStandalone: true,
		selector: "input[tumAetUiInput], textarea[tumAetUiInput], textarea[tumAetUiTextarea]",
		inputs: {
			tumAetUiInputSize: {
				classPropertyName: "tumAetUiInputSize",
				publicName: "tumAetUiInputSize",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			tumAetUiInputInvalid: {
				classPropertyName: "tumAetUiInputInvalid",
				publicName: "tumAetUiInputInvalid",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			tumAetUiInputId: {
				classPropertyName: "tumAetUiInputId",
				publicName: "tumAetUiInputId",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			tumAetUiInputDescribedBy: {
				classPropertyName: "tumAetUiInputDescribedBy",
				publicName: "tumAetUiInputDescribedBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { properties: {
			"class": "hostClasses()",
			"attr.id": "controlId()",
			"attr.aria-describedby": "describedBy()",
			"attr.aria-invalid": "isInvalid() || null"
		} },
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiInputDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "input[tumAetUiInput], textarea[tumAetUiInput], textarea[tumAetUiTextarea]",
			host: {
				"[class]": "hostClasses()",
				"[attr.id]": "controlId()",
				"[attr.aria-describedby]": "describedBy()",
				"[attr.aria-invalid]": "isInvalid() || null"
			}
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		tumAetUiInputSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiInputSize",
				required: false
			}]
		}],
		tumAetUiInputInvalid: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiInputInvalid",
				required: false
			}]
		}],
		tumAetUiInputId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiInputId",
				required: false
			}]
		}],
		tumAetUiInputDescribedBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiInputDescribedBy",
				required: false
			}]
		}]
	}
});
export { TumAetUiInputDirective as t };

//# sourceMappingURL=tumaet-ui-input.directive-BMdoTy0R.mjs.map