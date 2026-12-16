import { OptionControl } from '../internal/option-control';
import {
    ChangeDetectionStrategy,
    Component,
    DestroyRef,
    ElementRef,
    Injector,
    TemplateRef,
    ViewContainerRef,
    afterRenderEffect,
    booleanAttribute,
    computed,
    effect,
    forwardRef,
    inject,
    input,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { DOCUMENT } from '@angular/common';
import { OverlayRef } from '@angular/cdk/overlay';
import { ListKeyManager } from '@angular/cdk/a11y';
import { TemplatePortal } from '@angular/cdk/portal';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import type { IconProp } from '@fortawesome/fontawesome-svg-core';
import { faCheck, faChevronDown, faXmark } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiOverlayService } from '../overlay/tumaet-ui-overlay.service';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';
import { TUM_AET_UI_FORM_FIELD } from '../form-field/tumaet-ui-form-field.token';

export type TumAetUiSelectSize = 'small' | 'large';
const TRIGGER_SIZE: Record<'small' | 'default' | 'large', string> = {
    small: 'tumaet:min-h-8 tumaet:py-1.5 tumaet:ps-2.5 tumaet:text-sm',
    default: 'tumaet:min-h-10 tumaet:py-2 tumaet:ps-3 tumaet:text-base',
    large: 'tumaet:min-h-12 tumaet:py-2.5 tumaet:ps-3.5 tumaet:text-lg',
};

let nextSelectId = 0;
const TYPEAHEAD_DEBOUNCE_MS = 500;

/**
 * Dropdown for choosing one value from a list of options, as a form control for `ngModel` or a reactive form. The value is the chosen
 * option, or its `optionValue` property. The open panel has a backdrop: a click outside closes the panel and does not reach the element
 * underneath.
 */
