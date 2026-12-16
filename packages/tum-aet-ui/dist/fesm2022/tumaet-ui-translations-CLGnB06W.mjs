import { InjectionToken, makeEnvironmentProviders } from "@angular/core";
const TUM_AET_UI_DEFAULT_TRANSLATIONS = {
	"tumAetUi.avatar.unknown": "Unknown person",
	"tumAetUi.autocomplete.empty": "No results found",
	"tumAetUi.autocomplete.remove": "Remove",
	"tumAetUi.chip.remove": "Remove",
	"tumAetUi.datePicker.timeZoneWarning": "The displayed date and time use the {timeZone} time zone.",
	"tumAetUi.datePicker.clear": "Clear date",
	"tumAetUi.datePicker.decrementHour": "Decrement hour",
	"tumAetUi.datePicker.decrementMinute": "Decrement minute",
	"tumAetUi.datePicker.dateDialog": "Choose date",
	"tumAetUi.datePicker.dialog": "Choose date and time",
	"tumAetUi.datePicker.done": "Done",
	"tumAetUi.datePicker.now": "Now",
	"tumAetUi.datePicker.hour": "Hour",
	"tumAetUi.datePicker.incrementHour": "Increment hour",
	"tumAetUi.datePicker.incrementMinute": "Increment minute",
	"tumAetUi.datePicker.invalid": "Enter a valid date and time.",
	"tumAetUi.datePicker.invalidDate": "Enter a valid date.",
	"tumAetUi.datePicker.invalidTime": "Enter a valid time.",
	"tumAetUi.datePicker.minute": "Minute",
	"tumAetUi.datePicker.open": "Open calendar",
	"tumAetUi.datePicker.openTime": "Open clock",
	"tumAetUi.datePicker.datePlaceholder": "DD.MM.YYYY",
	"tumAetUi.datePicker.placeholder": "DD.MM.YYYY HH:mm",
	"tumAetUi.datePicker.nextMonth": "Next month: {month}",
	"tumAetUi.datePicker.previousMonth": "Previous month: {month}",
	"tumAetUi.datePicker.time": "Time",
	"tumAetUi.datePicker.timeDialog": "Choose time",
	"tumAetUi.datePicker.timePlaceholder": "HH:mm",
	"tumAetUi.dialog.close": "Close",
	"tumAetUi.splitter.resize": "Resize panels",
	"tumAetUi.message.dismiss": "Dismiss",
	"tumAetUi.multiSelect.selected": "{count} selected",
	"tumAetUi.panel.collapse": "Collapse",
	"tumAetUi.panel.expand": "Expand",
	"tumAetUi.paginator.ariaLabel": "Pagination",
	"tumAetUi.paginator.compactReport": "{first}–{second} of {total}",
	"tumAetUi.paginator.first": "First page",
	"tumAetUi.paginator.last": "Last page",
	"tumAetUi.paginator.next": "Next page",
	"tumAetUi.paginator.previous": "Previous page",
	"tumAetUi.paginator.rowsPerPage": "Rows per page",
	"tumAetUi.searchField.clear": "Clear search",
	"tumAetUi.searchField.placeholder": "Search",
	"tumAetUi.select.clear": "Clear selection",
	"tumAetUi.select.empty": "No available options",
	"tumAetUi.select.filter": "Filter options",
	"tumAetUi.select.noResults": "No matching options",
	"tumAetUi.table.actions": "Actions",
	"tumAetUi.table.empty": "No entries yet",
	"tumAetUi.table.noResults": "No results found",
	"tumAetUi.table.searchPlaceholder": "Search"
};
function interpolate(template, params) {
	if (!params) return template;
	return template.replace(/\{(\w+)\}/g, (match, name) => String(params[name] ?? match));
}
const defaultTranslator = { translate: (key, params) => interpolate(TUM_AET_UI_DEFAULT_TRANSLATIONS[key] ?? key, params) };
const TUM_AET_UI_TRANSLATOR = new InjectionToken("TUM_AET_UI_TRANSLATOR", {
	providedIn: "root",
	factory: () => defaultTranslator
});
function provideTumAetUiTranslator(translator) {
	return makeEnvironmentProviders([{
		provide: TUM_AET_UI_TRANSLATOR,
		useClass: translator
	}]);
}
export { provideTumAetUiTranslator as n, TUM_AET_UI_TRANSLATOR as t };

//# sourceMappingURL=tumaet-ui-translations-CLGnB06W.mjs.map