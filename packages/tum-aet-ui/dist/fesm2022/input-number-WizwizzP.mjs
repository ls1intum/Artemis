import { t as TumAetUiInputDirective } from "./tumaet-ui-input.directive-BMdoTy0R.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, booleanAttribute, computed, forwardRef, input, linkedSignal, numberAttribute, signal, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faChevronDown, faChevronUp } from "@fortawesome/free-solid-svg-icons";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
var TumAetUiInputNumberComponent = class TumAetUiInputNumberComponent {
	min = input(...ngDevMode ? [void 0, { debugName: "min" }] : /* istanbul ignore next */ []);
	max = input(...ngDevMode ? [void 0, { debugName: "max" }] : /* istanbul ignore next */ []);
	step = input(1, {
		...ngDevMode ? { debugName: "step" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	snapToStep = input(false, {
		...ngDevMode ? { debugName: "snapToStep" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showButtons = input(false, {
		...ngDevMode ? { debugName: "showButtons" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	prefix = input(...ngDevMode ? [void 0, { debugName: "prefix" }] : /* istanbul ignore next */ []);
	suffix = input(...ngDevMode ? [void 0, { debugName: "suffix" }] : /* istanbul ignore next */ []);
	placeholder = input(...ngDevMode ? [void 0, { debugName: "placeholder" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	invalid = input(false, {
		...ngDevMode ? { debugName: "invalid" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	fluid = input(false, {
		...ngDevMode ? { debugName: "fluid" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	useGrouping = input(true, {
		...ngDevMode ? { debugName: "useGrouping" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	maxFractionDigits = input(0, {
		...ngDevMode ? { debugName: "maxFractionDigits" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	locale = input(...ngDevMode ? [void 0, { debugName: "locale" }] : /* istanbul ignore next */ []);
	acceptedDecimalSeparators = input([], ...ngDevMode ? [{ debugName: "acceptedDecimalSeparators" }] : /* istanbul ignore next */ []);
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(...ngDevMode ? [void 0, { debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	inputRef = viewChild.required("inputEl", ...ngDevMode ? [{ debugName: "inputRef" }] : /* istanbul ignore next */ []);
	cvaValue = signal(void 0, ...ngDevMode ? [{ debugName: "cvaValue" }] : /* istanbul ignore next */ []);
	cvaDisabled = signal(false, ...ngDevMode ? [{ debugName: "cvaDisabled" }] : /* istanbul ignore next */ []);
	isDisabled = computed(() => this.disabled() || this.cvaDisabled(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	faChevronUp = faChevronUp;
	faChevronDown = faChevronDown;
	numberFormatter = computed(() => new Intl.NumberFormat(this.locale(), {
		useGrouping: this.useGrouping(),
		maximumFractionDigits: this.maxFractionDigits()
	}), ...ngDevMode ? [{ debugName: "numberFormatter" }] : /* istanbul ignore next */ []);
	localeNumberSyntax = computed(() => this.createLocaleNumberSyntax(), ...ngDevMode ? [{ debugName: "localeNumberSyntax" }] : /* istanbul ignore next */ []);
	formattedValue = computed(() => this.format(this.cvaValue()), ...ngDevMode ? [{ debugName: "formattedValue" }] : /* istanbul ignore next */ []);
	displayText = linkedSignal(() => this.formattedValue(), ...ngDevMode ? [{ debugName: "displayText" }] : /* istanbul ignore next */ []);
	ariaValueNow = computed(() => this.cvaValue(), ...ngDevMode ? [{ debugName: "ariaValueNow" }] : /* istanbul ignore next */ []);
	ariaValueText = computed(() => this.formattedValue() || null, ...ngDevMode ? [{ debugName: "ariaValueText" }] : /* istanbul ignore next */ []);
	onModelChange = () => {};
	onModelTouched = () => {};
	format(value) {
		if (value === void 0 || value === null || Number.isNaN(value)) return "";
		const formatted = this.numberFormatter().format(value);
		return `${this.prefix() ?? ""}${formatted}${this.suffix() ?? ""}`;
	}
	createLocaleNumberSyntax() {
		const formatter = new Intl.NumberFormat(this.locale(), {
			useGrouping: true,
			maximumFractionDigits: 0
		});
		const digitBySymbol = /* @__PURE__ */ new Map();
		for (let digit = 0; digit <= 9; digit++) {
			const localizedDigit = formatter.formatToParts(digit).filter((part) => part.type === "integer").map((part) => part.value).join("");
			const asciiDigit = String(digit);
			digitBySymbol.set(asciiDigit, asciiDigit);
			digitBySymbol.set(localizedDigit, asciiDigit);
		}
		const digitSymbols = [...digitBySymbol.keys()].sort((left, right) => right.length - left.length);
		const groupSeparators = [...new Set(formatter.formatToParts(123456789).filter((part) => part.type === "group").map((part) => part.value))].sort((left, right) => right.length - left.length);
		const minusSigns = [.../* @__PURE__ */ new Set(["-", ...formatter.formatToParts(-1).filter((part) => part.type === "minusSign").map((part) => part.value)])].sort((left, right) => right.length - left.length);
		return {
			digitBySymbol,
			digitSymbols,
			groupSeparators,
			decimalSeparators: [.../* @__PURE__ */ new Set([...new Intl.NumberFormat(this.locale(), { minimumFractionDigits: 1 }).formatToParts(1.1).filter((part) => part.type === "decimal").map((part) => part.value), ...this.acceptedDecimalSeparators()])].sort((left, right) => right.length - left.length),
			minusSigns
		};
	}
	stripAffixes(text) {
		let body = text;
		const prefix = this.prefix();
		const suffix = this.suffix();
		if (prefix && body.startsWith(prefix)) body = body.slice(prefix.length);
		if (suffix && body.endsWith(suffix)) body = body.slice(0, body.length - suffix.length);
		return body;
	}
	parse(text) {
		const body = this.stripAffixes(text);
		const syntax = this.localeNumberSyntax();
		const maxFractionDigits = this.maxFractionDigits();
		let integerDigits = "";
		let fractionDigits = "";
		let negative = false;
		let inFraction = false;
		for (let index = 0; index < body.length;) {
			const digit = this.matchAt(body, index, syntax.digitSymbols);
			if (digit) {
				if (inFraction) {
					if (fractionDigits.length < maxFractionDigits) fractionDigits += syntax.digitBySymbol.get(digit);
				} else integerDigits += syntax.digitBySymbol.get(digit);
				index += digit.length;
				continue;
			}
			const minusSign = this.matchAt(body, index, syntax.minusSigns);
			if (minusSign) {
				negative ||= integerDigits.length === 0;
				index += minusSign.length;
				continue;
			}
			if (maxFractionDigits > 0 && !inFraction) {
				const decimalSeparator = this.matchAt(body, index, syntax.decimalSeparators);
				if (decimalSeparator) {
					inFraction = true;
					index += decimalSeparator.length;
					continue;
				}
			}
			const groupSeparator = this.matchAt(body, index, syntax.groupSeparators);
			index += groupSeparator?.length ?? (body.codePointAt(index) > 65535 ? 2 : 1);
		}
		if (integerDigits === "" && fractionDigits === "") return;
		const parsed = Number.parseFloat(`${negative ? "-" : ""}${integerDigits || "0"}.${fractionDigits || "0"}`);
		return Number.isNaN(parsed) ? void 0 : parsed;
	}
	fractionEntryInProgress(text) {
		if (this.maxFractionDigits() === 0) return false;
		const body = this.stripAffixes(text);
		const syntax = this.localeNumberSyntax();
		for (let index = 0; index < body.length;) {
			const decimalSeparator = this.matchAt(body, index, syntax.decimalSeparators);
			if (decimalSeparator) {
				const fraction = this.toAsciiDigits(body.slice(index + decimalSeparator.length));
				return fraction === "" || fraction.endsWith("0");
			}
			index += body.codePointAt(index) > 65535 ? 2 : 1;
		}
		return false;
	}
	clamp(value) {
		const min = this.min();
		const max = this.max();
		let clamped = value;
		if (min !== void 0 && clamped < min) clamped = min;
		if (max !== void 0 && clamped > max) clamped = max;
		return clamped;
	}
	matchAt(text, index, candidates) {
		return candidates.find((candidate) => candidate.length > 0 && text.startsWith(candidate, index));
	}
	toAsciiDigits(text) {
		const syntax = this.localeNumberSyntax();
		let digits = "";
		for (let index = 0; index < text.length;) {
			const digit = this.matchAt(text, index, syntax.digitSymbols);
			if (digit) {
				digits += syntax.digitBySymbol.get(digit);
				index += digit.length;
				continue;
			}
			index += text.codePointAt(index) > 65535 ? 2 : 1;
		}
		return digits;
	}
	digitCount(text) {
		const digitSymbols = this.localeNumberSyntax().digitSymbols;
		let count = 0;
		for (let index = 0; index < text.length;) {
			const digit = this.matchAt(text, index, digitSymbols);
			if (digit) {
				count++;
				index += digit.length;
				continue;
			}
			index += text.codePointAt(index) > 65535 ? 2 : 1;
		}
		return count;
	}
	caretAfterDigits(text, digitCount) {
		const start = (this.prefix() ?? "").length;
		if (digitCount <= 0) return start;
		const end = text.length - (this.suffix() ?? "").length;
		const digitSymbols = this.localeNumberSyntax().digitSymbols;
		let seen = 0;
		for (let index = start; index < end;) {
			const digit = this.matchAt(text, index, digitSymbols);
			if (digit) {
				seen++;
				if (seen === digitCount) return index + digit.length;
			}
			index += digit?.length ?? (text.codePointAt(index) > 65535 ? 2 : 1);
		}
		return end;
	}
	onInput(event) {
		const el = event.target;
		const caret = el.selectionStart ?? el.value.length;
		const prefixLength = (this.prefix() ?? "").length;
		const digitsBeforeCaret = this.digitCount(el.value.slice(prefixLength, caret));
		const parsed = this.parse(el.value);
		this.cvaValue.set(parsed);
		this.onModelChange(parsed);
		const syntax = this.localeNumberSyntax();
		if (parsed === void 0 && syntax.minusSigns.some((minusSign) => el.value.includes(minusSign)) && this.digitCount(el.value) === 0) {
			this.displayText.set(el.value);
			return;
		}
		if (this.fractionEntryInProgress(el.value)) {
			this.displayText.set(el.value);
			return;
		}
		const formatted = this.format(parsed);
		this.displayText.set(formatted);
		el.value = formatted;
		const nextCaret = this.caretAfterDigits(formatted, digitsBeforeCaret);
		el.setSelectionRange(nextCaret, nextCaret);
	}
	steppedValue(base, delta) {
		const step = Math.abs(delta);
		if (!this.snapToStep() || step === 0) return base + delta;
		const gridPosition = base / step;
		if (Math.abs(gridPosition - Math.round(gridPosition)) < 1e-9) return base + delta;
		return (delta > 0 ? Math.ceil(gridPosition) : Math.floor(gridPosition)) * step;
	}
	onStep(delta) {
		if (this.isDisabled()) return;
		const base = this.cvaValue() ?? 0;
		const stepped = Number(this.steppedValue(base, delta).toFixed(this.maxFractionDigits()));
		const next = this.clamp(stepped);
		this.cvaValue.set(next);
		this.displayText.set(this.format(next));
		this.onModelChange(next);
		this.inputRef().nativeElement.focus();
	}
	onKeydown(event) {
		if (event.key === "ArrowUp") {
			event.preventDefault();
			this.onStep(this.step());
		} else if (event.key === "ArrowDown") {
			event.preventDefault();
			this.onStep(-this.step());
		}
	}
	onBlurHandler() {
		const value = this.cvaValue();
		if (value !== void 0) {
			const clamped = this.clamp(value);
			if (clamped !== value) {
				this.cvaValue.set(clamped);
				this.onModelChange(clamped);
			}
		}
		this.displayText.set(this.format(this.cvaValue()));
		this.onModelTouched();
	}
	writeValue(value) {
		this.cvaValue.set(value ?? void 0);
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
		type: TumAetUiInputNumberComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiInputNumberComponent,
		isStandalone: true,
		selector: "tumaet-ui-input-number",
		inputs: {
			min: {
				classPropertyName: "min",
				publicName: "min",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			max: {
				classPropertyName: "max",
				publicName: "max",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			step: {
				classPropertyName: "step",
				publicName: "step",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			snapToStep: {
				classPropertyName: "snapToStep",
				publicName: "snapToStep",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showButtons: {
				classPropertyName: "showButtons",
				publicName: "showButtons",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			prefix: {
				classPropertyName: "prefix",
				publicName: "prefix",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			suffix: {
				classPropertyName: "suffix",
				publicName: "suffix",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			placeholder: {
				classPropertyName: "placeholder",
				publicName: "placeholder",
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
			invalid: {
				classPropertyName: "invalid",
				publicName: "invalid",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			fluid: {
				classPropertyName: "fluid",
				publicName: "fluid",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			useGrouping: {
				classPropertyName: "useGrouping",
				publicName: "useGrouping",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			maxFractionDigits: {
				classPropertyName: "maxFractionDigits",
				publicName: "maxFractionDigits",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			locale: {
				classPropertyName: "locale",
				publicName: "locale",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			acceptedDecimalSeparators: {
				classPropertyName: "acceptedDecimalSeparators",
				publicName: "acceptedDecimalSeparators",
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
			name: {
				classPropertyName: "name",
				publicName: "name",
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
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaDescribedBy: {
				classPropertyName: "ariaDescribedBy",
				publicName: "ariaDescribedBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			properties: {
				"class.tumaet-ui-input-number-fluid": "fluid()",
				"class.tumaet-ui-input-number-buttons": "showButtons()"
			},
			classAttribute: "tumaet-ui-input-number"
		},
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiInputNumberComponent),
			multi: true
		}],
		viewQueries: [{
			propertyName: "inputRef",
			first: true,
			predicate: ["inputEl"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<input\n    #inputEl\n    tumAetUiInput\n    type=\"text\"\n    [attr.inputmode]=\"maxFractionDigits() > 0 ? 'decimal' : 'numeric'\"\n    class=\"tumaet-ui-input-number-input\"\n    role=\"spinbutton\"\n    [value]=\"displayText()\"\n    [tumAetUiInputId]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [attr.placeholder]=\"placeholder()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-labelledby]=\"ariaLabelledBy()\"\n    [tumAetUiInputDescribedBy]=\"ariaDescribedBy()\"\n    [attr.aria-valuenow]=\"ariaValueNow()\"\n    [attr.aria-valuemin]=\"min() ?? null\"\n    [attr.aria-valuemax]=\"max() ?? null\"\n    [attr.aria-valuetext]=\"ariaValueText()\"\n    [disabled]=\"isDisabled()\"\n    [tumAetUiInputInvalid]=\"invalid()\"\n    (input)=\"onInput($event)\"\n    (blur)=\"onBlurHandler()\"\n    (keydown)=\"onKeydown($event)\"\n/>\n@if (showButtons()) {\n    <span class=\"tumaet-ui-input-number-button-group\">\n        <button\n            type=\"button\"\n            tabindex=\"-1\"\n            aria-hidden=\"true\"\n            class=\"tumaet-ui-input-number-button tumaet-ui-input-number-increment tumaet:text-muted tumaet:hover:bg-hover-background tumaet:hover:text-text-hover\"\n            [disabled]=\"isDisabled()\"\n            (mousedown)=\"$event.preventDefault()\"\n            (click)=\"onStep(step())\"\n        >\n            <fa-icon [icon]=\"faChevronUp\" />\n        </button>\n        <button\n            type=\"button\"\n            tabindex=\"-1\"\n            aria-hidden=\"true\"\n            class=\"tumaet-ui-input-number-button tumaet-ui-input-number-decrement tumaet:text-muted tumaet:hover:bg-hover-background tumaet:hover:text-text-hover\"\n            [disabled]=\"isDisabled()\"\n            (mousedown)=\"$event.preventDefault()\"\n            (click)=\"onStep(-step())\"\n        >\n            <fa-icon [icon]=\"faChevronDown\" />\n        </button>\n    </span>\n}\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;position:relative}:host(.tumaet-ui-input-number-fluid){display:flex;width:100%}.tumaet-ui-input-number-input{flex:1 1 auto}:host(.tumaet-ui-input-number-fluid) .tumaet-ui-input-number-input{width:1%}:host(.tumaet-ui-input-number-buttons) .tumaet-ui-input-number-input{padding-inline-end:calc(var(--tumaet-ui-spacing) * 13)}.tumaet-ui-input-number-button-group{display:flex;flex-direction:column;position:absolute;inset-block-start:1px;inset-inline-end:1px;height:calc(100% - 2px);z-index:1}.tumaet-ui-input-number-button{display:flex;align-items:center;justify-content:center;flex:1 1 auto;width:calc(var(--tumaet-ui-spacing) * 10);padding:0;border:0;background:transparent;cursor:pointer;transition:background .2s,color .2s}.tumaet-ui-input-number-button:disabled{cursor:auto}.tumaet-ui-input-number-button fa-icon{display:flex;align-items:center;justify-content:center}.tumaet-ui-input-number-increment{border-start-end-radius:calc(var(--tumaet-ui-radius-md) - 1px)}.tumaet-ui-input-number-decrement{border-end-end-radius:calc(var(--tumaet-ui-radius-md) - 1px)}}\n"],
		dependencies: [{
			kind: "directive",
			type: TumAetUiInputDirective,
			selector: "input[tumAetUiInput], textarea[tumAetUiInput], textarea[tumAetUiTextarea]",
			inputs: [
				"tumAetUiInputSize",
				"tumAetUiInputInvalid",
				"tumAetUiInputId",
				"tumAetUiInputDescribedBy"
			]
		}, {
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
	type: TumAetUiInputNumberComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-input-number",
			imports: [TumAetUiInputDirective, FaIconComponent],
			host: {
				class: "tumaet-ui-input-number",
				"[class.tumaet-ui-input-number-fluid]": "fluid()",
				"[class.tumaet-ui-input-number-buttons]": "showButtons()"
			},
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiInputNumberComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<input\n    #inputEl\n    tumAetUiInput\n    type=\"text\"\n    [attr.inputmode]=\"maxFractionDigits() > 0 ? 'decimal' : 'numeric'\"\n    class=\"tumaet-ui-input-number-input\"\n    role=\"spinbutton\"\n    [value]=\"displayText()\"\n    [tumAetUiInputId]=\"inputId()\"\n    [attr.name]=\"name()\"\n    [attr.placeholder]=\"placeholder()\"\n    [attr.aria-label]=\"ariaLabel()\"\n    [attr.aria-labelledby]=\"ariaLabelledBy()\"\n    [tumAetUiInputDescribedBy]=\"ariaDescribedBy()\"\n    [attr.aria-valuenow]=\"ariaValueNow()\"\n    [attr.aria-valuemin]=\"min() ?? null\"\n    [attr.aria-valuemax]=\"max() ?? null\"\n    [attr.aria-valuetext]=\"ariaValueText()\"\n    [disabled]=\"isDisabled()\"\n    [tumAetUiInputInvalid]=\"invalid()\"\n    (input)=\"onInput($event)\"\n    (blur)=\"onBlurHandler()\"\n    (keydown)=\"onKeydown($event)\"\n/>\n@if (showButtons()) {\n    <span class=\"tumaet-ui-input-number-button-group\">\n        <button\n            type=\"button\"\n            tabindex=\"-1\"\n            aria-hidden=\"true\"\n            class=\"tumaet-ui-input-number-button tumaet-ui-input-number-increment tumaet:text-muted tumaet:hover:bg-hover-background tumaet:hover:text-text-hover\"\n            [disabled]=\"isDisabled()\"\n            (mousedown)=\"$event.preventDefault()\"\n            (click)=\"onStep(step())\"\n        >\n            <fa-icon [icon]=\"faChevronUp\" />\n        </button>\n        <button\n            type=\"button\"\n            tabindex=\"-1\"\n            aria-hidden=\"true\"\n            class=\"tumaet-ui-input-number-button tumaet-ui-input-number-decrement tumaet:text-muted tumaet:hover:bg-hover-background tumaet:hover:text-text-hover\"\n            [disabled]=\"isDisabled()\"\n            (mousedown)=\"$event.preventDefault()\"\n            (click)=\"onStep(-step())\"\n        >\n            <fa-icon [icon]=\"faChevronDown\" />\n        </button>\n    </span>\n}\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;position:relative}:host(.tumaet-ui-input-number-fluid){display:flex;width:100%}.tumaet-ui-input-number-input{flex:1 1 auto}:host(.tumaet-ui-input-number-fluid) .tumaet-ui-input-number-input{width:1%}:host(.tumaet-ui-input-number-buttons) .tumaet-ui-input-number-input{padding-inline-end:calc(var(--tumaet-ui-spacing) * 13)}.tumaet-ui-input-number-button-group{display:flex;flex-direction:column;position:absolute;inset-block-start:1px;inset-inline-end:1px;height:calc(100% - 2px);z-index:1}.tumaet-ui-input-number-button{display:flex;align-items:center;justify-content:center;flex:1 1 auto;width:calc(var(--tumaet-ui-spacing) * 10);padding:0;border:0;background:transparent;cursor:pointer;transition:background .2s,color .2s}.tumaet-ui-input-number-button:disabled{cursor:auto}.tumaet-ui-input-number-button fa-icon{display:flex;align-items:center;justify-content:center}.tumaet-ui-input-number-increment{border-start-end-radius:calc(var(--tumaet-ui-radius-md) - 1px)}.tumaet-ui-input-number-decrement{border-end-end-radius:calc(var(--tumaet-ui-radius-md) - 1px)}}\n"]
		}]
	}],
	propDecorators: {
		min: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "min",
				required: false
			}]
		}],
		max: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "max",
				required: false
			}]
		}],
		step: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "step",
				required: false
			}]
		}],
		snapToStep: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "snapToStep",
				required: false
			}]
		}],
		showButtons: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showButtons",
				required: false
			}]
		}],
		prefix: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "prefix",
				required: false
			}]
		}],
		suffix: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "suffix",
				required: false
			}]
		}],
		placeholder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "placeholder",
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
		invalid: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "invalid",
				required: false
			}]
		}],
		fluid: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "fluid",
				required: false
			}]
		}],
		useGrouping: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "useGrouping",
				required: false
			}]
		}],
		maxFractionDigits: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "maxFractionDigits",
				required: false
			}]
		}],
		locale: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "locale",
				required: false
			}]
		}],
		acceptedDecimalSeparators: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "acceptedDecimalSeparators",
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
		name: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "name",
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
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}],
		ariaDescribedBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaDescribedBy",
				required: false
			}]
		}],
		inputRef: [{
			type: i0.ViewChild,
			args: ["inputEl", { isSignal: true }]
		}]
	}
});
export { TumAetUiInputNumberComponent as t };

//# sourceMappingURL=input-number-WizwizzP.mjs.map