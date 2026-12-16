import { t as OptionControl } from "./option-control-BeNHpT0d.mjs";
import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import { t as TUM_AET_UI_FORM_FIELD } from "./tumaet-ui-form-field.token-DvLv3qGF.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, Injector, TemplateRef, ViewContainerRef, afterRenderEffect, booleanAttribute, computed, effect, forwardRef, inject, input, output, signal, viewChild } from "@angular/core";
import { FaIconComponent } from "@fortawesome/angular-fontawesome";
import { faCheck, faChevronDown, faXmark } from "@fortawesome/free-solid-svg-icons";
import { NG_VALUE_ACCESSOR } from "@angular/forms";
import { DOCUMENT } from "@angular/common";
import { TemplatePortal } from "@angular/cdk/portal";
import { ListKeyManager } from "@angular/cdk/a11y";
const TRIGGER_SIZE = {
	small: "tumaet:min-h-8 tumaet:py-1.5 tumaet:ps-2.5 tumaet:text-sm",
	default: "tumaet:min-h-10 tumaet:py-2 tumaet:ps-3 tumaet:text-base",
	large: "tumaet:min-h-12 tumaet:py-2.5 tumaet:ps-3.5 tumaet:text-lg"
};
let nextSelectId = 0;
const TYPEAHEAD_DEBOUNCE_MS = 500;
var TumAetUiSelectComponent = class TumAetUiSelectComponent extends OptionControl {
	overlayService = inject(TumAetUiOverlayService);
	viewContainerRef = inject(ViewContainerRef);
	destroyRef = inject(DestroyRef);
	document = inject(DOCUMENT);
	injector = inject(Injector);
	formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });
	matchTriggerWidth = input(true, {
		...ngDevMode ? { debugName: "matchTriggerWidth" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	showClear = input(false, {
		...ngDevMode ? { debugName: "showClear" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	optionIcon = input(...ngDevMode ? [void 0, { debugName: "optionIcon" }] : /* istanbul ignore next */ []);
	filter = input(false, {
		...ngDevMode ? { debugName: "filter" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	filterBy = input(...ngDevMode ? [void 0, { debugName: "filterBy" }] : /* istanbul ignore next */ []);
	filterPlaceholder = input(...ngDevMode ? [void 0, { debugName: "filterPlaceholder" }] : /* istanbul ignore next */ []);
	size = input(...ngDevMode ? [void 0, { debugName: "size" }] : /* istanbul ignore next */ []);
	inputId = input(...ngDevMode ? [void 0, { debugName: "inputId" }] : /* istanbul ignore next */ []);
	name = input(...ngDevMode ? [void 0, { debugName: "name" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	clearAriaLabel = input(...ngDevMode ? [void 0, { debugName: "clearAriaLabel" }] : /* istanbul ignore next */ []);
	emptyMessage = input(...ngDevMode ? [void 0, { debugName: "emptyMessage" }] : /* istanbul ignore next */ []);
	filterAriaLabel = input(...ngDevMode ? [void 0, { debugName: "filterAriaLabel" }] : /* istanbul ignore next */ []);
	selectionChange = output();
	faChevronDown = faChevronDown;
	faCheck = faCheck;
	faXmark = faXmark;
	fallbackInputId = `tumaet-ui-select-${nextSelectId++}`;
	resolvedInputId = computed(() => this.formField?.explicitControlId() ?? this.inputId() ?? this.formField?.labelTargetId() ?? this.fallbackInputId, ...ngDevMode ? [{ debugName: "resolvedInputId" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => this.formField?.describedBy() ?? null, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	isInvalid = computed(() => this.formField?.invalid() ?? false, ...ngDevMode ? [{ debugName: "isInvalid" }] : /* istanbul ignore next */ []);
	listboxId = `tumaet-ui-select-listbox-${nextSelectId++}`;
	trigger = viewChild.required("trigger", ...ngDevMode ? [{ debugName: "trigger" }] : /* istanbul ignore next */ []);
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	filterInput = viewChild("filterInput", ...ngDevMode ? [{ debugName: "filterInput" }] : /* istanbul ignore next */ []);
	overlayRef;
	isOpen = signal(false, ...ngDevMode ? [{ debugName: "isOpen" }] : /* istanbul ignore next */ []);
	activeIndex = signal(-1, ...ngDevMode ? [{ debugName: "activeIndex" }] : /* istanbul ignore next */ []);
	filterText = signal("", ...ngDevMode ? [{ debugName: "filterText" }] : /* istanbul ignore next */ []);
	selectedValue = signal(void 0, ...ngDevMode ? [{ debugName: "selectedValue" }] : /* istanbul ignore next */ []);
	disabledByForm = signal(false, ...ngDevMode ? [{ debugName: "disabledByForm" }] : /* istanbul ignore next */ []);
	onChangeCallback = () => {};
	onTouchedCallback = () => {};
	isDisabled = computed(() => this.disabled() || this.disabledByForm(), ...ngDevMode ? [{ debugName: "isDisabled" }] : /* istanbul ignore next */ []);
	selectedOption = computed(() => {
		const current = this.selectedValue();
		if (current === void 0 || current === null) return;
		return this.options().find((option) => this.valuesMatch(this.resolveValue(option), current));
	}, ...ngDevMode ? [{ debugName: "selectedOption" }] : /* istanbul ignore next */ []);
	isFiltering = computed(() => this.filter() && this.filterText().trim().length > 0, ...ngDevMode ? [{ debugName: "isFiltering" }] : /* istanbul ignore next */ []);
	visibleOptions = computed(() => {
		if (!this.isFiltering()) return this.options();
		const query = this.filterText().trim().toLocaleLowerCase();
		return this.options().filter((option) => this.filterFields(option).some((field) => field.toLocaleLowerCase().includes(query)));
	}, ...ngDevMode ? [{ debugName: "visibleOptions" }] : /* istanbul ignore next */ []);
	hasSelection = computed(() => this.selectedOption() !== void 0, ...ngDevMode ? [{ debugName: "hasSelection" }] : /* istanbul ignore next */ []);
	displayLabel = computed(() => {
		const option = this.selectedOption();
		return option !== void 0 ? this.label(option) : this.placeholder() ?? "";
	}, ...ngDevMode ? [{ debugName: "displayLabel" }] : /* istanbul ignore next */ []);
	showClearButton = computed(() => this.showClear() && this.hasSelection() && !this.isDisabled(), ...ngDevMode ? [{ debugName: "showClearButton" }] : /* istanbul ignore next */ []);
	triggerClasses = computed(() => `${this.buildTriggerClasses()} ${this.showClearButton() ? "tumaet:pe-17" : "tumaet:pe-10"}`, ...ngDevMode ? [{ debugName: "triggerClasses" }] : /* istanbul ignore next */ []);
	activeOptionId = computed(() => this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : void 0, ...ngDevMode ? [{ debugName: "activeOptionId" }] : /* istanbul ignore next */ []);
	keyManagerOptions = computed(() => this.visibleOptions().map((option) => ({ getLabel: () => this.label(option) })), ...ngDevMode ? [{ debugName: "keyManagerOptions" }] : /* istanbul ignore next */ []);
	keyManager = new ListKeyManager(this.keyManagerOptions, this.injector).withVerticalOrientation().withHomeAndEnd().withTypeAhead(TYPEAHEAD_DEBOUNCE_MS);
	typeaheadSequence = "";
	pendingFilterFocus = false;
	typeaheadReset;
	constructor() {
		super();
		effect(() => {
			const ownId = this.inputId();
			if (ownId) this.formField?.adoptControlId(ownId);
		});
		this.destroyRef.onDestroy(() => {
			this.overlayRef?.dispose();
			this.resetTypeahead();
			this.keyManager.destroy();
		});
		this.keyManager.change.subscribe((index) => {
			this.activeIndex.set(index);
			this.scrollOptionIntoView(index);
		});
		effect(() => {
			if (this.isDisabled()) this.close();
		});
		afterRenderEffect(() => {
			const field = this.filterInput()?.nativeElement;
			if (this.pendingFilterFocus && field) {
				this.pendingFilterFocus = false;
				field.focus();
			}
		});
		effect(() => {
			const optionCount = this.visibleOptions().length;
			if (optionCount === 0) this.keyManager.setActiveItem(-1);
			else if (this.activeIndex() >= optionCount) this.keyManager.setActiveItem(optionCount - 1);
			else if (this.isOpen() && this.activeIndex() < 0) this.keyManager.setFirstItemActive();
		});
	}
	writeValue(value) {
		this.selectedValue.set(value ?? void 0);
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
	filterFields(option) {
		const keys = this.filterBy()?.split(",").map((key) => key.trim()).filter((key) => key.length > 0);
		if (!keys?.length || option === null || typeof option !== "object") return [this.label(option)];
		return keys.map((key) => this.toText(option[key]));
	}
	valuesMatch(a, b) {
		return Object.is(a, b) || a === b;
	}
	icon(option) {
		const key = this.optionIcon();
		return key && option !== null && typeof option === "object" ? option[key] : void 0;
	}
	optionDataValue(option) {
		const value = this.resolveValue(option);
		return typeof value === "string" || typeof value === "number" || typeof value === "boolean" ? String(value) : null;
	}
	isSelected(option) {
		const current = this.selectedValue();
		if (current === void 0 || current === null) return false;
		return this.valuesMatch(this.resolveValue(option), current);
	}
	optionId(index) {
		return `${this.listboxId}-option-${index}`;
	}
	toggle() {
		if (this.isDisabled()) return;
		if (this.isOpen()) this.close();
		else this.open();
	}
	open() {
		if (this.isOpen() || this.isDisabled()) return;
		const selectedIndex = this.visibleOptions().findIndex((option) => this.isSelected(option));
		const initialIndex = selectedIndex >= 0 ? selectedIndex : this.visibleOptions().length > 0 ? 0 : -1;
		this.keyManager.setActiveItem(initialIndex);
		const origin = this.trigger();
		this.overlayRef = this.overlayService.createConnectedOverlay(origin, "bottom", {
			hasBackdrop: true,
			matchOriginWidth: this.matchTriggerWidth(),
			minWidthFromOrigin: !this.matchTriggerWidth()
		});
		this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
		this.scrollOptionIntoView(initialIndex);
		this.overlayRef.backdropClick().subscribe(() => this.close());
		this.overlayRef.keydownEvents().subscribe((event) => {
			if (event.key === "Escape") this.close();
		});
		this.isOpen.set(true);
		this.pendingFilterFocus = this.filter();
	}
	close(restoreFocus = true) {
		if (!this.isOpen()) return;
		this.overlayRef?.dispose();
		this.overlayRef = void 0;
		this.isOpen.set(false);
		this.filterText.set("");
		this.resetTypeahead();
		this.onTouchedCallback();
		if (restoreFocus && !this.isDisabled()) this.trigger().nativeElement.focus();
	}
	selectOption(option) {
		if (this.isSelected(option)) {
			this.close();
			return;
		}
		const value = this.resolveValue(option);
		this.selectedValue.set(value);
		this.onChangeCallback(value);
		this.selectionChange.emit(value);
		this.close();
	}
	clear(event) {
		event.stopPropagation();
		this.selectedValue.set(void 0);
		this.onChangeCallback(void 0);
		this.selectionChange.emit(void 0);
		this.onTouchedCallback();
		this.trigger().nativeElement.focus();
	}
	setActive(index) {
		this.keyManager.setActiveItem(index);
	}
	onTriggerKeydown(event) {
		if (this.isDisabled()) return;
		if (!this.isOpen()) {
			if (event.key === "Enter" || event.key === " " || event.key === "Spacebar") {
				event.preventDefault();
				this.open();
				return;
			}
			if (event.key === "ArrowDown" || event.key === "ArrowUp") {
				event.preventDefault();
				this.open();
				return;
			}
			if (event.key === "Home" || event.key === "End") {
				event.preventDefault();
				this.open();
				this.setActive(event.key === "Home" ? 0 : this.visibleOptions().length - 1);
				return;
			}
			if (event.key.length === 1 && event.key !== " " && !event.ctrlKey && !event.metaKey && !event.altKey) {
				this.open();
				if (!this.filter()) this.handleTypeahead(event);
			}
			return;
		}
		const count = this.visibleOptions().length;
		switch (event.key) {
			case "Enter":
			case " ":
			case "Spacebar":
				event.preventDefault();
				if (this.activeIndex() >= 0 && this.activeIndex() < count) this.selectOption(this.visibleOptions()[this.activeIndex()]);
				break;
			case "Escape":
				this.close();
				break;
			case "Tab":
				if (this.activeIndex() >= 0 && this.activeIndex() < count) this.selectOption(this.visibleOptions()[this.activeIndex()]);
				else this.close(false);
				break;
			default: if (event.key.length === 1 && event.key !== " " && !event.ctrlKey && !event.metaKey && !event.altKey) this.handleTypeahead(event);
			else this.keyManager.onKeydown(event);
		}
	}
	onFilterInput(event) {
		this.filterText.set(event.target.value);
		this.keyManager.setActiveItem(this.visibleOptions().length > 0 ? 0 : -1);
	}
	onFilterKeydown(event) {
		if (![
			"ArrowDown",
			"ArrowUp",
			"Home",
			"End",
			"Enter",
			"Escape",
			"Tab"
		].includes(event.key)) return;
		if (event.key === "Home" || event.key === "End") return;
		this.onTriggerKeydown(event);
	}
	handleTypeahead(event) {
		const character = event.key.toLocaleLowerCase();
		const repeatsSequence = this.typeaheadSequence.length > 0 && [...this.typeaheadSequence].every((value) => value === character);
		clearTimeout(this.typeaheadReset);
		if (repeatsSequence) {
			this.keyManager.cancelTypeahead();
			const options = this.keyManagerOptions();
			const start = Math.max(this.activeIndex(), -1);
			const nextMatch = options.findIndex((_, offset) => options[(start + offset + 1) % options.length]?.getLabel().toLocaleLowerCase().startsWith(character));
			if (nextMatch >= 0) this.keyManager.setActiveItem((start + nextMatch + 1) % options.length);
			this.typeaheadSequence = character;
		} else {
			this.typeaheadSequence += character;
			this.keyManager.onKeydown(event);
		}
		this.typeaheadReset = setTimeout(() => {
			this.typeaheadSequence = "";
		}, TYPEAHEAD_DEBOUNCE_MS);
	}
	resetTypeahead() {
		this.keyManager.cancelTypeahead();
		clearTimeout(this.typeaheadReset);
		this.typeaheadSequence = "";
	}
	scrollOptionIntoView(index) {
		this.document.getElementById(this.optionId(index))?.scrollIntoView?.({ block: "nearest" });
	}
	buildTriggerClasses() {
		const base = "tumaet-ui-select-trigger tumaet:box-border tumaet:flex tumaet:w-full tumaet:items-center tumaet:border tumaet:text-start tumaet:transition-colors";
		const size = TRIGGER_SIZE[this.size() ?? "default"];
		let state;
		if (this.isDisabled()) state = "tumaet:cursor-default tumaet:bg-disabled-background tumaet:text-disabled tumaet:border-control-border";
		else if (this.isInvalid()) state = `tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-state-danger`;
		else if (this.isOpen()) state = "tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-primary";
		else state = "tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-control-border tumaet:hover:border-control-border-hover";
		return `${base} ${size} ${state}`;
	}
	optionClasses(option, index) {
		const base = "tumaet-ui-select-option tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:px-3 tumaet:py-2";
		const active = this.activeIndex() === index;
		if (this.isSelected(option)) return `${base} tumaet:text-highlight ${active ? "tumaet:bg-highlight-focus-background" : "tumaet:bg-highlight-background"}`;
		return `${base} tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover${active ? " tumaet:bg-highlight-focus-background tumaet:text-highlight" : ""}`;
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiSelectComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiSelectComponent,
		isStandalone: true,
		selector: "tumaet-ui-select",
		inputs: {
			matchTriggerWidth: {
				classPropertyName: "matchTriggerWidth",
				publicName: "matchTriggerWidth",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showClear: {
				classPropertyName: "showClear",
				publicName: "showClear",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			optionIcon: {
				classPropertyName: "optionIcon",
				publicName: "optionIcon",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			filter: {
				classPropertyName: "filter",
				publicName: "filter",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			filterBy: {
				classPropertyName: "filterBy",
				publicName: "filterBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			filterPlaceholder: {
				classPropertyName: "filterPlaceholder",
				publicName: "filterPlaceholder",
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
			clearAriaLabel: {
				classPropertyName: "clearAriaLabel",
				publicName: "clearAriaLabel",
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
			filterAriaLabel: {
				classPropertyName: "filterAriaLabel",
				publicName: "filterAriaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { selectionChange: "selectionChange" },
		host: { classAttribute: "tumaet-ui-select" },
		providers: [{
			provide: NG_VALUE_ACCESSOR,
			useExisting: forwardRef(() => TumAetUiSelectComponent),
			multi: true
		}],
		viewQueries: [
			{
				propertyName: "trigger",
				first: true,
				predicate: ["trigger"],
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
			},
			{
				propertyName: "filterInput",
				first: true,
				predicate: ["filterInput"],
				descendants: true,
				isSignal: true
			}
		],
		usesInheritance: true,
		ngImport: i0,
		template: "<div class=\"tumaet:relative tumaet:inline-flex tumaet:w-full\">\n    <button\n        #trigger\n        type=\"button\"\n        [id]=\"resolvedInputId()\"\n        [class]=\"triggerClasses()\"\n        [disabled]=\"isDisabled()\"\n        [attr.name]=\"name()\"\n        role=\"combobox\"\n        aria-haspopup=\"listbox\"\n        aria-autocomplete=\"none\"\n        [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"isOpen() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"isOpen() ? activeOptionId() : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (click)=\"toggle()\"\n        (keydown)=\"onTriggerKeydown($event)\"\n    >\n        @if (icon(selectedOption()); as selectedIcon) {\n            <fa-icon [icon]=\"selectedIcon\" aria-hidden=\"true\" class=\"tumaet:me-2 tumaet:shrink-0\" />\n        }\n        <span class=\"tumaet:flex-1 tumaet:truncate\" [class]=\"!hasSelection() ? 'tumaet:text-muted' : ''\">{{ displayLabel() }}</span>\n    </button>\n    <span class=\"tumaet:pointer-events-none tumaet:absolute tumaet:inset-y-0 tumaet:end-0 tumaet:flex tumaet:w-10 tumaet:items-center tumaet:justify-center tumaet:text-muted\">\n        <fa-icon [icon]=\"faChevronDown\" />\n    </span>\n\n    @if (showClearButton()) {\n        <button\n            type=\"button\"\n            class=\"tumaet:absolute tumaet:inset-y-0 tumaet:end-10 tumaet:flex tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text-hover\"\n            (click)=\"clear($event)\"\n            [attr.aria-label]=\"clearAriaLabel() ?? ('tumAetUi.select.clear' | tumAetUiTranslate)\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</div>\n\n<ng-template #panel>\n    <div\n        [class]=\"matchTriggerWidth() ? 'tumaet:w-full' : 'tumaet:w-max'\"\n        class=\"tumaet-ui-select-panel tumaet:box-border tumaet:min-w-full tumaet:max-w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        @if (filter()) {\n            <div class=\"tumaet:border-b tumaet:border-border tumaet:p-1\">\n                <input\n                    #filterInput\n                    type=\"text\"\n                    class=\"tumaet-ui-select-filter tumaet:box-border tumaet:w-full tumaet:appearance-none tumaet:rounded-sm tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:px-2 tumaet:py-1.5 tumaet:text-sm tumaet:text-text tumaet:placeholder:text-muted tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus\"\n                    [value]=\"filterText()\"\n                    [attr.placeholder]=\"filterPlaceholder() ?? ('tumAetUi.select.filter' | tumAetUiTranslate)\"\n                    [attr.aria-label]=\"filterAriaLabel() ?? ('tumAetUi.select.filter' | tumAetUiTranslate)\"\n                    [attr.aria-controls]=\"listboxId\"\n                    [attr.aria-activedescendant]=\"activeOptionId()\"\n                    (input)=\"onFilterInput($event)\"\n                    (keydown)=\"onFilterKeydown($event)\"\n                />\n            </div>\n        }\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            [attr.aria-label]=\"ariaLabel()\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1 tumaet:outline-none\"\n        >\n            @for (option of visibleOptions(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.data-value]=\"optionDataValue(option)\"\n                    [attr.aria-selected]=\"isSelected(option) ? 'true' : 'false'\"\n                    [class]=\"optionClasses(option, i)\"\n                    tabindex=\"-1\"\n                    (click)=\"selectOption(option)\"\n                    (keydown.enter)=\"selectOption(option)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    @if (icon(option); as itemIcon) {\n                        <fa-icon [icon]=\"itemIcon\" aria-hidden=\"true\" class=\"tumaet:me-2 tumaet:shrink-0\" />\n                    }\n                    <span class=\"tumaet:min-w-0 tumaet:flex-1\" [class]=\"matchTriggerWidth() ? 'tumaet:truncate' : 'tumaet:whitespace-normal tumaet:break-words'\">{{\n                        label(option)\n                    }}</span>\n                    @if (isSelected(option)) {\n                        <fa-icon [icon]=\"faCheck\" class=\"tumaet:ms-2 tumaet:shrink-0\" />\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ isFiltering() ? ('tumAetUi.select.noResults' | tumAetUiTranslate) : (emptyMessage() ?? ('tumAetUi.select.empty' | tumAetUiTranslate)) }}\n                </li>\n            }\n        </ul>\n    </div>\n</ng-template>\n",
		styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-select-trigger{border-radius:var(--tumaet-ui-radius-md);appearance:none}.tumaet-ui-select-trigger:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-select-trigger:disabled{opacity:1}}\n"],
		dependencies: [{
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
		}, {
			kind: "pipe",
			type: TumAetUiTranslatePipe,
			name: "tumAetUiTranslate"
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiSelectComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-select",
			imports: [FaIconComponent, TumAetUiTranslatePipe],
			host: { class: "tumaet-ui-select" },
			providers: [{
				provide: NG_VALUE_ACCESSOR,
				useExisting: forwardRef(() => TumAetUiSelectComponent),
				multi: true
			}],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet:relative tumaet:inline-flex tumaet:w-full\">\n    <button\n        #trigger\n        type=\"button\"\n        [id]=\"resolvedInputId()\"\n        [class]=\"triggerClasses()\"\n        [disabled]=\"isDisabled()\"\n        [attr.name]=\"name()\"\n        role=\"combobox\"\n        aria-haspopup=\"listbox\"\n        aria-autocomplete=\"none\"\n        [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n        [attr.aria-controls]=\"isOpen() ? listboxId : null\"\n        [attr.aria-activedescendant]=\"isOpen() ? activeOptionId() : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.aria-describedby]=\"describedBy()\"\n        [attr.aria-invalid]=\"isInvalid() ? 'true' : null\"\n        [attr.aria-required]=\"required() ? 'true' : null\"\n        (click)=\"toggle()\"\n        (keydown)=\"onTriggerKeydown($event)\"\n    >\n        @if (icon(selectedOption()); as selectedIcon) {\n            <fa-icon [icon]=\"selectedIcon\" aria-hidden=\"true\" class=\"tumaet:me-2 tumaet:shrink-0\" />\n        }\n        <span class=\"tumaet:flex-1 tumaet:truncate\" [class]=\"!hasSelection() ? 'tumaet:text-muted' : ''\">{{ displayLabel() }}</span>\n    </button>\n    <span class=\"tumaet:pointer-events-none tumaet:absolute tumaet:inset-y-0 tumaet:end-0 tumaet:flex tumaet:w-10 tumaet:items-center tumaet:justify-center tumaet:text-muted\">\n        <fa-icon [icon]=\"faChevronDown\" />\n    </span>\n\n    @if (showClearButton()) {\n        <button\n            type=\"button\"\n            class=\"tumaet:absolute tumaet:inset-y-0 tumaet:end-10 tumaet:flex tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text-hover\"\n            (click)=\"clear($event)\"\n            [attr.aria-label]=\"clearAriaLabel() ?? ('tumAetUi.select.clear' | tumAetUiTranslate)\"\n        >\n            <fa-icon [icon]=\"faXmark\" />\n        </button>\n    }\n</div>\n\n<ng-template #panel>\n    <div\n        [class]=\"matchTriggerWidth() ? 'tumaet:w-full' : 'tumaet:w-max'\"\n        class=\"tumaet-ui-select-panel tumaet:box-border tumaet:min-w-full tumaet:max-w-full tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-md\"\n    >\n        @if (filter()) {\n            <div class=\"tumaet:border-b tumaet:border-border tumaet:p-1\">\n                <input\n                    #filterInput\n                    type=\"text\"\n                    class=\"tumaet-ui-select-filter tumaet:box-border tumaet:w-full tumaet:appearance-none tumaet:rounded-sm tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:px-2 tumaet:py-1.5 tumaet:text-sm tumaet:text-text tumaet:placeholder:text-muted tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus\"\n                    [value]=\"filterText()\"\n                    [attr.placeholder]=\"filterPlaceholder() ?? ('tumAetUi.select.filter' | tumAetUiTranslate)\"\n                    [attr.aria-label]=\"filterAriaLabel() ?? ('tumAetUi.select.filter' | tumAetUiTranslate)\"\n                    [attr.aria-controls]=\"listboxId\"\n                    [attr.aria-activedescendant]=\"activeOptionId()\"\n                    (input)=\"onFilterInput($event)\"\n                    (keydown)=\"onFilterKeydown($event)\"\n                />\n            </div>\n        }\n        <ul\n            [id]=\"listboxId\"\n            role=\"listbox\"\n            [attr.aria-label]=\"ariaLabel()\"\n            class=\"tumaet:m-0 tumaet:flex tumaet:max-h-60 tumaet:list-none tumaet:flex-col tumaet:gap-0.5 tumaet:overflow-y-auto tumaet:p-1 tumaet:outline-none\"\n        >\n            @for (option of visibleOptions(); track $index; let i = $index) {\n                <li\n                    [id]=\"optionId(i)\"\n                    role=\"option\"\n                    [attr.data-value]=\"optionDataValue(option)\"\n                    [attr.aria-selected]=\"isSelected(option) ? 'true' : 'false'\"\n                    [class]=\"optionClasses(option, i)\"\n                    tabindex=\"-1\"\n                    (click)=\"selectOption(option)\"\n                    (keydown.enter)=\"selectOption(option)\"\n                    (mouseenter)=\"setActive(i)\"\n                >\n                    @if (icon(option); as itemIcon) {\n                        <fa-icon [icon]=\"itemIcon\" aria-hidden=\"true\" class=\"tumaet:me-2 tumaet:shrink-0\" />\n                    }\n                    <span class=\"tumaet:min-w-0 tumaet:flex-1\" [class]=\"matchTriggerWidth() ? 'tumaet:truncate' : 'tumaet:whitespace-normal tumaet:break-words'\">{{\n                        label(option)\n                    }}</span>\n                    @if (isSelected(option)) {\n                        <fa-icon [icon]=\"faCheck\" class=\"tumaet:ms-2 tumaet:shrink-0\" />\n                    }\n                </li>\n            } @empty {\n                <li role=\"option\" aria-selected=\"false\" aria-disabled=\"true\" class=\"tumaet:px-3 tumaet:py-2 tumaet:text-muted\">\n                    {{ isFiltering() ? ('tumAetUi.select.noResults' | tumAetUiTranslate) : (emptyMessage() ?? ('tumAetUi.select.empty' | tumAetUiTranslate)) }}\n                </li>\n            }\n        </ul>\n    </div>\n</ng-template>\n",
			styles: ["@layer tumaet-ui{:host{display:inline-flex;max-width:100%}.tumaet-ui-select-trigger{border-radius:var(--tumaet-ui-radius-md);appearance:none}.tumaet-ui-select-trigger:focus-visible{outline:2px solid var(--tumaet-ui-focus-color);outline-offset:2px}.tumaet-ui-select-trigger:disabled{opacity:1}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		matchTriggerWidth: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "matchTriggerWidth",
				required: false
			}]
		}],
		showClear: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showClear",
				required: false
			}]
		}],
		optionIcon: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "optionIcon",
				required: false
			}]
		}],
		filter: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "filter",
				required: false
			}]
		}],
		filterBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "filterBy",
				required: false
			}]
		}],
		filterPlaceholder: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "filterPlaceholder",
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
		clearAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "clearAriaLabel",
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
		filterAriaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "filterAriaLabel",
				required: false
			}]
		}],
		selectionChange: [{
			type: i0.Output,
			args: ["selectionChange"]
		}],
		trigger: [{
			type: i0.ViewChild,
			args: ["trigger", { isSignal: true }]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}],
		filterInput: [{
			type: i0.ViewChild,
			args: ["filterInput", { isSignal: true }]
		}]
	}
});
export { TumAetUiSelectComponent as t };

//# sourceMappingURL=select-TGmQtgm6.mjs.map