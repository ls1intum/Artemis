import { t as TumAetUiButtonComponent } from "./tumaet-ui-button.component-9ctr-s53.mjs";
import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import { t as TumAetUiTooltipDirective } from "./tumaet-ui-tooltip.directive-Cce5u3JR.mjs";
import { t as TUM_AET_UI_TRANSLATOR } from "./tumaet-ui-translations-CLGnB06W.mjs";
import { t as TumAetUiTranslatePipe } from "./tumaet-ui-translate.pipe-CijVwMvA.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, TemplateRef, ViewContainerRef, afterRenderEffect, booleanAttribute, computed, effect, inject, input, linkedSignal, model, output, signal, viewChild, viewChildren } from "@angular/core";
import { FaIconComponent, FaStackComponent, FaStackItemSizeDirective } from "@fortawesome/angular-fontawesome";
import { faCalendar, faChevronDown, faChevronLeft, faChevronRight, faChevronUp, faClock, faGlobe, faXmark } from "@fortawesome/free-solid-svg-icons";
import { DOCUMENT, NgTemplateOutlet } from "@angular/common";
import { TemplatePortal } from "@angular/cdk/portal";
import { Directionality } from "@angular/cdk/bidi";
import * as i1 from "@angular/cdk/a11y";
import { A11yModule } from "@angular/cdk/a11y";
import dayjs from "dayjs/esm";
import customParseFormat from "dayjs/esm/plugin/customParseFormat";
dayjs.extend(customParseFormat);
const DISPLAY_FORMAT = "DD.MM.YYYY HH:mm";
const TIME_ONLY_FORMAT = "HH:mm";
const DATE_ONLY_FORMAT = "DD.MM.YYYY";
const DISPLAY_REGEX = /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}$/;
const TIME_REGEX = /^([01]\d|2[0-3]):[0-5]\d$/;
const DATE_REGEX = /^\d{2}\.\d{2}\.\d{4}$/;
function isDayOutsideRange(day, min, max) {
	return !!min && day.isBefore(min, "day") || !!max && day.isAfter(max, "day");
}
function displayFormat(timeOnly, dateOnly = false) {
	return dateOnly ? DATE_ONLY_FORMAT : timeOnly ? TIME_ONLY_FORMAT : DISPLAY_FORMAT;
}
function normalizeDisplayText(text) {
	const words = [];
	let word = "";
	for (const char of text) if (char.trim() === "") {
		if (word) {
			words.push(word);
			word = "";
		}
	} else word += char;
	if (word) words.push(word);
	return words.join(" ");
}
function matchesDisplayFormat(text, timeOnly, dateOnly = false) {
	return dateOnly ? DATE_REGEX.test(text) : timeOnly ? TIME_REGEX.test(text) : DISPLAY_REGEX.test(text);
}
function parseDisplay(text, timeOnly = false, onDate, dateOnly = false) {
	const normalized = normalizeDisplayText(text);
	if (!normalized) return;
	const parsed = dayjs(normalized, displayFormat(timeOnly, dateOnly), true);
	if (!parsed.isValid()) return;
	if (dateOnly) return parsed.startOf("day");
	if (!timeOnly) return parsed;
	return combineDateAndTime(onDate ?? dayjs(), parsed);
}
function formatDisplay(value, timeOnly = false, dateOnly = false) {
	return value.format(displayFormat(timeOnly, dateOnly));
}
function buildMonthMatrix(month) {
	const startOfMonth = month.startOf("month");
	const offset = (startOfMonth.day() + 6) % 7;
	let cursor = startOfMonth.subtract(offset, "day").startOf("day");
	const weeks = [];
	for (let week = 0; week < 6; week++) {
		const days = [];
		for (let day = 0; day < 7; day++) {
			days.push(cursor);
			cursor = cursor.add(1, "day");
		}
		weeks.push(days);
	}
	return weeks;
}
function combineDateAndTime(date, time) {
	return date.hour(time.hour()).minute(time.minute()).second(0).millisecond(0);
}
function valuesEqual(a, b) {
	if (!a && !b) return true;
	if (!a || !b) return false;
	return a.isSame(b, "minute");
}
var TumAetUiCalendarComponent = class TumAetUiCalendarComponent {
	translator = inject(TUM_AET_UI_TRANSLATOR);
	directionality = inject(Directionality);
	destroyRef = inject(DestroyRef);
	direction = signal(this.directionality.value, ...ngDevMode ? [{ debugName: "direction" }] : /* istanbul ignore next */ []);
	selected = input(void 0, ...ngDevMode ? [{ debugName: "selected" }] : /* istanbul ignore next */ []);
	activeMonth = input.required(...ngDevMode ? [{ debugName: "activeMonth" }] : /* istanbul ignore next */ []);
	focusOnInit = input(false, {
		...ngDevMode ? { debugName: "focusOnInit" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	min = input(...ngDevMode ? [void 0, { debugName: "min" }] : /* istanbul ignore next */ []);
	max = input(...ngDevMode ? [void 0, { debugName: "max" }] : /* istanbul ignore next */ []);
	daySelected = output();
	monthChange = output();
	previousMonthIcon = computed(() => this.direction() === "rtl" ? faChevronRight : faChevronLeft, ...ngDevMode ? [{ debugName: "previousMonthIcon" }] : /* istanbul ignore next */ []);
	nextMonthIcon = computed(() => this.direction() === "rtl" ? faChevronLeft : faChevronRight, ...ngDevMode ? [{ debugName: "nextMonthIcon" }] : /* istanbul ignore next */ []);
	weeks = computed(() => buildMonthMatrix(this.activeMonth()), ...ngDevMode ? [{ debugName: "weeks" }] : /* istanbul ignore next */ []);
	flatDays = computed(() => this.weeks().flat(), ...ngDevMode ? [{ debugName: "flatDays" }] : /* istanbul ignore next */ []);
	weekdayLabels = computed(() => this.weeks()[0].map((day) => this.formatDate(day, { weekday: "short" })), ...ngDevMode ? [{ debugName: "weekdayLabels" }] : /* istanbul ignore next */ []);
	weekdayFullLabels = computed(() => this.weeks()[0].map((day) => this.formatDate(day, { weekday: "long" })), ...ngDevMode ? [{ debugName: "weekdayFullLabels" }] : /* istanbul ignore next */ []);
	monthLabel = computed(() => this.formatDate(this.activeMonth(), {
		month: "long",
		year: "numeric"
	}), ...ngDevMode ? [{ debugName: "monthLabel" }] : /* istanbul ignore next */ []);
	previousMonthLabel = computed(() => this.translate("tumAetUi.datePicker.previousMonth", { month: this.formatDate(this.activeMonth().subtract(1, "month"), {
		month: "long",
		year: "numeric"
	}) }), ...ngDevMode ? [{ debugName: "previousMonthLabel" }] : /* istanbul ignore next */ []);
	nextMonthLabel = computed(() => this.translate("tumAetUi.datePicker.nextMonth", { month: this.formatDate(this.activeMonth().add(1, "month"), {
		month: "long",
		year: "numeric"
	}) }), ...ngDevMode ? [{ debugName: "nextMonthLabel" }] : /* istanbul ignore next */ []);
	focusedDate = linkedSignal({
		...ngDevMode ? { debugName: "focusedDate" } : /* istanbul ignore next */ {},
		source: () => ({
			month: this.activeMonth(),
			selected: this.selected()
		}),
		computation: ({ month, selected }, previous) => {
			const previousSelected = previous?.source.selected;
			if (selected && (!previousSelected || !selected.isSame(previousSelected, "day"))) return selected;
			if (previous) return month.date(Math.min(previous.value.date(), month.daysInMonth()));
			const today = dayjs();
			return today.isSame(month, "month") ? today : month.startOf("month");
		}
	});
	focusedIndex = computed(() => {
		const index = this.flatDays().findIndex((day) => day.isSame(this.focusedDate(), "day"));
		return index >= 0 ? index : 0;
	}, ...ngDevMode ? [{ debugName: "focusedIndex" }] : /* istanbul ignore next */ []);
	today = dayjs();
	dayButtons = viewChildren("dayButton", ...ngDevMode ? [{ debugName: "dayButtons" }] : /* istanbul ignore next */ []);
	focusedOnInit = false;
	restoreFocusAfterRender = false;
	constructor() {
		const directionChanges = this.directionality.change.subscribe((direction) => this.direction.set(direction));
		this.destroyRef.onDestroy(() => directionChanges.unsubscribe());
		afterRenderEffect(() => {
			this.flatDays();
			if (this.focusOnInit() && !this.focusedOnInit) {
				const initialButton = this.dayButtons()[this.focusedIndex()]?.nativeElement;
				if (initialButton) {
					this.focusedOnInit = true;
					initialButton.focus();
				}
			}
			if (this.restoreFocusAfterRender) {
				this.restoreFocusAfterRender = false;
				this.dayButtons()[this.focusedIndex()]?.nativeElement.focus();
			}
		});
	}
	dayButtonClasses(day) {
		const base = "tumaet:appearance-none tumaet:border-0 tumaet:h-8 tumaet:w-8 tumaet:rounded-full tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus";
		let color;
		if (this.isDisabled(day)) color = "tumaet:bg-transparent tumaet:text-disabled tumaet:cursor-not-allowed tumaet:line-through";
		else if (this.isSelected(day)) color = "tumaet:bg-primary tumaet:text-primary-contrast";
		else if (this.isOtherMonth(day)) color = "tumaet:bg-transparent tumaet:text-muted tumaet:hover:bg-hover-background";
		else color = "tumaet:bg-transparent tumaet:text-text tumaet:hover:bg-hover-background";
		const today = this.isToday(day) && !this.isSelected(day) ? "tumaet:ring-1 tumaet:ring-primary" : "";
		return `${base} ${color} ${today}`.trim();
	}
	isDisabled(day) {
		return isDayOutsideRange(day, this.min(), this.max());
	}
	isSelected(day) {
		const selected = this.selected();
		return !!selected && selected.isSame(day, "day");
	}
	isToday(day) {
		return day.isSame(this.today, "day");
	}
	isOtherMonth(day) {
		return day.month() !== this.activeMonth().month();
	}
	previousMonth() {
		this.monthChange.emit(this.activeMonth().subtract(1, "month"));
	}
	nextMonth() {
		this.monthChange.emit(this.activeMonth().add(1, "month"));
	}
	selectDay(day) {
		if (!this.isDisabled(day)) this.daySelected.emit(day);
	}
	dayLabel(day) {
		return this.formatDate(day, { dateStyle: "full" });
	}
	formatDate(day, options) {
		this.translator.translationChanges?.();
		return new Intl.DateTimeFormat(this.translator.locale?.(), options).format(day.toDate());
	}
	translate(key, params) {
		this.translator.translationChanges?.();
		return this.translator.translate(key, params);
	}
	onKeydown(event, index) {
		const total = this.flatDays().length;
		const moveTo = (target) => {
			event.preventDefault();
			if (target >= 0 && target < total) {
				this.focusedDate.set(this.flatDays()[target]);
				this.dayButtons()[target]?.nativeElement.focus();
				return;
			}
			const targetDay = this.flatDays()[index].add(target - index, "day");
			this.focusedDate.set(targetDay);
			this.restoreFocusAfterRender = true;
			this.monthChange.emit(targetDay.startOf("month"));
		};
		switch (event.key) {
			case "ArrowRight":
				moveTo(index + 1);
				break;
			case "ArrowLeft":
				moveTo(index - 1);
				break;
			case "ArrowDown":
				moveTo(index + 7);
				break;
			case "ArrowUp":
				moveTo(index - 7);
				break;
			case "Home":
				moveTo(index - index % 7);
				break;
			case "End":
				moveTo(index - index % 7 + 6);
				break;
			case "Enter":
			case " ": {
				event.preventDefault();
				const day = this.flatDays()[index];
				if (this.isOtherMonth(day)) this.restoreFocusAfterRender = true;
				this.selectDay(day);
				break;
			}
			case "PageUp":
				event.preventDefault();
				this.restoreFocusAfterRender = true;
				this.monthChange.emit(this.activeMonth().subtract(event.shiftKey ? 1 : 0, "year").subtract(event.shiftKey ? 0 : 1, "month"));
				break;
			case "PageDown":
				event.preventDefault();
				this.restoreFocusAfterRender = true;
				this.monthChange.emit(this.activeMonth().add(event.shiftKey ? 1 : 0, "year").add(event.shiftKey ? 0 : 1, "month"));
		}
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiCalendarComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiCalendarComponent,
		isStandalone: true,
		selector: "tumaet-ui-calendar",
		inputs: {
			selected: {
				classPropertyName: "selected",
				publicName: "selected",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			activeMonth: {
				classPropertyName: "activeMonth",
				publicName: "activeMonth",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			focusOnInit: {
				classPropertyName: "focusOnInit",
				publicName: "focusOnInit",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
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
			}
		},
		outputs: {
			daySelected: "daySelected",
			monthChange: "monthChange"
		},
		viewQueries: [{
			propertyName: "dayButtons",
			predicate: ["dayButton"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<div class=\"tumaet:w-72 tumaet:select-none\">\n    <div class=\"tumaet:mb-2 tumaet:flex tumaet:items-center tumaet:justify-between\">\n        <button\n            type=\"button\"\n            class=\"tumaet:appearance-none tumaet:rounded tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-text tumaet:hover:bg-hover-background\"\n            (click)=\"previousMonth()\"\n            [attr.aria-label]=\"previousMonthLabel()\"\n        >\n            <fa-icon [icon]=\"previousMonthIcon()\" />\n        </button>\n        <span class=\"tumaet:font-semibold tumaet:text-text\" aria-live=\"polite\">{{ monthLabel() }}</span>\n        <button\n            type=\"button\"\n            class=\"tumaet:appearance-none tumaet:rounded tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-text tumaet:hover:bg-hover-background\"\n            (click)=\"nextMonth()\"\n            [attr.aria-label]=\"nextMonthLabel()\"\n        >\n            <fa-icon [icon]=\"nextMonthIcon()\" />\n        </button>\n    </div>\n    <table role=\"grid\" [attr.aria-label]=\"monthLabel()\" class=\"tumaet:w-full tumaet:border-collapse tumaet:text-center tumaet:text-sm\">\n        <thead>\n            <tr>\n                @for (label of weekdayLabels(); track $index) {\n                    <th scope=\"col\" [attr.aria-label]=\"weekdayFullLabels()[$index]\" class=\"tumaet:p-1 tumaet:font-medium tumaet:text-muted\">{{ label }}</th>\n                }\n            </tr>\n        </thead>\n        <tbody>\n            @for (week of weeks(); track $index; let w = $index) {\n                <tr>\n                    @for (day of week; track day.valueOf(); let d = $index) {\n                        <td class=\"tumaet:p-0.5\" role=\"gridcell\" [attr.aria-selected]=\"isSelected(day) ? 'true' : null\">\n                            <button\n                                #dayButton\n                                type=\"button\"\n                                [class]=\"dayButtonClasses(day)\"\n                                [attr.tabindex]=\"focusedIndex() === w * 7 + d ? 0 : -1\"\n                                [attr.aria-label]=\"dayLabel(day)\"\n                                [attr.data-date]=\"day.format('YYYY-MM-DD')\"\n                                [attr.aria-disabled]=\"isDisabled(day) ? 'true' : null\"\n                                (click)=\"selectDay(day)\"\n                                (keydown)=\"onKeydown($event, w * 7 + d)\"\n                            >\n                                {{ day.date() }}\n                            </button>\n                        </td>\n                    }\n                </tr>\n            }\n        </tbody>\n    </table>\n</div>\n",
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
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiCalendarComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-calendar",
			imports: [FaIconComponent],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet:w-72 tumaet:select-none\">\n    <div class=\"tumaet:mb-2 tumaet:flex tumaet:items-center tumaet:justify-between\">\n        <button\n            type=\"button\"\n            class=\"tumaet:appearance-none tumaet:rounded tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-text tumaet:hover:bg-hover-background\"\n            (click)=\"previousMonth()\"\n            [attr.aria-label]=\"previousMonthLabel()\"\n        >\n            <fa-icon [icon]=\"previousMonthIcon()\" />\n        </button>\n        <span class=\"tumaet:font-semibold tumaet:text-text\" aria-live=\"polite\">{{ monthLabel() }}</span>\n        <button\n            type=\"button\"\n            class=\"tumaet:appearance-none tumaet:rounded tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-text tumaet:hover:bg-hover-background\"\n            (click)=\"nextMonth()\"\n            [attr.aria-label]=\"nextMonthLabel()\"\n        >\n            <fa-icon [icon]=\"nextMonthIcon()\" />\n        </button>\n    </div>\n    <table role=\"grid\" [attr.aria-label]=\"monthLabel()\" class=\"tumaet:w-full tumaet:border-collapse tumaet:text-center tumaet:text-sm\">\n        <thead>\n            <tr>\n                @for (label of weekdayLabels(); track $index) {\n                    <th scope=\"col\" [attr.aria-label]=\"weekdayFullLabels()[$index]\" class=\"tumaet:p-1 tumaet:font-medium tumaet:text-muted\">{{ label }}</th>\n                }\n            </tr>\n        </thead>\n        <tbody>\n            @for (week of weeks(); track $index; let w = $index) {\n                <tr>\n                    @for (day of week; track day.valueOf(); let d = $index) {\n                        <td class=\"tumaet:p-0.5\" role=\"gridcell\" [attr.aria-selected]=\"isSelected(day) ? 'true' : null\">\n                            <button\n                                #dayButton\n                                type=\"button\"\n                                [class]=\"dayButtonClasses(day)\"\n                                [attr.tabindex]=\"focusedIndex() === w * 7 + d ? 0 : -1\"\n                                [attr.aria-label]=\"dayLabel(day)\"\n                                [attr.data-date]=\"day.format('YYYY-MM-DD')\"\n                                [attr.aria-disabled]=\"isDisabled(day) ? 'true' : null\"\n                                (click)=\"selectDay(day)\"\n                                (keydown)=\"onKeydown($event, w * 7 + d)\"\n                            >\n                                {{ day.date() }}\n                            </button>\n                        </td>\n                    }\n                </tr>\n            }\n        </tbody>\n    </table>\n</div>\n"
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		selected: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "selected",
				required: false
			}]
		}],
		activeMonth: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "activeMonth",
				required: true
			}]
		}],
		focusOnInit: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "focusOnInit",
				required: false
			}]
		}],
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
		daySelected: [{
			type: i0.Output,
			args: ["daySelected"]
		}],
		monthChange: [{
			type: i0.Output,
			args: ["monthChange"]
		}],
		dayButtons: [{
			type: i0.ViewChildren,
			args: ["dayButton", { isSignal: true }]
		}]
	}
});
let nextDatePickerId = 0;
const INPUT_SIZE = {
	small: "tumaet:text-sm tumaet:py-1.5 tumaet:ps-2.5 tumaet:pe-16",
	large: "tumaet:text-lg tumaet:py-2.5 tumaet:ps-3.5 tumaet:pe-17"
};
const INPUT_SIZE_NORMAL = "tumaet:py-2 tumaet:ps-3 tumaet:pe-17";
var TumAetUiDatePickerComponent = class TumAetUiDatePickerComponent {
	overlayService = inject(TumAetUiOverlayService);
	viewContainerRef = inject(ViewContainerRef);
	destroyRef = inject(DestroyRef);
	document = inject(DOCUMENT);
	value = model(void 0, ...ngDevMode ? [{ debugName: "value" }] : /* istanbul ignore next */ []);
	invalid = input(false, {
		...ngDevMode ? { debugName: "invalid" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	disabled = input(false, {
		...ngDevMode ? { debugName: "disabled" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hideLabelName = input(false, {
		...ngDevMode ? { debugName: "hideLabelName" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hideValidationMessage = input(false, {
		...ngDevMode ? { debugName: "hideValidationMessage" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	hideNow = input(false, {
		...ngDevMode ? { debugName: "hideNow" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	validateOnBlur = input(false, {
		...ngDevMode ? { debugName: "validateOnBlur" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	shouldDisplayTimeZoneWarning = input(true, {
		...ngDevMode ? { debugName: "shouldDisplayTimeZoneWarning" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	timeOnly = input(false, {
		...ngDevMode ? { debugName: "timeOnly" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dateOnly = input(false, {
		...ngDevMode ? { debugName: "dateOnly" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	inline = input(false, {
		...ngDevMode ? { debugName: "inline" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	size = input(void 0, ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	openOnClick = input(false, {
		...ngDevMode ? { debugName: "openOnClick" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	startAt = input(...ngDevMode ? [void 0, { debugName: "startAt" }] : /* istanbul ignore next */ []);
	min = input(...ngDevMode ? [void 0, { debugName: "min" }] : /* istanbul ignore next */ []);
	max = input(...ngDevMode ? [void 0, { debugName: "max" }] : /* istanbul ignore next */ []);
	inputId = input(`tumaet-ui-date-picker-${nextDatePickerId++}`, ...ngDevMode ? [{ debugName: "inputId" }] : /* istanbul ignore next */ []);
	labelName = input(...ngDevMode ? [void 0, { debugName: "labelName" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaDescribedBy = input(...ngDevMode ? [void 0, { debugName: "ariaDescribedBy" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	ariaRequired = input(false, {
		...ngDevMode ? { debugName: "ariaRequired" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	inputValidityChange = output();
	touch = output();
	faCalendar = faCalendar;
	faXmark = faXmark;
	faGlobe = faGlobe;
	faClock = faClock;
	faChevronUp = faChevronUp;
	faChevronDown = faChevronDown;
	get currentTimeZone() {
		return Intl.DateTimeFormat().resolvedOptions().timeZone;
	}
	valueKey = computed(() => {
		const current = this.value();
		return current ? formatDisplay(current, this.timeOnly(), this.dateOnly()) : "";
	}, ...ngDevMode ? [{ debugName: "valueKey" }] : /* istanbul ignore next */ []);
	isInputValid = linkedSignal(() => {
		this.valueKey();
		return true;
	}, ...ngDevMode ? [{ debugName: "isInputValid" }] : /* istanbul ignore next */ []);
	isOpen = signal(false, ...ngDevMode ? [{ debugName: "isOpen" }] : /* istanbul ignore next */ []);
	showNow = computed(() => !this.hideNow() && !this.dateOnly() && !this.timeOnly(), ...ngDevMode ? [{ debugName: "showNow" }] : /* istanbul ignore next */ []);
	nowAllowed = signal(true, ...ngDevMode ? [{ debugName: "nowAllowed" }] : /* istanbul ignore next */ []);
	panelId = computed(() => `${this.inputId()}-dialog`, ...ngDevMode ? [{ debugName: "panelId" }] : /* istanbul ignore next */ []);
	activeMonth = signal(dayjs().startOf("month"), ...ngDevMode ? [{ debugName: "activeMonth" }] : /* istanbul ignore next */ []);
	timeText = linkedSignal(() => this.value()?.format("HH:mm") ?? "", ...ngDevMode ? [{ debugName: "timeText" }] : /* istanbul ignore next */ []);
	inputText = linkedSignal(() => this.valueKey(), ...ngDevMode ? [{ debugName: "inputText" }] : /* istanbul ignore next */ []);
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	dateInput = viewChild("dateInput", ...ngDevMode ? [{ debugName: "dateInput" }] : /* istanbul ignore next */ []);
	triggerWrapper = viewChild("triggerWrapper", ...ngDevMode ? [{ debugName: "triggerWrapper" }] : /* istanbul ignore next */ []);
	hourField = viewChild("hourInput", ...ngDevMode ? [{ debugName: "hourField" }] : /* istanbul ignore next */ []);
	overlayRef;
	restoreFocusElement;
	pendingHourFocus = false;
	isEditingText = signal(false, ...ngDevMode ? [{ debugName: "isEditingText" }] : /* istanbul ignore next */ []);
	showTextError = computed(() => !this.isInputValid() && (!this.validateOnBlur() || !this.isEditingText()), ...ngDevMode ? [{ debugName: "showTextError" }] : /* istanbul ignore next */ []);
	showErrorBorder = computed(() => this.invalid() || this.showTextError(), ...ngDevMode ? [{ debugName: "showErrorBorder" }] : /* istanbul ignore next */ []);
	inputClasses = computed(() => {
		const size = this.size();
		return `${size ? INPUT_SIZE[size] : INPUT_SIZE_NORMAL} ${this.showErrorBorder() ? "tumaet:border-state-danger" : "tumaet:border-control-border"}`;
	}, ...ngDevMode ? [{ debugName: "inputClasses" }] : /* istanbul ignore next */ []);
	showValidationMessage = computed(() => !this.hideValidationMessage() && this.showTextError(), ...ngDevMode ? [{ debugName: "showValidationMessage" }] : /* istanbul ignore next */ []);
	describedBy = computed(() => {
		const ids = [this.showValidationMessage() ? `${this.inputId()}-error` : void 0, this.ariaDescribedBy()].filter(Boolean);
		return ids.length ? ids.join(" ") : null;
	}, ...ngDevMode ? [{ debugName: "describedBy" }] : /* istanbul ignore next */ []);
	placeholderKey = computed(() => this.dateOnly() ? "tumAetUi.datePicker.datePlaceholder" : this.timeOnly() ? "tumAetUi.datePicker.timePlaceholder" : "tumAetUi.datePicker.placeholder", ...ngDevMode ? [{ debugName: "placeholderKey" }] : /* istanbul ignore next */ []);
	dialogLabelKey = computed(() => this.dateOnly() ? "tumAetUi.datePicker.dateDialog" : this.timeOnly() ? "tumAetUi.datePicker.timeDialog" : "tumAetUi.datePicker.dialog", ...ngDevMode ? [{ debugName: "dialogLabelKey" }] : /* istanbul ignore next */ []);
	invalidMessageKey = computed(() => this.dateOnly() ? "tumAetUi.datePicker.invalidDate" : this.timeOnly() ? "tumAetUi.datePicker.invalidTime" : "tumAetUi.datePicker.invalid", ...ngDevMode ? [{ debugName: "invalidMessageKey" }] : /* istanbul ignore next */ []);
	openLabelKey = computed(() => this.dateOnly() ? "tumAetUi.datePicker.open" : this.timeOnly() ? "tumAetUi.datePicker.openTime" : "tumAetUi.datePicker.open", ...ngDevMode ? [{ debugName: "openLabelKey" }] : /* istanbul ignore next */ []);
	showClear = computed(() => !!this.inputText(), ...ngDevMode ? [{ debugName: "showClear" }] : /* istanbul ignore next */ []);
	displayHour = computed(() => TIME_REGEX.test(this.timeText()) ? this.timeText().split(":")[0] : "", ...ngDevMode ? [{ debugName: "displayHour" }] : /* istanbul ignore next */ []);
	displayMinute = computed(() => TIME_REGEX.test(this.timeText()) ? this.timeText().split(":")[1] : "", ...ngDevMode ? [{ debugName: "displayMinute" }] : /* istanbul ignore next */ []);
	constructor() {
		this.destroyRef.onDestroy(() => this.overlayRef?.dispose());
		effect(() => this.inputValidityChange.emit(this.isInputValid()));
		effect(() => {
			if (this.disabled()) this.close();
		});
		effect((onCleanup) => {
			if (!this.inline() && !this.isOpen() || !this.showNow() || this.disabled()) return;
			const min = this.min();
			const max = this.max();
			const firstDay = min && dayjs(min.toDate()).startOf("day");
			const afterLastDay = max && dayjs(max.toDate()).add(1, "day").startOf("day");
			let timeout;
			const refresh = () => {
				const now = dayjs();
				this.nowAllowed.set(!isDayOutsideRange(now, min, max));
				const next = firstDay?.isAfter(now) ? firstDay : afterLastDay;
				if (next?.isAfter(now)) timeout = setTimeout(refresh, Math.min(next.diff(now), 2147483647));
			};
			refresh();
			onCleanup(() => clearTimeout(timeout));
		});
		afterRenderEffect(() => {
			const field = this.hourField()?.nativeElement;
			if (field && this.pendingHourFocus) {
				this.pendingHourFocus = false;
				field.focus();
			}
		});
	}
	isValid = computed(() => !this.invalid() && this.isInputValid(), ...ngDevMode ? [{ debugName: "isValid" }] : /* istanbul ignore next */ []);
	onInput(raw) {
		this.isEditingText.set(true);
		this.inputText.set(raw);
		const parsed = parseDisplay(raw, this.timeOnly(), this.value(), this.dateOnly());
		if (parsed) this.commit(parsed);
		else if (!raw.trim()) {
			if (this.value() !== void 0) this.value.set(void 0);
			else this.isInputValid.set(true);
		} else this.isInputValid.set(false);
	}
	onBlur(raw) {
		this.isEditingText.set(false);
		const trimmed = normalizeDisplayText(raw);
		const current = this.value();
		if (trimmed && !matchesDisplayFormat(trimmed, this.timeOnly(), this.dateOnly())) this.isInputValid.set(false);
		else if (trimmed && current && this.isInputValid()) {
			const field = this.dateInput()?.nativeElement;
			if (field) field.value = formatDisplay(current, this.timeOnly(), this.dateOnly());
		}
		this.touch.emit();
	}
	stepHour(delta) {
		const { hour, minute } = this.currentTimeParts();
		this.commitTime((hour + delta + 24) % 24, minute);
	}
	stepMinute(delta) {
		const { hour, minute } = this.currentTimeParts();
		this.commitTime(hour, (minute + delta + 60) % 60);
	}
	onHourInput(input) {
		const parsed = this.parseTimePart(input.value, 23);
		if (parsed === void 0) {
			input.value = this.displayHour();
			return;
		}
		this.commitTime(parsed, this.currentTimeParts().minute);
		input.value = this.displayHour();
	}
	onMinuteInput(input) {
		const parsed = this.parseTimePart(input.value, 59);
		if (parsed === void 0) {
			input.value = this.displayMinute();
			return;
		}
		this.commitTime(this.currentTimeParts().hour, parsed);
		input.value = this.displayMinute();
	}
	onTimeKeydown(event, input, field) {
		const delta = event.key === "ArrowUp" ? 1 : event.key === "ArrowDown" ? -1 : 0;
		if (delta === 0) return;
		event.preventDefault();
		const { hour, minute } = this.currentTimeParts();
		if (field === "hour") {
			const base = this.parseTimePart(input.value, 23) ?? hour;
			this.commitTime((base + delta + 24) % 24, minute);
			input.value = this.displayHour();
		} else {
			const base = this.parseTimePart(input.value, 59) ?? minute;
			this.commitTime(hour, (base + delta + 60) % 60);
			input.value = this.displayMinute();
		}
	}
	currentTimeParts() {
		const text = this.timeText();
		if (!TIME_REGEX.test(text)) return {
			hour: 0,
			minute: 0
		};
		const [hour, minute] = text.split(":").map(Number);
		return {
			hour,
			minute
		};
	}
	parseTimePart(raw, max) {
		const trimmed = raw.trim();
		if (!/^\d{1,2}$/.test(trimmed)) return;
		const value = Number(trimmed);
		return value <= max ? value : void 0;
	}
	commitTime(hour, minute) {
		this.timeText.set(`${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`);
		const base = this.value() ?? dayjs().startOf("day");
		this.commit(base.hour(hour).minute(minute).second(0).millisecond(0));
	}
	onDaySelect(day) {
		if (this.dateOnly()) {
			this.commit(day.startOf("day"));
			return;
		}
		const time = this.value() ?? dayjs().startOf("day");
		this.commit(combineDateAndTime(day, time));
	}
	selectNow() {
		const now = dayjs();
		if (!isDayOutsideRange(now, this.min(), this.max())) {
			this.replaceValue(now);
			this.close();
		}
	}
	clear() {
		this.isInputValid.set(true);
		this.inputText.set("");
		if (this.value() !== void 0) this.value.set(void 0);
		this.dateInput()?.nativeElement.focus();
	}
	toggle() {
		if (this.isOpen()) this.close();
		else this.open();
	}
	openFromInput(event) {
		event.preventDefault();
		this.open();
	}
	onFieldClick() {
		if (this.openOnClick()) this.open();
	}
	open() {
		if (this.isOpen() || this.disabled()) return;
		const trigger = this.triggerWrapper();
		if (!trigger) return;
		const anchor = this.value() ?? this.startAt() ?? this.nearestAllowedDay(dayjs());
		this.activeMonth.set(anchor.startOf("month"));
		const activeElement = this.document.activeElement;
		this.restoreFocusElement = activeElement && typeof activeElement.focus === "function" ? activeElement : void 0;
		this.overlayRef = this.overlayService.createConnectedOverlay(trigger, "bottom", { hasBackdrop: true });
		this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
		this.overlayRef.backdropClick().subscribe(() => this.close());
		this.overlayRef.keydownEvents().subscribe((event) => {
			if (event.key === "Escape") {
				event.stopPropagation();
				this.close();
			}
		});
		this.pendingHourFocus = this.timeOnly();
		this.isOpen.set(true);
	}
	close() {
		if (!this.isOpen()) return;
		this.overlayRef?.dispose();
		this.overlayRef = void 0;
		this.isOpen.set(false);
		if (!this.disabled() && this.restoreFocusElement?.isConnected) this.restoreFocusElement.focus();
		this.restoreFocusElement = void 0;
	}
	nearestAllowedDay(day) {
		const min = this.min();
		const max = this.max();
		if (min && day.isBefore(min, "day")) return min;
		if (max && day.isAfter(max, "day")) return max;
		return day;
	}
	focus(options) {
		this.dateInput()?.nativeElement.focus(options);
	}
	replaceValue(next) {
		this.isInputValid.set(true);
		this.inputText.set(next ? formatDisplay(next, this.timeOnly(), this.dateOnly()) : "");
		this.timeText.set(next?.format("HH:mm") ?? "");
		if (next) this.activeMonth.set(next.startOf("month"));
		this.value.set(next);
	}
	commit(next) {
		this.isInputValid.set(true);
		if (valuesEqual(this.value(), next)) {
			this.inputText.set(formatDisplay(next, this.timeOnly(), this.dateOnly()));
			return;
		}
		this.activeMonth.set(next.startOf("month"));
		this.timeText.set(next.format("HH:mm"));
		this.value.set(next);
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDatePickerComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiDatePickerComponent,
		isStandalone: true,
		selector: "tumaet-ui-date-picker",
		inputs: {
			value: {
				classPropertyName: "value",
				publicName: "value",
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
			disabled: {
				classPropertyName: "disabled",
				publicName: "disabled",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			hideLabelName: {
				classPropertyName: "hideLabelName",
				publicName: "hideLabelName",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			hideValidationMessage: {
				classPropertyName: "hideValidationMessage",
				publicName: "hideValidationMessage",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			hideNow: {
				classPropertyName: "hideNow",
				publicName: "hideNow",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			validateOnBlur: {
				classPropertyName: "validateOnBlur",
				publicName: "validateOnBlur",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			shouldDisplayTimeZoneWarning: {
				classPropertyName: "shouldDisplayTimeZoneWarning",
				publicName: "shouldDisplayTimeZoneWarning",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			timeOnly: {
				classPropertyName: "timeOnly",
				publicName: "timeOnly",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			dateOnly: {
				classPropertyName: "dateOnly",
				publicName: "dateOnly",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			inline: {
				classPropertyName: "inline",
				publicName: "inline",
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
			openOnClick: {
				classPropertyName: "openOnClick",
				publicName: "openOnClick",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			startAt: {
				classPropertyName: "startAt",
				publicName: "startAt",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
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
			inputId: {
				classPropertyName: "inputId",
				publicName: "inputId",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			labelName: {
				classPropertyName: "labelName",
				publicName: "labelName",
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
			ariaDescribedBy: {
				classPropertyName: "ariaDescribedBy",
				publicName: "ariaDescribedBy",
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
			ariaRequired: {
				classPropertyName: "ariaRequired",
				publicName: "ariaRequired",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			value: "valueChange",
			inputValidityChange: "inputValidityChange",
			touch: "touch"
		},
		host: {
			properties: {
				"class.tumaet-ui-date-picker--date-only": "dateOnly()",
				"class.tumaet-ui-date-picker--time-only": "timeOnly()",
				"class.tumaet-ui-date-picker--inline": "inline()",
				"class.tumaet-ui-date-picker--small": "size() === 'small'"
			},
			classAttribute: "tumaet-ui-date-picker"
		},
		viewQueries: [
			{
				propertyName: "panel",
				first: true,
				predicate: ["panel"],
				descendants: true,
				read: TemplateRef,
				isSignal: true
			},
			{
				propertyName: "dateInput",
				first: true,
				predicate: ["dateInput"],
				descendants: true,
				isSignal: true
			},
			{
				propertyName: "triggerWrapper",
				first: true,
				predicate: ["triggerWrapper"],
				descendants: true,
				isSignal: true
			},
			{
				propertyName: "hourField",
				first: true,
				predicate: ["hourInput"],
				descendants: true,
				isSignal: true
			}
		],
		ngImport: i0,
		template: "@if (inline()) {\n    <!-- No field, no border box: the controls sit in place at their natural width, aligned to the start. A named\n         group so a screen reader announces the whole stepper set by the field's label, not the bare hour/minute. -->\n    <div\n        class=\"tumaet:flex tumaet:flex-col tumaet:items-start tumaet:gap-1\"\n        role=\"group\"\n        [attr.aria-labelledby]=\"ariaLabelledBy() || null\"\n        [attr.aria-label]=\"ariaLabelledBy() ? null : ariaLabel()\"\n    >\n        @if (!hideLabelName() && labelName()) {\n            <label [attr.for]=\"inputId()\" class=\"tumaet:font-semibold tumaet:text-text\">{{ labelName()! | tumAetUiTranslate }}</label>\n        }\n        @if (!timeOnly()) {\n            <tumaet-ui-calendar\n                [selected]=\"value()\"\n                [min]=\"min()\"\n                [max]=\"max()\"\n                [activeMonth]=\"activeMonth()\"\n                (daySelected)=\"onDaySelect($event)\"\n                (monthChange)=\"activeMonth.set($event)\"\n            />\n        }\n        @if (!dateOnly()) {\n            <ng-container [ngTemplateOutlet]=\"timeControls\" />\n        }\n        <ng-container [ngTemplateOutlet]=\"nowAction\" />\n        @if (!hideValidationMessage() && showErrorBorder()) {\n            <span [id]=\"inputId() + '-error'\" role=\"alert\" class=\"tumaet:mt-1 tumaet:block tumaet:text-sm tumaet:text-state-danger\">\n                {{ invalidMessageKey() | tumAetUiTranslate }}\n            </span>\n        }\n    </div>\n} @else {\n    <div class=\"tumaet:flex tumaet:flex-col tumaet:gap-1\">\n        @if ((!hideLabelName() && labelName()) || shouldDisplayTimeZoneWarning()) {\n            <div class=\"tumaet:flex tumaet:items-center tumaet:gap-1\">\n                @if (!hideLabelName() && labelName()) {\n                    <label [attr.for]=\"inputId()\" class=\"tumaet:font-semibold tumaet:text-text\">{{ labelName()! | tumAetUiTranslate }}</label>\n                    <ng-content select=\"[tumAetUiDatePickerLabelAddon]\" />\n                }\n                @if (shouldDisplayTimeZoneWarning()) {\n                    <!-- Font Awesome sizes `.fa-stack` in a stylesheet outside the cascade layers, so the size has to be important. -->\n                    <fa-stack\n                        class=\"tumaet:h-4! tumaet:w-4!\"\n                        tabindex=\"0\"\n                        role=\"img\"\n                        [attr.aria-label]=\"'tumAetUi.datePicker.timeZoneWarning' | tumAetUiTranslate: { timeZone: currentTimeZone }\"\n                        [tumAetUiTooltip]=\"'tumAetUi.datePicker.timeZoneWarning' | tumAetUiTranslate: { timeZone: currentTimeZone }\"\n                    >\n                        <fa-icon [icon]=\"faGlobe\" stackItemSize=\"1x\" class=\"tumaet:text-muted\" />\n                        <fa-icon [icon]=\"faClock\" stackItemSize=\"1x\" transform=\"shrink-6 down-5 right-5\" class=\"tumaet:text-muted\" />\n                    </fa-stack>\n                }\n            </div>\n        }\n\n        <div #triggerWrapper class=\"tumaet:relative tumaet:flex tumaet:items-center\">\n            <input\n                #dateInput\n                [id]=\"inputId()\"\n                type=\"text\"\n                role=\"combobox\"\n                [value]=\"inputText()\"\n                [disabled]=\"disabled()\"\n                [placeholder]=\"placeholderKey() | tumAetUiTranslate\"\n                aria-haspopup=\"dialog\"\n                [attr.aria-expanded]=\"isOpen()\"\n                [attr.aria-controls]=\"isOpen() ? panelId() : null\"\n                [attr.aria-invalid]=\"showErrorBorder()\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n                [attr.aria-label]=\"ariaLabelledBy() ? null : ariaLabel()\"\n                [attr.aria-labelledby]=\"ariaLabelledBy() || null\"\n                [attr.aria-describedby]=\"describedBy()\"\n                (input)=\"onInput(dateInput.value)\"\n                (blur)=\"onBlur(dateInput.value)\"\n                (click)=\"onFieldClick()\"\n                (keydown.arrowdown)=\"openFromInput($event)\"\n                class=\"tumaet-ui-date-picker-input tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:bg-control-background tumaet:text-text tumaet:placeholder:text-muted tumaet:disabled:bg-disabled-background tumaet:disabled:text-disabled tumaet:disabled:opacity-100 tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [class]=\"inputClasses()\"\n            />\n            @if (showClear() && !disabled()) {\n                <button\n                    type=\"button\"\n                    class=\"tumaet:absolute tumaet:end-9 tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text-hover\"\n                    (click)=\"clear()\"\n                    [attr.aria-label]=\"'tumAetUi.datePicker.clear' | tumAetUiTranslate\"\n                >\n                    <fa-icon [icon]=\"faXmark\" />\n                </button>\n            }\n            <button\n                type=\"button\"\n                tabindex=\"-1\"\n                class=\"tumaet:absolute tumaet:end-2 tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-accent tumaet:disabled:cursor-not-allowed tumaet:disabled:text-disabled\"\n                [disabled]=\"disabled()\"\n                (click)=\"toggle()\"\n                [attr.aria-label]=\"openLabelKey() | tumAetUiTranslate\"\n                aria-haspopup=\"dialog\"\n                [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n                [attr.aria-controls]=\"isOpen() ? panelId() : null\"\n            >\n                <fa-icon [icon]=\"timeOnly() ? faClock : faCalendar\" />\n            </button>\n        </div>\n\n        @if (showValidationMessage()) {\n            <span [id]=\"inputId() + '-error'\" role=\"alert\" class=\"tumaet:text-sm tumaet:text-state-danger\">\n                {{ invalidMessageKey() | tumAetUiTranslate }}\n            </span>\n        }\n    </div>\n}\n\n<ng-template #panel>\n    <div\n        [id]=\"panelId()\"\n        class=\"tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:p-3 tumaet:shadow-lg\"\n        role=\"dialog\"\n        aria-modal=\"true\"\n        [attr.aria-label]=\"dialogLabelKey() | tumAetUiTranslate\"\n        cdkTrapFocus\n    >\n        @if (!timeOnly()) {\n            <tumaet-ui-calendar\n                [selected]=\"value()\"\n                [min]=\"min()\"\n                [max]=\"max()\"\n                [activeMonth]=\"activeMonth()\"\n                [focusOnInit]=\"true\"\n                (daySelected)=\"onDaySelect($event)\"\n                (monthChange)=\"activeMonth.set($event)\"\n            />\n        }\n        @if (!dateOnly()) {\n            <ng-container [ngTemplateOutlet]=\"timeControls\" />\n        }\n        <div class=\"tumaet:mt-3 tumaet:flex tumaet:justify-end tumaet:gap-2\">\n            <ng-container [ngTemplateOutlet]=\"nowAction\" />\n            <tumaet-ui-button severity=\"secondary\" variant=\"text\" size=\"small\" (clicked)=\"close()\">\n                <span>{{ 'tumAetUi.datePicker.done' | tumAetUiTranslate }}</span>\n            </tumaet-ui-button>\n        </div>\n    </div>\n</ng-template>\n\n<ng-template #nowAction>\n    @if (showNow()) {\n        <tumaet-ui-button variant=\"outlined\" size=\"small\" [disabled]=\"disabled() || !nowAllowed()\" (clicked)=\"selectNow()\">\n            <span>{{ 'tumAetUi.datePicker.now' | tumAetUiTranslate }}</span>\n        </tumaet-ui-button>\n    }\n</ng-template>\n\n<ng-template #timeControls>\n    <div\n        class=\"tumaet:flex tumaet:items-center tumaet:justify-center tumaet:gap-2\"\n        [class]=\"timeOnly() ? '' : 'tumaet:mt-3'\"\n        role=\"group\"\n        [attr.aria-label]=\"'tumAetUi.datePicker.time' | tumAetUiTranslate\"\n    >\n        <div class=\"tumaet:flex tumaet:flex-col tumaet:items-center\">\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepHour(1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.incrementHour' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronUp\" />\n            </button>\n            <input\n                #hourInput\n                type=\"text\"\n                inputmode=\"numeric\"\n                maxlength=\"2\"\n                placeholder=\"HH\"\n                [value]=\"displayHour()\"\n                [disabled]=\"disabled()\"\n                (change)=\"onHourInput(hourInput)\"\n                (keydown)=\"onTimeKeydown($event, hourInput, 'hour')\"\n                class=\"tumaet:box-border tumaet:w-9 tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:py-1 tumaet:text-center tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.hour' | tumAetUiTranslate\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n            />\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepHour(-1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.decrementHour' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronDown\" />\n            </button>\n        </div>\n        <span class=\"tumaet:pb-0.5 tumaet:font-semibold tumaet:text-text\">:</span>\n        <div class=\"tumaet:flex tumaet:flex-col tumaet:items-center\">\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepMinute(1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.incrementMinute' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronUp\" />\n            </button>\n            <input\n                #minuteInput\n                type=\"text\"\n                inputmode=\"numeric\"\n                maxlength=\"2\"\n                placeholder=\"MM\"\n                [value]=\"displayMinute()\"\n                [disabled]=\"disabled()\"\n                (change)=\"onMinuteInput(minuteInput)\"\n                (keydown)=\"onTimeKeydown($event, minuteInput, 'minute')\"\n                class=\"tumaet:box-border tumaet:w-9 tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:py-1 tumaet:text-center tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.minute' | tumAetUiTranslate\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n            />\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepMinute(-1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.decrementMinute' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronDown\" />\n            </button>\n        </div>\n    </div>\n</ng-template>\n",
		styles: ["@layer tumaet-ui{:host{display:block;min-width:15rem}:host(.tumaet-ui-date-picker--date-only){min-width:11.5rem}:host(.tumaet-ui-date-picker--time-only){min-width:8rem}:host(.tumaet-ui-date-picker--small.tumaet-ui-date-picker--date-only){min-width:10rem}:host(.tumaet-ui-date-picker--inline){min-width:0}.tumaet-ui-date-picker-input{border-start-start-radius:var(--_tumaet-ui-input-group-start-radius, var(--tumaet-ui-radius-md));border-end-start-radius:var(--_tumaet-ui-input-group-start-radius, var(--tumaet-ui-radius-md));border-start-end-radius:var(--_tumaet-ui-input-group-end-radius, var(--tumaet-ui-radius-md));border-end-end-radius:var(--_tumaet-ui-input-group-end-radius, var(--tumaet-ui-radius-md))}}\n"],
		dependencies: [
			{
				kind: "ngmodule",
				type: A11yModule
			},
			{
				kind: "directive",
				type: i1.CdkTrapFocus,
				selector: "[cdkTrapFocus]",
				inputs: ["cdkTrapFocus", "cdkTrapFocusAutoCapture"],
				exportAs: ["cdkTrapFocus"]
			},
			{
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
			},
			{
				kind: "component",
				type: FaStackComponent,
				selector: "fa-stack",
				inputs: ["size"]
			},
			{
				kind: "directive",
				type: FaStackItemSizeDirective,
				selector: "fa-icon[stackItemSize],fa-duotone-icon[stackItemSize]",
				inputs: ["stackItemSize", "size"]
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
				kind: "component",
				type: TumAetUiButtonComponent,
				selector: "tumaet-ui-button",
				inputs: [
					"severity",
					"size",
					"variant",
					"disabled",
					"rounded",
					"loading",
					"icon",
					"type",
					"ariaLabel",
					"ariaExpanded",
					"ariaPressed",
					"ariaControls",
					"ariaDescribedBy"
				],
				outputs: ["clicked"]
			},
			{
				kind: "component",
				type: TumAetUiCalendarComponent,
				selector: "tumaet-ui-calendar",
				inputs: [
					"selected",
					"activeMonth",
					"focusOnInit",
					"min",
					"max"
				],
				outputs: ["daySelected", "monthChange"]
			},
			{
				kind: "directive",
				type: TumAetUiTooltipDirective,
				selector: "[tumAetUiTooltip]",
				inputs: [
					"tumAetUiTooltip",
					"tumAetUiTooltipPlacement",
					"tumAetUiTooltipDescribesHost",
					"showDelayMs",
					"hideDelayMs"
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
	type: TumAetUiDatePickerComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-date-picker",
			host: {
				class: "tumaet-ui-date-picker",
				"[class.tumaet-ui-date-picker--date-only]": "dateOnly()",
				"[class.tumaet-ui-date-picker--time-only]": "timeOnly()",
				"[class.tumaet-ui-date-picker--inline]": "inline()",
				"[class.tumaet-ui-date-picker--small]": "size() === 'small'"
			},
			imports: [
				A11yModule,
				FaIconComponent,
				FaStackComponent,
				FaStackItemSizeDirective,
				NgTemplateOutlet,
				TumAetUiButtonComponent,
				TumAetUiCalendarComponent,
				TumAetUiTooltipDirective,
				TumAetUiTranslatePipe
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "@if (inline()) {\n    <!-- No field, no border box: the controls sit in place at their natural width, aligned to the start. A named\n         group so a screen reader announces the whole stepper set by the field's label, not the bare hour/minute. -->\n    <div\n        class=\"tumaet:flex tumaet:flex-col tumaet:items-start tumaet:gap-1\"\n        role=\"group\"\n        [attr.aria-labelledby]=\"ariaLabelledBy() || null\"\n        [attr.aria-label]=\"ariaLabelledBy() ? null : ariaLabel()\"\n    >\n        @if (!hideLabelName() && labelName()) {\n            <label [attr.for]=\"inputId()\" class=\"tumaet:font-semibold tumaet:text-text\">{{ labelName()! | tumAetUiTranslate }}</label>\n        }\n        @if (!timeOnly()) {\n            <tumaet-ui-calendar\n                [selected]=\"value()\"\n                [min]=\"min()\"\n                [max]=\"max()\"\n                [activeMonth]=\"activeMonth()\"\n                (daySelected)=\"onDaySelect($event)\"\n                (monthChange)=\"activeMonth.set($event)\"\n            />\n        }\n        @if (!dateOnly()) {\n            <ng-container [ngTemplateOutlet]=\"timeControls\" />\n        }\n        <ng-container [ngTemplateOutlet]=\"nowAction\" />\n        @if (!hideValidationMessage() && showErrorBorder()) {\n            <span [id]=\"inputId() + '-error'\" role=\"alert\" class=\"tumaet:mt-1 tumaet:block tumaet:text-sm tumaet:text-state-danger\">\n                {{ invalidMessageKey() | tumAetUiTranslate }}\n            </span>\n        }\n    </div>\n} @else {\n    <div class=\"tumaet:flex tumaet:flex-col tumaet:gap-1\">\n        @if ((!hideLabelName() && labelName()) || shouldDisplayTimeZoneWarning()) {\n            <div class=\"tumaet:flex tumaet:items-center tumaet:gap-1\">\n                @if (!hideLabelName() && labelName()) {\n                    <label [attr.for]=\"inputId()\" class=\"tumaet:font-semibold tumaet:text-text\">{{ labelName()! | tumAetUiTranslate }}</label>\n                    <ng-content select=\"[tumAetUiDatePickerLabelAddon]\" />\n                }\n                @if (shouldDisplayTimeZoneWarning()) {\n                    <!-- Font Awesome sizes `.fa-stack` in a stylesheet outside the cascade layers, so the size has to be important. -->\n                    <fa-stack\n                        class=\"tumaet:h-4! tumaet:w-4!\"\n                        tabindex=\"0\"\n                        role=\"img\"\n                        [attr.aria-label]=\"'tumAetUi.datePicker.timeZoneWarning' | tumAetUiTranslate: { timeZone: currentTimeZone }\"\n                        [tumAetUiTooltip]=\"'tumAetUi.datePicker.timeZoneWarning' | tumAetUiTranslate: { timeZone: currentTimeZone }\"\n                    >\n                        <fa-icon [icon]=\"faGlobe\" stackItemSize=\"1x\" class=\"tumaet:text-muted\" />\n                        <fa-icon [icon]=\"faClock\" stackItemSize=\"1x\" transform=\"shrink-6 down-5 right-5\" class=\"tumaet:text-muted\" />\n                    </fa-stack>\n                }\n            </div>\n        }\n\n        <div #triggerWrapper class=\"tumaet:relative tumaet:flex tumaet:items-center\">\n            <input\n                #dateInput\n                [id]=\"inputId()\"\n                type=\"text\"\n                role=\"combobox\"\n                [value]=\"inputText()\"\n                [disabled]=\"disabled()\"\n                [placeholder]=\"placeholderKey() | tumAetUiTranslate\"\n                aria-haspopup=\"dialog\"\n                [attr.aria-expanded]=\"isOpen()\"\n                [attr.aria-controls]=\"isOpen() ? panelId() : null\"\n                [attr.aria-invalid]=\"showErrorBorder()\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n                [attr.aria-label]=\"ariaLabelledBy() ? null : ariaLabel()\"\n                [attr.aria-labelledby]=\"ariaLabelledBy() || null\"\n                [attr.aria-describedby]=\"describedBy()\"\n                (input)=\"onInput(dateInput.value)\"\n                (blur)=\"onBlur(dateInput.value)\"\n                (click)=\"onFieldClick()\"\n                (keydown.arrowdown)=\"openFromInput($event)\"\n                class=\"tumaet-ui-date-picker-input tumaet:box-border tumaet:w-full tumaet:rounded-md tumaet:border tumaet:bg-control-background tumaet:text-text tumaet:placeholder:text-muted tumaet:disabled:bg-disabled-background tumaet:disabled:text-disabled tumaet:disabled:opacity-100 tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [class]=\"inputClasses()\"\n            />\n            @if (showClear() && !disabled()) {\n                <button\n                    type=\"button\"\n                    class=\"tumaet:absolute tumaet:end-9 tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-text-hover\"\n                    (click)=\"clear()\"\n                    [attr.aria-label]=\"'tumAetUi.datePicker.clear' | tumAetUiTranslate\"\n                >\n                    <fa-icon [icon]=\"faXmark\" />\n                </button>\n            }\n            <button\n                type=\"button\"\n                tabindex=\"-1\"\n                class=\"tumaet:absolute tumaet:end-2 tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-0 tumaet:text-muted tumaet:hover:text-accent tumaet:disabled:cursor-not-allowed tumaet:disabled:text-disabled\"\n                [disabled]=\"disabled()\"\n                (click)=\"toggle()\"\n                [attr.aria-label]=\"openLabelKey() | tumAetUiTranslate\"\n                aria-haspopup=\"dialog\"\n                [attr.aria-expanded]=\"isOpen() ? 'true' : 'false'\"\n                [attr.aria-controls]=\"isOpen() ? panelId() : null\"\n            >\n                <fa-icon [icon]=\"timeOnly() ? faClock : faCalendar\" />\n            </button>\n        </div>\n\n        @if (showValidationMessage()) {\n            <span [id]=\"inputId() + '-error'\" role=\"alert\" class=\"tumaet:text-sm tumaet:text-state-danger\">\n                {{ invalidMessageKey() | tumAetUiTranslate }}\n            </span>\n        }\n    </div>\n}\n\n<ng-template #panel>\n    <div\n        [id]=\"panelId()\"\n        class=\"tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:p-3 tumaet:shadow-lg\"\n        role=\"dialog\"\n        aria-modal=\"true\"\n        [attr.aria-label]=\"dialogLabelKey() | tumAetUiTranslate\"\n        cdkTrapFocus\n    >\n        @if (!timeOnly()) {\n            <tumaet-ui-calendar\n                [selected]=\"value()\"\n                [min]=\"min()\"\n                [max]=\"max()\"\n                [activeMonth]=\"activeMonth()\"\n                [focusOnInit]=\"true\"\n                (daySelected)=\"onDaySelect($event)\"\n                (monthChange)=\"activeMonth.set($event)\"\n            />\n        }\n        @if (!dateOnly()) {\n            <ng-container [ngTemplateOutlet]=\"timeControls\" />\n        }\n        <div class=\"tumaet:mt-3 tumaet:flex tumaet:justify-end tumaet:gap-2\">\n            <ng-container [ngTemplateOutlet]=\"nowAction\" />\n            <tumaet-ui-button severity=\"secondary\" variant=\"text\" size=\"small\" (clicked)=\"close()\">\n                <span>{{ 'tumAetUi.datePicker.done' | tumAetUiTranslate }}</span>\n            </tumaet-ui-button>\n        </div>\n    </div>\n</ng-template>\n\n<ng-template #nowAction>\n    @if (showNow()) {\n        <tumaet-ui-button variant=\"outlined\" size=\"small\" [disabled]=\"disabled() || !nowAllowed()\" (clicked)=\"selectNow()\">\n            <span>{{ 'tumAetUi.datePicker.now' | tumAetUiTranslate }}</span>\n        </tumaet-ui-button>\n    }\n</ng-template>\n\n<ng-template #timeControls>\n    <div\n        class=\"tumaet:flex tumaet:items-center tumaet:justify-center tumaet:gap-2\"\n        [class]=\"timeOnly() ? '' : 'tumaet:mt-3'\"\n        role=\"group\"\n        [attr.aria-label]=\"'tumAetUi.datePicker.time' | tumAetUiTranslate\"\n    >\n        <div class=\"tumaet:flex tumaet:flex-col tumaet:items-center\">\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepHour(1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.incrementHour' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronUp\" />\n            </button>\n            <input\n                #hourInput\n                type=\"text\"\n                inputmode=\"numeric\"\n                maxlength=\"2\"\n                placeholder=\"HH\"\n                [value]=\"displayHour()\"\n                [disabled]=\"disabled()\"\n                (change)=\"onHourInput(hourInput)\"\n                (keydown)=\"onTimeKeydown($event, hourInput, 'hour')\"\n                class=\"tumaet:box-border tumaet:w-9 tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:py-1 tumaet:text-center tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.hour' | tumAetUiTranslate\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n            />\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepHour(-1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.decrementHour' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronDown\" />\n            </button>\n        </div>\n        <span class=\"tumaet:pb-0.5 tumaet:font-semibold tumaet:text-text\">:</span>\n        <div class=\"tumaet:flex tumaet:flex-col tumaet:items-center\">\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepMinute(1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.incrementMinute' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronUp\" />\n            </button>\n            <input\n                #minuteInput\n                type=\"text\"\n                inputmode=\"numeric\"\n                maxlength=\"2\"\n                placeholder=\"MM\"\n                [value]=\"displayMinute()\"\n                [disabled]=\"disabled()\"\n                (change)=\"onMinuteInput(minuteInput)\"\n                (keydown)=\"onTimeKeydown($event, minuteInput, 'minute')\"\n                class=\"tumaet:box-border tumaet:w-9 tumaet:appearance-none tumaet:rounded-md tumaet:border tumaet:border-control-border tumaet:bg-control-background tumaet:py-1 tumaet:text-center tumaet:text-text tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus tumaet:focus-visible:outline-offset-2\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.minute' | tumAetUiTranslate\"\n                [attr.aria-required]=\"ariaRequired() ? 'true' : null\"\n            />\n            <button\n                type=\"button\"\n                class=\"tumaet:flex tumaet:h-6 tumaet:w-6 tumaet:appearance-none tumaet:items-center tumaet:justify-center tumaet:border-0 tumaet:bg-transparent tumaet:p-1 tumaet:text-muted tumaet:hover:text-accent\"\n                [disabled]=\"disabled()\"\n                (click)=\"stepMinute(-1)\"\n                [attr.aria-label]=\"'tumAetUi.datePicker.decrementMinute' | tumAetUiTranslate\"\n            >\n                <fa-icon [icon]=\"faChevronDown\" />\n            </button>\n        </div>\n    </div>\n</ng-template>\n",
			styles: ["@layer tumaet-ui{:host{display:block;min-width:15rem}:host(.tumaet-ui-date-picker--date-only){min-width:11.5rem}:host(.tumaet-ui-date-picker--time-only){min-width:8rem}:host(.tumaet-ui-date-picker--small.tumaet-ui-date-picker--date-only){min-width:10rem}:host(.tumaet-ui-date-picker--inline){min-width:0}.tumaet-ui-date-picker-input{border-start-start-radius:var(--_tumaet-ui-input-group-start-radius, var(--tumaet-ui-radius-md));border-end-start-radius:var(--_tumaet-ui-input-group-start-radius, var(--tumaet-ui-radius-md));border-start-end-radius:var(--_tumaet-ui-input-group-end-radius, var(--tumaet-ui-radius-md));border-end-end-radius:var(--_tumaet-ui-input-group-end-radius, var(--tumaet-ui-radius-md))}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		value: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "value",
				required: false
			}]
		}, {
			type: i0.Output,
			args: ["valueChange"]
		}],
		invalid: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "invalid",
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
		hideLabelName: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "hideLabelName",
				required: false
			}]
		}],
		hideValidationMessage: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "hideValidationMessage",
				required: false
			}]
		}],
		hideNow: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "hideNow",
				required: false
			}]
		}],
		validateOnBlur: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "validateOnBlur",
				required: false
			}]
		}],
		shouldDisplayTimeZoneWarning: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "shouldDisplayTimeZoneWarning",
				required: false
			}]
		}],
		timeOnly: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "timeOnly",
				required: false
			}]
		}],
		dateOnly: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "dateOnly",
				required: false
			}]
		}],
		inline: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "inline",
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
		openOnClick: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "openOnClick",
				required: false
			}]
		}],
		startAt: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "startAt",
				required: false
			}]
		}],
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
		inputId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "inputId",
				required: false
			}]
		}],
		labelName: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "labelName",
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
		ariaDescribedBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaDescribedBy",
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
		ariaRequired: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaRequired",
				required: false
			}]
		}],
		inputValidityChange: [{
			type: i0.Output,
			args: ["inputValidityChange"]
		}],
		touch: [{
			type: i0.Output,
			args: ["touch"]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}],
		dateInput: [{
			type: i0.ViewChild,
			args: ["dateInput", { isSignal: true }]
		}],
		triggerWrapper: [{
			type: i0.ViewChild,
			args: ["triggerWrapper", { isSignal: true }]
		}],
		hourField: [{
			type: i0.ViewChild,
			args: ["hourInput", { isSignal: true }]
		}]
	}
});
export { TumAetUiDatePickerComponent as t };

//# sourceMappingURL=date-picker-CqxVccUj.mjs.map