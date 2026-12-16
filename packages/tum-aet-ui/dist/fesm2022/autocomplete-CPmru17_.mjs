import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import { t as TumAetUiChipComponent } from "./tumaet-ui-chip.component-oZdevcbf.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import { t as TUM_AET_UI_FORM_FIELD } from "./tumaet-ui-form-field.token-DvLv3qGF.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, TemplateRef, ViewContainerRef, booleanAttribute, computed, effect, forwardRef, inject, input, numberAttribute, output, signal, viewChild } from "@angular/core";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
import { DOCUMENT, NgTemplateOutlet } from "@angular/common";
import { TemplatePortal } from "@angular/cdk/portal";
let nextAutoCompleteId = 0;
var TumAetUiAutoCompleteComponent = class TumAetUiAutoCompleteComponent {
	overlayService = inject(TumAetUiOverlayService);
	viewContainerRef = inject(ViewContainerRef);
	destroyRef = inject(DestroyRef);
	document = inject(DOCUMENT);
	formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });
	suggestions = input([], ...ngDevMode ? [{ debugName: "suggestions" }] : /* istanbul ignore next */ []);
	optionLabel = input(...ngDevMode ? [void 0, { debugName: "optionLabel" }] : /* istanbul ignore next */ []);
	optionDisabled = input(...ngDevMode ? [void 0, { debugName: "optionDisabled" }] : /* istanbul ignore next */ []);
	optionTemplate = input(...ngDevMode ? [void 0, { debugName: "optionTemplate" }] : /* istanbul ignore next */ []);
	multiple = input(false, {
		...ngDevMode ? { debugName: "multiple" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	placeholder = input(...ngDevMode ? [void 0, { debugName: "placeholder" }] : /* istanbul ignore next */ []);
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	minLength = input(1, {
		...ngDevMode ? { debugName: "minLength" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	debounceMs = input(300, {
		...ngDevMode ? { debugName: "debounceMs" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	completeOnFocus = input(false, {
		...ngDevMode ? { debugName: "completeOnFocus" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	required = input(false, {
		...ngDevMode ? { debugName: "required" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	removeAriaLabel = input(...ngDevMode ? [void 0, { debugName: "removeAriaLabel" }] : /* istanbul ignore next */ []);
	emptyMessage = input(...ngDevMode ? [void 0, { debugName: "emptyMessage" }] : /* istanbul ignore next */ []);
	footerMessage = input(...ngDevMode ? [void 0, { debugName: "footerMessage" }] : /* istanbul ignore next */ []);
	searchRequested = output();
	optionSelected = output();
	optionRemoved = output();
	fallbackInputId = `tumaet-ui-autocomplete-${nextAutoCompleteId++}`;
	resolvedInputId = computed(() => this.formField?.explicitControlId() ?? this.inputId() ?? this.formField?.labelTargetId() ?? this.fallbackInputId, ...ngDevMode ? [{ debugName: "resolvedInputId" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => this.formField?.describedBy() ?? null, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	isInvalid = computed(() => this.formField?.invalid() ?? false, ...ngDevMode ? [{ debugName: "isInvalid" }] : /* istanbul ignore next */ []);
	listboxId = `tumaet-ui-autocomplete-listbox-${nextAutoCompleteId++}`;
	container = viewChild.required("container", ...ngDevMode ? [{ debugName: "container" }] : /* istanbul ignore next */ []);
	textInput = viewChild.required("textInput", ...ngDevMode ? [{ debugName: "textInput" }] : /* istanbul ignore next */ []);
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	overlayRef;
	selectedValues = signal([], ...ngDevMode ? [{ debugName: "selectedValues" }] : /* istanbul ignore next */ []);
	singleValue = signal(void 0, ...ngDevMode ? [{ debugName: "singleValue" }] : /* istanbul ignore next */ []);
	query = signal("", ...ngDevMode ? [{ debugName: "query" }] : /* istanbul ignore next */ []);
	isFocused = signal(false, ...ngDevMode ? [{ debugName: "isFocused" }] : /* istanbul ignore next */ []);
	hasSearched = signal(false, ...ngDevMode ? [{ debugName: "hasSearched" }] : /* istanbul ignore next */ []);
	activeIndex = signal(-1, ...ngDevMode ? [{ debugName: "activeIndex" }] : /* istanbul ignore next */ []);
	disabledByForm = signal(false, ...ngDevMode ? [{ debugName: "disabledByForm" }] : /* istanbul ignore next */ []);
	debounceTimer;
	onChangeCallback = () => {};
	onTouchedCallback = () => {};
	isDisabled = computed(() => this.disabled() || this.disabledByForm(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	labelKey = computed(() => this.optionLabel(), ...ngDevMode ? [{ debugName: "labelKey" }] : /* istanbul ignore next */ []);
	panelVisible = computed(() => this.isFocused() && this.hasSearched() && !this.isDisabled() && (this.query().length >= this.minLength() || this.completeOnFocus()), ...ngDevMode ? [{ debugName: "panelVisible" }] : /* istanbul ignore next */ []);
	activeOptionId = computed(() => this.panelVisible() && this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : void 0, ...ngDevMode ? [{ debugName: "activeOptionId" }] : /* istanbul ignore next */ []);
	inputPlaceholder = computed(() => this.multiple() && this.selectedValues().length > 0 ? void 0 : this.placeholder(), ...ngDevMode ? [{ debugName: "inputPlaceholder" }] : /* istanbul ignore next */ []);
	inputText = computed(() => {
		if (this.multiple()) return this.query();
		const value = this.singleValue();
		return value == void 0 ? "" : this.valueLabel(value);
	}, ...ngDevMode ? [{ debugName: "inputText" }] : /* istanbul ignore next */ []);
	constructor() {
		effect(() => {
			const ownId = this.inputId();
			if (ownId) this.formField?.adoptControlId(ownId);
		});
		this.destroyRef.onDestroy(() => {
			this.overlayRef?.dispose();
			if (this.debounceTimer) clearTimeout(this.debounceTimer);
		});
		effect(() => {
			if (this.panelVisible()) this.openPanel();
			else this.closePanel();
		});
		effect(() => {
			const optionCount = this.suggestions().length;
			if (this.activeIndex() >= optionCount) this.activeIndex.set(optionCount > 0 ? optionCount - 1 : -1);
		});
	}
	writeValue(value) {
		if (this.multiple()) this.selectedValues.set(Array.isArray(value) ? [...value] : value == void 0 ? [] : [value]);
		else this.singleValue.set(value ?? void 0);
	}
	registerOnChange(fn) {
		this.onChangeCallback = fn;
	}
	registerOnTouched(fn) {
		this.onTouchedCallback = fn;
	}
	setDisabledState(isDisabled) {
		this.disabledByForm.set(isDisabled);
	}
	clear() {
		this.selectedValues.set([]);
		this.singleValue.set(void 0);
		this.query.set("");
		this.hide();
		this.onChangeCallback(this.multiple() ? [] : void 0);
	}
	hide() {
		clearTimeout(this.debounceTimer);
		this.hasSearched.set(false);
		this.activeIndex.set(-1);
		this.closePanel();
	}
	isOptionDisabled(option) {
		const key = this.optionDisabled();
		return !!(key && option !== null && typeof option === "object" && option[key]);
	}
	valueLabel(value) {
		const key = this.labelKey();
		const raw = key && value !== null && typeof value === "object" ? value[key] : value;
		return this.toText(raw);
	}
	toText(value) {
		switch (typeof value) {
			case "string": return value;
			case "number":
			case "boolean":
			case "bigint": return String(value);
			default: return "";
		}
	}
	valuesMatch(a, b) {
		return Object.is(a, b) || a === b;
	}
	isAlreadySelected(option) {
		return this.selectedValues().some((value) => this.valuesMatch(value, option));
	}
	optionId(index) {
		return `${this.listboxId}-option-${index}`;
	}
	focusInput() {
		if (!this.isDisabled()) this.textInput().nativeElement.focus();
	}
	onFocus(event) {
		this.isFocused.set(true);
		if (this.completeOnFocus() && !this.isDisabled()) this.fireComplete(this.query(), event);
	}
	onBlur() {
		this.isFocused.set(false);
		this.onTouchedCallback();
	}
	onInput(event) {
		const value = event.target.value;
		this.query.set(value);
		this.activeIndex.set(-1);
		if (!this.multiple()) {
			const singleVal = value === "" ? void 0 : value;
			this.singleValue.set(singleVal);
			this.onChangeCallback(singleVal);
		}
		if (this.debounceTimer) clearTimeout(this.debounceTimer);
		if (value.length >= this.minLength()) this.debounceTimer = setTimeout(() => this.fireComplete(value, event), this.debounceMs());
		else if (this.completeOnFocus()) this.fireComplete(value, event);
		else this.hasSearched.set(false);
	}
	fireComplete(query, originalEvent) {
		this.searchRequested.emit({
			originalEvent,
			query
		});
		this.hasSearched.set(true);
	}
	onInputKeydown(event) {
		const count = this.suggestions().length;
		switch (event.key) {
			case "ArrowDown":
				if (this.panelVisible() && count > 0) {
					event.preventDefault();
					this.moveActive(1);
				}
				break;
			case "ArrowUp":
				if (this.panelVisible() && count > 0) {
					event.preventDefault();
					this.moveActive(-1);
				}
				break;
			case "Enter":
				if (this.panelVisible() && this.activeIndex() >= 0 && this.activeIndex() < count) {
					event.preventDefault();
					this.selectOption(this.suggestions()[this.activeIndex()], event);
				}
				break;
			case "Escape":
				if (this.panelVisible()) {
					event.stopPropagation();
					this.hasSearched.set(false);
				}
				break;
			case "Backspace": if (this.multiple() && this.query().length === 0 && this.selectedValues().length > 0) this.removeAt(this.selectedValues().length - 1, event);
		}
	}
	setActive(index) {
		if (this.isOptionDisabled(this.suggestions()[index])) return;
		this.activeIndex.set(index);
		this.document.getElementById(this.optionId(index))?.scrollIntoView?.({ block: "nearest" });
	}
	selectOption(option, event) {
		if (this.isDisabled() || this.isOptionDisabled(option)) return;
		if (this.multiple()) {
			if (!this.isAlreadySelected(option)) {
				const next = [...this.selectedValues(), option];
				this.selectedValues.set(next);
				this.onChangeCallback(next);
				this.optionSelected.emit({
					originalEvent: event,
					value: option
				});
			}
		} else {
			this.singleValue.set(option);
			this.onChangeCallback(option);
			this.optionSelected.emit({
				originalEvent: event,
				value: option
			});
		}
		this.clearInput();
		this.focusInput();
	}
	removeAt(index, event) {
		const current = this.selectedValues();
		if (index < 0 || index >= current.length) return;
		const removed = current[index];
		const next = current.filter((_, i) => i !== index);
		this.selectedValues.set(next);
		this.onChangeCallback(next);
		this.optionRemoved.emit({
			originalEvent: event,
			value: removed
		});
		this.focusInput();
	}
	clearInput() {
		this.query.set("");
		this.hide();
	}
	moveActive(direction) {
		const options = this.suggestions();
		const current = this.activeIndex();
		let index = current < 0 ? direction === 1 ? 0 : options.length - 1 : current + direction;
		while (index >= 0 && index < options.length) {
			if (!this.isOptionDisabled(options[index])) {
				this.setActive(index);
				return;
			}
			index += direction;
		}
	}
	openPanel() {
		if (this.overlayRef) return;
		const origin = this.container();
		this.overlayRef = this.overlayService.createConnectedOverlay(origin, "bottom", { matchOriginWidth: true });
		this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
	}
	closePanel() {
		this.overlayRef?.dispose();
		this.overlayRef = void 0;
	}
	optionClasses(option, index) {
		const base = "tumaet-ui-autocomplete-option tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:px-3 tumaet:py-2";
		const active = this.activeIndex() === index;
		if (this.isOptionDisabled(option)) return `${base} tumaet:cursor-not-allowed tumaet:text-disabled`;
		if (this.isAlreadySelected(option)) return `${base} tumaet:text-highlight ${active ? "tumaet:bg-highlight-focus-background" : "tumaet:bg-highlight-background"}`;
		return `${base} tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover${active ? " tumaet:bg-highlight-focus-background tumaet:text-highlight" : ""}`;
	}
	containerClasses() {
		let padding = "tumaet:py-2 tumaet:px-3";
		if (this.multiple()) padding = this.selectedValues().length > 0 ? "tumaet:p-1" : "tumaet:py-1 tumaet:px-3";
		const base = `tumaet-ui-autocomplete-container tumaet:box-border tumaet:flex tumaet:w-full tumaet:cursor-text tumaet:flex-wrap tumaet:items-center tumaet:gap-1 tumaet:rounded-md tumaet:border tumaet:text-base tumaet:transition-colors tumaet:focus-within:outline tumaet:focus-within:outline-2 tumaet:focus-within:outline-focus tumaet:focus-within:outline-offset-2 ${padding}`;
		let state;
		if (this.isDisabled()) state = "tumaet:bg-disabled-background tumaet:text-disabled tumaet:border-control-border";
		else if (this.isInvalid()) state = "tumaet:bg-control-background tumaet:text-text tumaet:border-state-danger";
		else if (this.isFocused()) state = "tumaet:bg-control-background tumaet:text-text tumaet:border-focus";
		else state = "tumaet:bg-control-background tumaet:text-text tumaet:border-control-border tumaet:hover:border-control-border-hover";
		return `${base} ${state}`;
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiAutoCompleteComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiAutoCompleteComponent,
		isStandalone: true,
		selector: "tumaet-ui-autocomplete",
		inputs: {
			suggestions: {
				classPropertyName: "suggestions",
				publicName: "suggestions",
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
			optionDisabled: {
				classPropertyName: "optionDisabled",
				publicName: "optionDisabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			optionTemplate: {
				classPropertyName: "optionTemplate",
				publicName: "optionTemplate",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			multiple: {
				classPropertyName: "multiple",
				publicName: "multiple",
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
			minLength: {
				classPropertyName: "minLength",
				publicName: "minLength",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			debounceMs: {
				classPropertyName: "debounceMs",
				publicName: "debounceMs",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			completeOnFocus: {
				classPropertyName: "completeOnFocus",
				publicName: "completeOnFocus",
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
			required: {
				classPropertyName: "required",
				publicName: "required",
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
			removeAriaLabel: {
				classPropertyName: "removeAriaLabel",
				publicName: "removeAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			emptyMessage: {
				classPropertyName: "emptyMessage",
				publicName: "emptyMessage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			footerMessage: {
				classPropertyName: "footerMessage",
				publicName: "footerMessage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			searchRequested: "searchRequested",
			optionSelected: "optionSelected",
			optionRemoved: "optionRemoved"
		},
		host: { classAttribute: "tumaet-ui-autocomplete" },
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiAutoCompleteComponent),
			multi: true
		}],
		viewQueries: [
			{
				propertyName: "container",
				first: true,
				predicate: ["container"],
				descendants: true,
				isSignal: true
			},
			{
				propertyName: "textInput",
				first: true,
				predicate: ["textInput"],
				descendants: true,
				isSignal: true
			},
			{
				propertyName: "panel",
				first: true,
				predicate: ["panel"],
				descendants: true,
				read: TemplateRef,
				isSignal: true
			}
		],
		ngImport: i0,
		template: "<div #container [class]=\"containerClasses()\" (click)=\"focusInput()\">\n    @if (multiple()) {\n        @for (value of selectedValues(); track $index; let i = $index) {\n            <tumaet-ui-chip\n                size=\"small\"\n                [label]=\"valueLabel(value)\"\n                [removable]=\"!isDisabled()\"\n                [removeAriaLabel]=\"removeAriaLabel() ?? ('tumAetUi.autocomplete.remove' | tumAetUiTranslate)\"\n                (removed)=\"removeAt(i, $event)\"\n            />\n        }\n    }\n    <input\n        #textInput\n        type=\"text\"\n        role=\"combobox\"\n        [id]=\"resolvedInputId()\"\n        [attr.name]=\"name()\"\n        class=\"tumaet-ui-autocomplete-input tumaet:min-w-16 tumaet:flex-1 tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-base tumaet:text-inherit tumaet:outline-none tumaet:placeholder:text-muted\"\n        [value]=\"inputText()\"\n        [attr.placeholder]=\"inputPlaceholder()\"\n        [disabled]=\"isDisabled()\"\n        autocomplete=\"off\"\n        aria-autocomplete=\"list\"\n        [attr.aria-expanded]=\"panelVisible() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"panelVisible() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"activeOptionId()\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (input)=\"onInput($event)\"\n        (focus)=\"onFocus($event)\"\n        (blur)=\"onBlur()\"\n        (keydown)=\"onInputKeydown($event)\"\n    />\n</div>\n\n<ng-template #panel>\n    <div\n        class=\"tumaet-ui-autocomplete-panel tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            [attr.aria-label]=\"ariaLabel()\"\n            [attr.aria-multiselectable]=\"multiple() ? 'true' : null\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1\"\n        >\n            @for (option of suggestions(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.aria-selected]=\"isAlreadySelected(option) ? 'true' : 'false'\"\n                    [attr.aria-disabled]=\"isOptionDisabled(option) ? 'true' : null\"\n                    [class]=\"optionClasses(option, i)\"\n                    (mousedown)=\"$event.preventDefault()\"\n                    (click)=\"selectOption(option, $event)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    @if (optionTemplate(); as template) {\n                        <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option }\" />\n                    } @else {\n                        <span class=\"tumaet:flex-1 tumaet:truncate\">{{ valueLabel(option) }}</span>\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ emptyMessage() ?? ('tumAetUi.autocomplete.empty' | tumAetUiTranslate) }}\n                </li>\n            }\n        </ul>\n        @if (footerMessage(); as message) {\n            <div class=\"tumaet-ui-autocomplete-footer tumaet:border-t tumaet:border-border tumaet:px-3 tumaet:py-2 tumaet:text-sm tumaet:text-muted\" role=\"status\">\n                {{ message }}\n            </div>\n        }\n    </div>\n</ng-template>\n",
		styles: ["@layer tumaet-ui{:host{display:block;max-width:100%}}\n"],
		dependencies: [
			{
				kind: "component",
				type: TumAetUiChipComponent,
				selector: "tumaet-ui-chip",
				inputs: [
					"label",
					"removable",
					"size",
					"removeAriaLabel"
				],
				outputs: ["removed"]
			},
			{
				kind: "directive",
				type: NgTemplateOutlet,
				selector: "[ngTemplateOutlet]",
				inputs: [
					"ngTemplateOutletContext",
					"ngTemplateOutlet",
					"ngTemplateOutletInjector"
				]
			},
			{
				kind: "pipe",
				type: TumAetUiTranslatePipe,
				name: "tumAetUiTranslate"
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiAutoCompleteComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-autocomplete",
			imports: [
				TumAetUiChipComponent,
				TumAetUiTranslatePipe,
				NgTemplateOutlet
			],
			host: { class: "tumaet-ui-autocomplete" },
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiAutoCompleteComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div #container [class]=\"containerClasses()\" (click)=\"focusInput()\">\n    @if (multiple()) {\n        @for (value of selectedValues(); track $index; let i = $index) {\n            <tumaet-ui-chip\n                size=\"small\"\n                [label]=\"valueLabel(value)\"\n                [removable]=\"!isDisabled()\"\n                [removeAriaLabel]=\"removeAriaLabel() ?? ('tumAetUi.autocomplete.remove' | tumAetUiTranslate)\"\n                (removed)=\"removeAt(i, $event)\"\n            />\n        }\n    }\n    <input\n        #textInput\n        type=\"text\"\n        role=\"combobox\"\n        [id]=\"resolvedInputId()\"\n        [attr.name]=\"name()\"\n        class=\"tumaet-ui-autocomplete-input tumaet:min-w-16 tumaet:flex-1 tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-base tumaet:text-inherit tumaet:outline-none tumaet:placeholder:text-muted\"\n        [value]=\"inputText()\"\n        [attr.placeholder]=\"inputPlaceholder()\"\n        [disabled]=\"isDisabled()\"\n        autocomplete=\"off\"\n        aria-autocomplete=\"list\"\n        [attr.aria-expanded]=\"panelVisible() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"panelVisible() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"activeOptionId()\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (input)=\"onInput($event)\"\n        (focus)=\"onFocus($event)\"\n        (blur)=\"onBlur()\"\n        (keydown)=\"onInputKeydown($event)\"\n    />\n</div>\n\n<ng-template #panel>\n    <div\n        class=\"tumaet-ui-autocomplete-panel tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            [attr.aria-label]=\"ariaLabel()\"\n            [attr.aria-multiselectable]=\"multiple() ? 'true' : null\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1\"\n        >\n            @for (option of suggestions(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.aria-selected]=\"isAlreadySelected(option) ? 'true' : 'false'\"\n                    [attr.aria-disabled]=\"isOptionDisabled(option) ? 'true' : null\"\n                    [class]=\"optionClasses(option, i)\"\n                    (mousedown)=\"$event.preventDefault()\"\n                    (click)=\"selectOption(option, $event)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    @if (optionTemplate(); as template) {\n                        <ng-container [ngTemplateOutlet]=\"template\" [ngTemplateOutletContext]=\"{ $implicit: option }\" />\n                    } @else {\n                        <span class=\"tumaet:flex-1 tumaet:truncate\">{{ valueLabel(option) }}</span>\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ emptyMessage() ?? ('tumAetUi.autocomplete.empty' | tumAetUiTranslate) }}\n                </li>\n            }\n        </ul>\n        @if (footerMessage(); as message) {\n            <div class=\"tumaet-ui-autocomplete-footer tumaet:border-t tumaet:border-border tumaet:px-3 tumaet:py-2 tumaet:text-sm tumaet:text-muted\" role=\"status\">\n                {{ message }}\n            </div>\n        }\n    </div>\n</ng-template>\n",
			styles: ["@layer tumaet-ui{:host{display:block;max-width:100%}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		suggestions: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "suggestions",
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
		optionDisabled: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "optionDisabled",
				required: false
			}]
		}],
		optionTemplate: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "optionTemplate",
				required: false
			}]
		}],
		multiple: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "multiple",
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
		minLength: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "minLength",
				required: false
			}]
		}],
		debounceMs: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "debounceMs",
				required: false
			}]
		}],
		completeOnFocus: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "completeOnFocus",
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
		required: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "required",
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
		removeAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "removeAriaLabel",
				required: false
			}]
		}],
		emptyMessage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "emptyMessage",
				required: false
			}]
		}],
		footerMessage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "footerMessage",
				required: false
			}]
		}],
		searchRequested: [{
			type: i0.Output,
			args: ["searchRequested"]
		}],
		optionSelected: [{
			type: i0.Output,
			args: ["optionSelected"]
		}],
		optionRemoved: [{
			type: i0.Output,
			args: ["optionRemoved"]
		}],
		container: [{
			type: i0.ViewChild,
			args: ["container", { isSignal: true }]
		}],
		textInput: [{
			type: i0.ViewChild,
			args: ["textInput", { isSignal: true }]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}]
	}
});
export { TumAetUiAutoCompleteComponent as t };

//# sourceMappingURL=autocomplete-CPmru17_.mjs.map