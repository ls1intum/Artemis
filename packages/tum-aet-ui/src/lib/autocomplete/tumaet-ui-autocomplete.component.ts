import {
    ChangeDetectionStrategy,
    Component,
    DestroyRef,
    ElementRef,
    TemplateRef,
    ViewContainerRef,
    booleanAttribute,
    computed,
    effect,
    forwardRef,
    inject,
    input,
    numberAttribute,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { OverlayRef } from '@angular/cdk/overlay';
import { TemplatePortal } from '@angular/cdk/portal';
import { TumAetUiOverlayService } from '../overlay/tumaet-ui-overlay.service';
import { TumAetUiChipComponent } from '../chip/tumaet-ui-chip.component';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';
import { TUM_AET_UI_FORM_FIELD } from '../form-field/tumaet-ui-form-field.token';

export interface TumAetUiAutoCompleteSearchEvent {
    originalEvent?: Event;
    query: string;
}

export interface TumAetUiAutoCompleteOptionEvent {
    originalEvent?: Event;
    value: unknown;
}

let nextAutoCompleteId = 0;

/**
 * Text field that offers suggestions for what the user types, as a form control for `ngModel` or a reactive form. The consumer answers
 * each `searchRequested` by setting `suggestions`, which are shown as given. Without `multiple`, the form value is the typed text until
 * the user picks a suggestion, which then becomes the value as a whole.
 */
@Component({
    selector: 'tumaet-ui-autocomplete',
    templateUrl: './tumaet-ui-autocomplete.component.html',
    styleUrl: './tumaet-ui-autocomplete.component.css',
    imports: [TumAetUiChipComponent, TumAetUiTranslatePipe, NgTemplateOutlet],
    host: {
        class: 'tumaet-ui-autocomplete',
    },
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => TumAetUiAutoCompleteComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiAutoCompleteComponent implements ControlValueAccessor {
    private readonly overlayService = inject(TumAetUiOverlayService);
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly destroyRef = inject(DestroyRef);
    private readonly document = inject(DOCUMENT);
    private readonly formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });

    /** Suggestions supplied in response to a search request. */
    readonly suggestions = input<readonly unknown[]>([]);

    /** Property name used as the visible label for object values. */
    readonly optionLabel = input<string>();
    /** Boolean property marking suggestions that remain visible but cannot be selected. */
    readonly optionDisabled = input<string>();
    /** Optional rich suggestion content. Selection and accessibility remain owned by the control. */
    readonly optionTemplate = input<TemplateRef<{ $implicit: unknown }>>();

    /** Lets the user pick several suggestions, shown as removable chips in the field. The form value is then an array of them. */
    readonly multiple = input(false, { transform: booleanAttribute });

    readonly placeholder = input<string>();

    readonly disabled = input(false, { transform: booleanAttribute });

    /** Minimum query length before a search request emits. Shorter queries close the panel, unless `completeOnFocus` is set. */
    readonly minLength = input(1, { transform: numberAttribute });

    /** Delay between the latest input and a search request. */
    readonly debounceMs = input(300, { transform: numberAttribute });

    /**
     * Requests suggestions whenever the input receives focus, with the current query, and without delay for queries shorter than
     * `minLength`, so suggestions are offered before the user types.
     */
    readonly completeOnFocus = input(false, { transform: booleanAttribute });

    /**
     * `id` of the text input, so an external `<label for>` associates. Defaults to the id of an enclosing
     * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
     */
    readonly inputId = input<string>();

    /**
     * Reports the field as required to assistive technology. A `tumaet-ui-form-field` marker is decorative, so a
     * required field sets this as well. Validation stays with the form control.
     */
    readonly required = input(false, { transform: booleanAttribute });
    readonly name = input<string>();
    readonly ariaLabel = input<string>();
    /** Accessible name of the remove button on each chip; defaults to the translated "Remove". */
    readonly removeAriaLabel = input<string>();
    /** Message shown while the panel is open and `suggestions` is empty, also before an asynchronous search has answered; defaults to the translated "No results found". */
    readonly emptyMessage = input<string>();
    /** Message shown below the suggestions inside the panel, for example that only the first matches are listed. */
    readonly footerMessage = input<string>();
    /** Requests suggestions for `query`; answer it by setting `suggestions`. `minLength`, `debounceMs` and `completeOnFocus` decide when it emits. */
    readonly searchRequested = output<TumAetUiAutoCompleteSearchEvent>();
    /**
     * Emits the suggestion the user picks as `value`. Typed text emits nothing, and with `multiple` neither does a suggestion that
     * is already picked.
     */
    readonly optionSelected = output<TumAetUiAutoCompleteOptionEvent>();
    /** Emits the value the user removes with `multiple`, through the chip's remove button or Backspace in the empty field. */
    readonly optionRemoved = output<TumAetUiAutoCompleteOptionEvent>();

    private readonly fallbackInputId = `tumaet-ui-autocomplete-${nextAutoCompleteId++}`;
    protected readonly resolvedInputId = computed(() => this.formField?.explicitControlId() ?? this.inputId() ?? this.formField?.labelTargetId() ?? this.fallbackInputId);
    protected readonly describedBy = computed(() => this.formField?.describedBy() ?? null);
    protected readonly isInvalid = computed(() => this.formField?.invalid() ?? false);

    protected readonly listboxId = `tumaet-ui-autocomplete-listbox-${nextAutoCompleteId++}`;

    private readonly container = viewChild.required<ElementRef<HTMLElement>>('container');
    private readonly textInput = viewChild.required<ElementRef<HTMLInputElement>>('textInput');
    private readonly panel = viewChild.required('panel', { read: TemplateRef });
    private overlayRef?: OverlayRef;

    protected readonly selectedValues = signal<unknown[]>([]);
    private readonly singleValue = signal<unknown>(undefined);
    protected readonly query = signal('');
    protected readonly isFocused = signal(false);
    private readonly hasSearched = signal(false);
    protected readonly activeIndex = signal(-1);
    private readonly disabledByForm = signal(false);

    private debounceTimer?: ReturnType<typeof setTimeout>;
    private onChangeCallback: (value: unknown) => void = () => {};
    private onTouchedCallback: () => void = () => {};

    protected readonly isDisabled = computed(() => this.disabled() || this.disabledByForm());
    private readonly labelKey = computed(() => this.optionLabel());
    protected readonly panelVisible = computed(
        () => this.isFocused() && this.hasSearched() && !this.isDisabled() && (this.query().length >= this.minLength() || this.completeOnFocus()),
    );
    protected readonly activeOptionId = computed(() => (this.panelVisible() && this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : undefined));
    protected readonly inputPlaceholder = computed(() => (this.multiple() && this.selectedValues().length > 0 ? undefined : this.placeholder()));
    protected readonly inputText = computed(() => {
        if (this.multiple()) {
            return this.query();
        }
        const value = this.singleValue();
        return value == undefined ? '' : this.valueLabel(value);
    });

    constructor() {
        // Tell an enclosing field which id to label whenever this control was given one of its own.
        effect(() => {
            const ownId = this.inputId();
            if (ownId) {
                this.formField?.adoptControlId(ownId);
            }
        });
        this.destroyRef.onDestroy(() => {
            this.overlayRef?.dispose();
            if (this.debounceTimer) {
                clearTimeout(this.debounceTimer);
            }
        });
        effect(() => {
            if (this.panelVisible()) {
                this.openPanel();
            } else {
                this.closePanel();
            }
        });
        effect(() => {
            const optionCount = this.suggestions().length;
            if (this.activeIndex() >= optionCount) {
                this.activeIndex.set(optionCount > 0 ? optionCount - 1 : -1);
            }
        });
    }

    writeValue(value: unknown): void {
        if (this.multiple()) {
            this.selectedValues.set(Array.isArray(value) ? [...value] : value == undefined ? [] : [value]);
        } else {
            this.singleValue.set(value ?? undefined);
        }
    }

    registerOnChange(fn: (value: unknown) => void): void {
        this.onChangeCallback = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onTouchedCallback = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.disabledByForm.set(isDisabled);
    }

    /** Clear the query and selected value, notify the form, and dismiss pending suggestions. */
    clear(): void {
        this.selectedValues.set([]);
        this.singleValue.set(undefined);
        this.query.set('');
        this.hide();
        this.onChangeCallback(this.multiple() ? [] : undefined);
    }

    /** Dismiss suggestions and cancel a search that has not emitted yet. */
    hide(): void {
        clearTimeout(this.debounceTimer);
        this.hasSearched.set(false);
        this.activeIndex.set(-1);
        this.closePanel();
    }

    protected isOptionDisabled(option: unknown): boolean {
        const key = this.optionDisabled();
        return !!(key && option !== null && typeof option === 'object' && (option as Record<string, unknown>)[key]);
    }
    protected valueLabel(value: unknown): string {
        const key = this.labelKey();
        const raw = key && value !== null && typeof value === 'object' ? (value as Record<string, unknown>)[key] : value;
        return this.toText(raw);
    }

    private toText(value: unknown): string {
        switch (typeof value) {
            case 'string':
                return value;
            case 'number':
            case 'boolean':
            case 'bigint':
                return String(value);
            default:
                return '';
        }
    }

    private valuesMatch(a: unknown, b: unknown): boolean {
        return Object.is(a, b) || a === b;
    }

    protected isAlreadySelected(option: unknown): boolean {
        return this.selectedValues().some((value) => this.valuesMatch(value, option));
    }

    protected optionId(index: number): string {
        return `${this.listboxId}-option-${index}`;
    }

    protected focusInput(): void {
        if (!this.isDisabled()) {
            this.textInput().nativeElement.focus();
        }
    }

    protected onFocus(event: FocusEvent): void {
        this.isFocused.set(true);
        if (this.completeOnFocus() && !this.isDisabled()) {
            this.fireComplete(this.query(), event);
        }
    }

    protected onBlur(): void {
        this.isFocused.set(false);
        this.onTouchedCallback();
    }

    protected onInput(event: Event): void {
        const value = (event.target as HTMLInputElement).value;
        this.query.set(value);
        this.activeIndex.set(-1);
        if (!this.multiple()) {
            const singleVal = value === '' ? undefined : value;
            this.singleValue.set(singleVal);
            this.onChangeCallback(singleVal);
        }
        if (this.debounceTimer) {
            clearTimeout(this.debounceTimer);
        }
        if (value.length >= this.minLength()) {
            this.debounceTimer = setTimeout(() => this.fireComplete(value, event), this.debounceMs());
        } else if (this.completeOnFocus()) {
            this.fireComplete(value, event);
        } else {
            this.hasSearched.set(false);
        }
    }
    private fireComplete(query: string, originalEvent?: Event): void {
        this.searchRequested.emit({ originalEvent, query });
        this.hasSearched.set(true);
    }

    protected onInputKeydown(event: KeyboardEvent): void {
        const count = this.suggestions().length;
        switch (event.key) {
            case 'ArrowDown':
                if (this.panelVisible() && count > 0) {
                    event.preventDefault();
                    this.moveActive(1);
                }
                break;
            case 'ArrowUp':
                if (this.panelVisible() && count > 0) {
                    event.preventDefault();
                    this.moveActive(-1);
                }
                break;
            case 'Enter':
                if (this.panelVisible() && this.activeIndex() >= 0 && this.activeIndex() < count) {
                    event.preventDefault();
                    this.selectOption(this.suggestions()[this.activeIndex()], event);
                }
                break;
            case 'Escape':
                if (this.panelVisible()) {
                    event.stopPropagation();
                    this.hasSearched.set(false);
                }
                break;
            case 'Backspace':
                if (this.multiple() && this.query().length === 0 && this.selectedValues().length > 0) {
                    this.removeAt(this.selectedValues().length - 1, event);
                }
                break;
        }
    }

    protected setActive(index: number): void {
        if (this.isOptionDisabled(this.suggestions()[index])) {
            return;
        }
        this.activeIndex.set(index);
        this.document.getElementById(this.optionId(index))?.scrollIntoView?.({ block: 'nearest' });
    }

    protected selectOption(option: unknown, event?: Event): void {
        if (this.isDisabled() || this.isOptionDisabled(option)) {
            return;
        }
        if (this.multiple()) {
            if (!this.isAlreadySelected(option)) {
                const next = [...this.selectedValues(), option];
                this.selectedValues.set(next);
                this.onChangeCallback(next);
                this.optionSelected.emit({ originalEvent: event, value: option });
            }
        } else {
            this.singleValue.set(option);
            this.onChangeCallback(option);
            this.optionSelected.emit({ originalEvent: event, value: option });
        }
        this.clearInput();
        this.focusInput();
    }

    protected removeAt(index: number, event?: Event): void {
        const current = this.selectedValues();
        if (index < 0 || index >= current.length) {
            return;
        }
        const removed = current[index];
        const next = current.filter((_, i) => i !== index);
        this.selectedValues.set(next);
        this.onChangeCallback(next);
        this.optionRemoved.emit({ originalEvent: event, value: removed });
        this.focusInput();
    }

    private clearInput(): void {
        this.query.set('');
        this.hide();
    }

    private moveActive(direction: 1 | -1): void {
        const options = this.suggestions();
        const current = this.activeIndex();
        let index = current < 0 ? (direction === 1 ? 0 : options.length - 1) : current + direction;
        while (index >= 0 && index < options.length) {
            if (!this.isOptionDisabled(options[index])) {
                this.setActive(index);
                return;
            }
            index += direction;
        }
    }

    private openPanel(): void {
        if (this.overlayRef) {
            return;
        }
        const origin = this.container();
        this.overlayRef = this.overlayService.createConnectedOverlay(origin, 'bottom', { matchOriginWidth: true });
        this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
    }

    private closePanel(): void {
        this.overlayRef?.dispose();
        this.overlayRef = undefined;
    }
    protected optionClasses(option: unknown, index: number): string {
        const base = 'tumaet-ui-autocomplete-option tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:px-3 tumaet:py-2';
        const active = this.activeIndex() === index;
        if (this.isOptionDisabled(option)) {
            return `${base} tumaet:cursor-not-allowed tumaet:text-disabled`;
        }
        if (this.isAlreadySelected(option)) {
            const background = active ? 'tumaet:bg-highlight-focus-background' : 'tumaet:bg-highlight-background';
            return `${base} tumaet:text-highlight ${background}`;
        }
        const activeState = active ? ' tumaet:bg-highlight-focus-background tumaet:text-highlight' : '';
        return `${base} tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover${activeState}`;
    }
    protected containerClasses(): string {
        // A single-value field pads like a `tumAetUiInput`, so it is as tall as the inputs and selects beside it. The
        // multi-value field keeps the tighter padding that leaves room for its chips.
        let padding = 'tumaet:py-2 tumaet:px-3';
        if (this.multiple()) {
            padding = this.selectedValues().length > 0 ? 'tumaet:p-1' : 'tumaet:py-1 tumaet:px-3';
        }
        const base =
            `tumaet-ui-autocomplete-container tumaet:box-border tumaet:flex tumaet:w-full tumaet:cursor-text tumaet:flex-wrap tumaet:items-center tumaet:gap-1 tumaet:rounded-md tumaet:border tumaet:text-base tumaet:transition-colors ` +
            `tumaet:focus-within:outline tumaet:focus-within:outline-2 tumaet:focus-within:outline-focus tumaet:focus-within:outline-offset-2 ${padding}`;
        let state: string;
        if (this.isDisabled()) {
            state = 'tumaet:bg-disabled-background tumaet:text-disabled tumaet:border-control-border';
        } else if (this.isInvalid()) {
            state = 'tumaet:bg-control-background tumaet:text-text tumaet:border-state-danger';
        } else if (this.isFocused()) {
            state = 'tumaet:bg-control-background tumaet:text-text tumaet:border-focus';
        } else {
            state = 'tumaet:bg-control-background tumaet:text-text tumaet:border-control-border tumaet:hover:border-control-border-hover';
        }
        return `${base} ${state}`;
    }
}