@Component({
    selector: 'tumaet-ui-select',
    templateUrl: './tumaet-ui-select.component.html',
    styleUrl: './tumaet-ui-select.component.css',
    imports: [FaIconComponent, TumAetUiTranslatePipe],
    host: {
        class: 'tumaet-ui-select',
    },
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => TumAetUiSelectComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiSelectComponent extends OptionControl implements ControlValueAccessor {
    private readonly overlayService = inject(TumAetUiOverlayService);
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly destroyRef = inject(DestroyRef);
    private readonly document = inject(DOCUMENT);
    private readonly injector = inject(Injector);
    private readonly formField = inject(TUM_AET_UI_FORM_FIELD, { optional: true });

    /**
     * Makes the panel as wide as the trigger, truncating long option labels. Turn it off for a panel sized to its content, at least as
     * wide as the trigger, whose labels wrap.
     */
    readonly matchTriggerWidth = input(true, { transform: booleanAttribute });

    /** Shows a button that clears the selection while an option is selected and the select is enabled. Clearing writes `undefined`. */
    readonly showClear = input(false, { transform: booleanAttribute });

    /** Object property containing a Font Awesome IconProp to display before the option label in the list and the trigger. */
    readonly optionIcon = input<string>();

    /** Adds a search field above the option list, for option sets too long to scan. */
    readonly filter = input(false, { transform: booleanAttribute });

    /**
     * The text of the search field, trimmed, whenever it changes, and an empty string when the panel closes with text in the search field
     * (a panel that closes with an empty search field emits nothing, since the consumer has no search to reset). For option sets too long to
     * hand over at once: the consumer searches on its server and replaces `options`, while the filter keeps narrowing what it was given.
     * Every keystroke emits, so debounce the server search.
     */
    readonly filterTextChange = output<string>();

    /**
     * Comma-separated property names searched by the filter, for object options whose match should not be
     * limited to the visible label, such as `"name,login"`. Defaults to the label alone.
     */
    readonly filterBy = input<string>();

    /** Placeholder of the search field; defaults to the translated "Filter options". */
    readonly filterPlaceholder = input<string>();

    /**
     * Boolean property marking object options that stay visible but cannot be selected, e.g. a choice that is
     * offered for reference only. Pointer, keyboard and typeahead skip such options.
     */
    readonly optionDisabled = input<string>();

    readonly size = input<TumAetUiSelectSize>();

    /**
     * `id` of the trigger, so an external `<label for>` associates. Defaults to the id of an enclosing
     * `tumaet-ui-form-field`, and to a unique per-instance id outside one.
     */
    readonly inputId = input<string>();
    readonly name = input<string>();
    readonly ariaLabel = input<string>();
    /** Accessible name of the clear button; defaults to the translated "Clear selection". */
    readonly clearAriaLabel = input<string>();
    /**
     * Shown in the panel when `options` is empty; defaults to the translated "No available options". A search without
     * matches shows "No matching options" instead.
     */
    readonly emptyMessage = input<string>();
    /** Accessible name of the search field; defaults to the translated "Filter options". */
    readonly filterAriaLabel = input<string>();
    /**
     * Emits the new value when the user selects an option, and `undefined` when the user clears it. Choosing the option that is
     * already selected emits nothing, and neither does a value that the form writes.
     */
    readonly selectionChange = output<unknown>();

    protected readonly faChevronDown = faChevronDown;
    protected readonly faCheck = faCheck;
    protected readonly faXmark = faXmark;

    private readonly fallbackInputId = `tumaet-ui-select-${nextSelectId++}`;
    protected readonly resolvedInputId = computed(() => this.formField?.explicitControlId() ?? this.inputId() ?? this.formField?.labelTargetId() ?? this.fallbackInputId);
    protected readonly describedBy = computed(() => this.formField?.describedBy() ?? null);
    protected readonly isInvalid = computed(() => this.formField?.invalid() ?? false);

    protected readonly listboxId = `tumaet-ui-select-listbox-${nextSelectId++}`;

    private readonly trigger = viewChild.required<ElementRef<HTMLElement>>('trigger');
    private readonly panel = viewChild.required('panel', { read: TemplateRef });
    private readonly filterInput = viewChild<ElementRef<HTMLInputElement>>('filterInput');
    private overlayRef?: OverlayRef;

    protected readonly isOpen = signal(false);
    protected readonly activeIndex = signal(-1);
    protected readonly filterText = signal('');
    private readonly selectedValue = signal<unknown>(undefined);
    private readonly disabledByForm = signal(false);

    private onChangeCallback: (value: unknown) => void = () => {};
    private onTouchedCallback: () => void = () => {};

    protected readonly isDisabled = computed(() => this.disabled() || this.disabledByForm());
    protected readonly selectedOption = computed(() => {
        const current = this.selectedValue();
        if (current === undefined || current === null) {
            return undefined;
        }
        return this.options().find((option) => this.valuesMatch(this.resolveValue(option), current));
    });

    protected readonly isFiltering = computed(() => this.filter() && this.filterText().trim().length > 0);

    /** Keyboard navigation, option IDs and aria-activedescendant share this filtered order. */
    protected readonly visibleOptions = computed(() => {
        if (!this.isFiltering()) {
            return this.options();
        }
        const query = this.filterText().trim().toLocaleLowerCase();
        return this.options().filter((option) => this.filterFields(option).some((field) => field.toLocaleLowerCase().includes(query)));
    });

    protected readonly hasSelection = computed(() => this.selectedOption() !== undefined);
    protected readonly displayLabel = computed(() => {
        const option = this.selectedOption();
        return option !== undefined ? this.label(option) : (this.placeholder() ?? '');
    });
    protected readonly showClearButton = computed(() => this.showClear() && this.hasSelection() && !this.isDisabled());
    protected readonly triggerClasses = computed(() => `${this.buildTriggerClasses()} ${this.showClearButton() ? 'tumaet:pe-17' : 'tumaet:pe-10'}`);
    protected readonly activeOptionId = computed(() => (this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : undefined));
    private readonly keyManagerOptions = computed(() => this.visibleOptions().map((option) => ({ getLabel: () => this.label(option), disabled: this.isOptionDisabled(option) })));
    private readonly keyManager = new ListKeyManager(this.keyManagerOptions, this.injector).withVerticalOrientation().withHomeAndEnd().withTypeAhead(TYPEAHEAD_DEBOUNCE_MS);
    private typeaheadSequence = '';
    private pendingFilterFocus = false;
    private typeaheadReset?: ReturnType<typeof setTimeout>;

    constructor() {
        super();
        // Tell an enclosing field which id to label whenever this control was given one of its own.
        effect(() => {
            const ownId = this.inputId();
            if (ownId) {
                this.formField?.adoptControlId(ownId);
            }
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
            if (this.isDisabled()) {
                this.close();
            }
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
            if (optionCount === 0) {
                this.keyManager.setActiveItem(-1);
            } else if (this.activeIndex() >= optionCount) {
                // The last option that can be chosen; -1 if none can be chosen.
                this.keyManager.setActiveItem(this.visibleOptions().findLastIndex((option) => !this.isOptionDisabled(option)));
            } else if (this.isOpen() && (this.activeIndex() < 0 || this.isDisabledUnselectedOption(this.visibleOptions()[this.activeIndex()]))) {
                // The first option that can be chosen, also when the active one became disabled while the panel is open; -1 if none can be chosen. The
                // selected option stays active although it is disabled, so the panel shows the current value.
                this.keyManager.setActiveItem(this.visibleOptions().findIndex((option) => !this.isOptionDisabled(option)));
            }
        });
    }

    writeValue(value: unknown): void {
        this.selectedValue.set(value ?? undefined);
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
    /** The strings the filter searches for one option: the named `filterBy` fields, or the visible label. */
    private filterFields(option: unknown): string[] {
        const keys = this.filterBy()
            ?.split(',')
            .map((key) => key.trim())
            .filter((key) => key.length > 0);
        if (!keys?.length || option === null || typeof option !== 'object') {
            return [this.label(option)];
        }
        return keys.map((key) => this.toText((option as Record<string, unknown>)[key]));
    }

    private valuesMatch(a: unknown, b: unknown): boolean {
        return Object.is(a, b) || a === b;
    }

    protected icon(option: unknown): IconProp | undefined {
        const key = this.optionIcon();
        return key && option !== null && typeof option === 'object' ? (option as Partial<Record<string, IconProp>>)[key] : undefined;
    }

    /**
     * The value of an option as a `data-value` attribute, for values that have a stable text form. It gives tests and
     * scripts a way to address an option that does not depend on its translated label.
     */
    protected optionDataValue(option: unknown): string | null {
        const value = this.resolveValue(option);
        return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean' ? String(value) : null;
    }

    protected isSelected(option: unknown): boolean {
        const current = this.selectedValue();
        if (current === undefined || current === null) {
            return false;
        }
        return this.valuesMatch(this.resolveValue(option), current);
    }

    protected optionId(index: number): string {
        return `${this.listboxId}-option-${index}`;
    }

    protected toggle(): void {
        if (this.isDisabled()) {
            return;
        }
        if (this.isOpen()) {
            this.close();
        } else {
            this.open();
        }
    }

    private open(): void {
        if (this.isOpen() || this.isDisabled()) {
            return;
        }
        const selectedIndex = this.visibleOptions().findIndex((option) => this.isSelected(option));
        // Without a selection, the first option that can be chosen is active, so Enter selects it; -1 if none can be chosen.
        const initialIndex = selectedIndex >= 0 ? selectedIndex : this.visibleOptions().findIndex((option) => !this.isOptionDisabled(option));
        this.keyManager.setActiveItem(initialIndex);
        const origin = this.trigger();
        this.overlayRef = this.overlayService.createConnectedOverlay(origin, 'bottom', {
            hasBackdrop: true,
            matchOriginWidth: this.matchTriggerWidth(),
            minWidthFromOrigin: !this.matchTriggerWidth(),
        });
        this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
        this.scrollOptionIntoView(initialIndex);
        this.overlayRef.backdropClick().subscribe(() => this.close());
        this.overlayRef.keydownEvents().subscribe((event) => {
            if (event.key === 'Escape') {
                this.close();
            }
        });
        this.isOpen.set(true);
        // The portal attaches above, but its input is only in the document once the view has been rendered,
        // so the focus move is deferred to the render effect in the constructor.
        this.pendingFilterFocus = this.filter();
    }

    private close(restoreFocus = true): void {
        if (!this.isOpen()) {
            return;
        }
        this.overlayRef?.dispose();
        this.overlayRef = undefined;
        this.isOpen.set(false);
        // A form that updates on blur commits the selection only now, so a consumer that answers the search reset sees the selected value.
        this.onTouchedCallback();
        if (this.filterText() !== '') {
            this.filterText.set('');
            this.filterTextChange.emit('');
        }
        this.resetTypeahead();
        if (restoreFocus && !this.isDisabled()) {
            this.trigger().nativeElement.focus();
        }
    }

    protected selectOption(option: unknown): void {
        if (this.isOptionDisabled(option)) {
            return;
        }
        // Choosing the option that is already selected is no change, as with a native select. Reporting it would let
        // a consumer redo the work of a selection, such as resetting fields that depend on the value.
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

    protected clear(event: MouseEvent): void {
        event.stopPropagation();
        this.selectedValue.set(undefined);
        this.onChangeCallback(undefined);
        this.selectionChange.emit(undefined);
        this.onTouchedCallback();
        this.trigger().nativeElement.focus();
    }

    protected setActive(index: number): void {
        // Hovering an option that cannot be chosen, also the selected one, keeps the highlight where it is, so Enter still selects the option that was
        // highlighted. Opening the panel can still activate a selected disabled option, so the panel shows the current value.
        if (this.isOptionDisabled(this.visibleOptions()[index])) {
            return;
        }
        this.keyManager.setActiveItem(index);
    }

    protected onTriggerKeydown(event: KeyboardEvent): void {
        if (this.isDisabled()) {
            return;
        }
        if (!this.isOpen()) {
            if (event.key === 'Enter' || event.key === ' ' || event.key === 'Spacebar') {
                event.preventDefault();
                this.open();
                return;
            }
            if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                event.preventDefault();
                this.open();
                return;
            }
            if (event.key === 'Home' || event.key === 'End') {
                event.preventDefault();
                this.open();
                // The first and last options that can be chosen, as with the arrow keys.
                if (event.key === 'Home') {
                    this.keyManager.setFirstItemActive();
                } else {
                    this.keyManager.setLastItemActive();
                }
                return;
            }
            if (event.key.length === 1 && event.key !== ' ' && !event.ctrlKey && !event.metaKey && !event.altKey) {
                this.open();
                // With a search field the character belongs in it, and focus is moving there anyway.
                if (!this.filter()) {
                    this.handleTypeahead(event);
                }
            }
            return;
        }
        const count = this.visibleOptions().length;
        switch (event.key) {
            case 'Enter':
            case ' ':
            case 'Spacebar':
                event.preventDefault();
                if (this.activeIndex() >= 0 && this.activeIndex() < count) {
                    this.selectOption(this.visibleOptions()[this.activeIndex()]);
                }
                break;
            case 'Escape':
                this.close();
                break;
            case 'Tab':
                if (this.activeIndex() >= 0 && this.activeIndex() < count && !this.isOptionDisabled(this.visibleOptions()[this.activeIndex()])) {
                    this.selectOption(this.visibleOptions()[this.activeIndex()]);
                } else {
                    // Closing removes the filter field with the panel, so focus goes back to the trigger and Tab moves on from there.
                    this.close(this.document.activeElement === this.filterInput()?.nativeElement);
                }
                break;
            default:
                if (event.key.length === 1 && event.key !== ' ' && !event.ctrlKey && !event.metaKey && !event.altKey) {
                    this.handleTypeahead(event);
                } else {
                    this.keyManager.onKeydown(event);
                }
        }
    }

    protected onFilterInput(event: Event): void {
        const text = (event.target as HTMLInputElement).value;
        this.filterText.set(text);
        this.filterTextChange.emit(text.trim());
        // The previous active option may have been filtered away, so start again at the first option of what is left that can be chosen; -1 if none can be chosen.
        this.keyManager.setActiveItem(this.visibleOptions().findIndex((option) => !this.isOptionDisabled(option)));
    }

    protected onFilterKeydown(event: KeyboardEvent): void {
        const navigationKeys = ['ArrowDown', 'ArrowUp', 'Home', 'End', 'Enter', 'Escape', 'Tab'];
        if (!navigationKeys.includes(event.key)) {
            return;
        }
        if (event.key === 'Home' || event.key === 'End') {
            // Home and End belong to the text field while the user is editing the query.
            return;
        }
        this.onTriggerKeydown(event);
    }

    private handleTypeahead(event: KeyboardEvent): void {
        const character = event.key.toLocaleLowerCase();
        const repeatsSequence = this.typeaheadSequence.length > 0 && [...this.typeaheadSequence].every((value) => value === character);

        clearTimeout(this.typeaheadReset);
        if (repeatsSequence) {
            this.keyManager.cancelTypeahead();
            const options = this.keyManagerOptions();
            const start = Math.max(this.activeIndex(), -1);
            const nextMatch = options.findIndex((_, offset) => {
                const candidate = options[(start + offset + 1) % options.length];
                return !candidate?.disabled && candidate?.getLabel().toLocaleLowerCase().startsWith(character);
            });
            if (nextMatch >= 0) {
                this.keyManager.setActiveItem((start + nextMatch + 1) % options.length);
            }
            this.typeaheadSequence = character;
        } else {
            this.typeaheadSequence += character;
            this.keyManager.onKeydown(event);
        }
        this.typeaheadReset = setTimeout(() => {
            this.typeaheadSequence = '';
        }, TYPEAHEAD_DEBOUNCE_MS);
    }

    private resetTypeahead(): void {
        this.keyManager.cancelTypeahead();
        clearTimeout(this.typeaheadReset);
        this.typeaheadSequence = '';
    }

    private scrollOptionIntoView(index: number): void {
        this.document.getElementById(this.optionId(index))?.scrollIntoView?.({ block: 'nearest' });
    }

    private buildTriggerClasses(): string {
        const base = 'tumaet-ui-select-trigger tumaet:box-border tumaet:flex tumaet:w-full tumaet:items-center tumaet:border tumaet:text-start tumaet:transition-colors';
        const size = TRIGGER_SIZE[this.size() ?? 'default'];
        let state: string;
        if (this.isDisabled()) {
            state = 'tumaet:cursor-default tumaet:bg-disabled-background tumaet:text-disabled tumaet:border-control-border';
        } else if (this.isInvalid()) {
            state = `tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-state-danger`;
        } else if (this.isOpen()) {
            state = 'tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-primary';
        } else {
            state = 'tumaet:cursor-pointer tumaet:bg-control-background tumaet:text-text tumaet:border-control-border tumaet:hover:border-control-border-hover';
        }
        return `${base} ${size} ${state}`;
    }

    protected isOptionDisabled(option: unknown): boolean {
        const key = this.optionDisabled();
        return !!(key && option !== null && typeof option === 'object' && (option as Record<string, unknown>)[key]);
    }

    private isDisabledUnselectedOption(option: unknown): boolean {
        return this.isOptionDisabled(option) && !this.isSelected(option);
    }

    protected optionClasses(option: unknown, index: number): string {
        if (this.isOptionDisabled(option)) {
            return 'tumaet-ui-select-option tumaet:flex tumaet:cursor-default tumaet:items-center tumaet:px-3 tumaet:py-2 tumaet:text-disabled';
        }
        const base = 'tumaet-ui-select-option tumaet:flex tumaet:cursor-pointer tumaet:items-center tumaet:px-3 tumaet:py-2';
        const active = this.activeIndex() === index;
        if (this.isSelected(option)) {
            const background = active ? 'tumaet:bg-highlight-focus-background' : 'tumaet:bg-highlight-background';
            return `${base} tumaet:text-highlight ${background}`;
        }
        const activeState = active ? ' tumaet:bg-highlight-focus-background tumaet:text-highlight' : '';
        return `${base} tumaet:text-text tumaet:hover:bg-hover-background tumaet:hover:text-text-hover${activeState}`;
    }
}
