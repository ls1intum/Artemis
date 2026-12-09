import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, computed, effect, forwardRef, input, output, signal, viewChild } from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { CdkConnectedOverlay, CdkOverlayOrigin, ConnectedPosition } from '@angular/cdk/overlay';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

const KEY_PREFIX = 'artemisApp.hyperion.quizQuestionPool.searchableMultiSelect.';

/** The panel opens below the field, aligned with its start or else its end, and flips above it when there is no room. */
const PANEL_POSITIONS: ConnectedPosition[] = [
    { originX: 'start', originY: 'bottom', overlayX: 'start', overlayY: 'top', offsetY: 4 },
    { originX: 'end', originY: 'bottom', overlayX: 'end', overlayY: 'top', offsetY: 4 },
    { originX: 'start', originY: 'top', overlayX: 'start', overlayY: 'bottom', offsetY: -4 },
    { originX: 'end', originY: 'top', overlayX: 'end', overlayY: 'bottom', offsetY: -4 },
];

/** The margin the panel keeps to the edges of the viewport, so that it never reaches beyond the screen of a phone. */
const VIEWPORT_MARGIN_PX = 8;

/** The panel is at least as wide as the field and never narrower than this, so that long option labels stay readable. */
const MIN_PANEL_WIDTH_PX = 192;

let nextId = 0;

/**
 * Chooses any number of values from a list that a search field narrows, as `tumaet-ui-multi-select` does without one: the closed field
 * shows the chosen labels, or their number beyond {@link maxSelectedLabels}, and the open panel holds the search field above a checkbox
 * per option. Typing filters the options by their label, ignoring case and accents; chosen options stay listed while they match.
 *
 * The field is a button that opens the panel, a non-modal dialog, and the options are native checkboxes. Screen readers name the field by
 * {@link ariaLabel} and the value it shows.
 *
 * Keyboard: Enter and Space activate the field and the arrow keys open the panel from it. In the panel, focus stays in the search field,
 * which names the active checkbox: the arrow keys move between the options, Enter toggles the active one, and so does Space while the
 * search field is empty; Escape closes the panel and returns focus to the field, and Tab closes it and moves on from the field. The value
 * is the array of the chosen options, or of their `optionValue` property, for `ngModel` and reactive forms.
 */
@Component({
    selector: 'jhi-searchable-multi-select',
    templateUrl: './searchable-multi-select.component.html',
    styleUrl: './searchable-multi-select.component.scss',
    imports: [CdkConnectedOverlay, CdkOverlayOrigin, FaIconComponent, ArtemisTranslatePipe],
    providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => SearchableMultiSelectComponent), multi: true }],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SearchableMultiSelectComponent implements ControlValueAccessor {
    readonly options = input<readonly unknown[]>([]);
    /** Property name used as the visible label for object options. */
    readonly optionLabel = input<string>();
    /** Property name written to the value; omit it to write the option itself. */
    readonly optionValue = input<string>();
    readonly placeholder = input<string>();
    /** The name of the field and of its panel for screen readers. */
    readonly ariaLabel = input<string>();
    /** `id` of the field, so that an external `<label for>` names it. */
    readonly inputId = input<string>();
    /** How many chosen labels the closed field lists before it shows their number instead. */
    readonly maxSelectedLabels = input(3);
    /** The text shown when there are no options at all; a search without matches says so with its own text. */
    readonly emptyMessage = input<string>();
    readonly disabled = input(false, { transform: booleanAttribute });
    /** Emits the new array of chosen values whenever an option is toggled. */
    readonly selectionChange = output<unknown[]>();

    protected readonly faCheck = faCheck;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faXmark = faXmark;
    protected readonly keyPrefix = KEY_PREFIX;
    protected readonly positions = PANEL_POSITIONS;
    protected readonly viewportMargin = VIEWPORT_MARGIN_PX;

    private readonly instance = nextId++;
    protected readonly fieldId = computed(() => this.inputId() ?? `jhi-searchable-multi-select-${this.instance}`);
    protected readonly panelId = `jhi-searchable-multi-select-${this.instance}-panel`;
    protected readonly listId = `jhi-searchable-multi-select-${this.instance}-list`;
    protected readonly searchId = `jhi-searchable-multi-select-${this.instance}-search`;
    /** `id` of the hidden name of the field, which precedes the value it shows in its accessible name. */
    protected readonly nameId = `jhi-searchable-multi-select-${this.instance}-name`;
    /** `id` of the value the field shows: the placeholder, the chosen labels or their number. */
    protected readonly valueId = `jhi-searchable-multi-select-${this.instance}-value`;

    private readonly trigger = viewChild.required<ElementRef<HTMLButtonElement>>('trigger');
    private readonly searchInput = viewChild<ElementRef<HTMLInputElement>>('searchInput');

    readonly isOpen = signal(false);
    /** The text typed into the search field. */
    readonly search = signal('');
    readonly activeIndex = signal(-1);
    /** The width of the panel: at least that of the field. */
    protected readonly panelWidth = signal(MIN_PANEL_WIDTH_PX);
    private readonly selectedValues = signal<readonly unknown[]>([]);
    private readonly disabledByForm = signal(false);

    private onChange: (value: unknown[]) => void = () => {};
    private onTouched: () => void = () => {};

    readonly isDisabled = computed(() => this.disabled() || this.disabledByForm());
    /** The options whose label contains the search text, ignoring case and accents, in the order of the option list. */
    readonly filteredOptions = computed(() => {
        const query = normalize(this.search().trim());
        return query ? this.options().filter((option) => normalize(this.label(option)).includes(query)) : this.options();
    });
    /** The chosen options in the order of the option list, so the summary does not depend on the order of choosing. */
    private readonly selectedOptions = computed(() => this.options().filter((option) => this.isSelected(option)));
    protected readonly selectedCount = computed(() => this.selectedOptions().length);
    protected readonly showCount = computed(() => this.selectedCount() > this.maxSelectedLabels());
    protected readonly summary = computed(() =>
        this.selectedOptions()
            .map((option) => this.label(option))
            .join(', '),
    );
    protected readonly activeOptionId = computed(() => (this.activeIndex() >= 0 ? this.optionId(this.activeIndex()) : undefined));
    /** The rows of the list: every filtered option with its element id, its label and whether it is chosen, worked out once per change of these. */
    protected readonly optionRows = computed(() => {
        const chosen = new Set(this.selectedValues());
        return this.filteredOptions().map((option, index) => ({
            option,
            id: this.optionId(index),
            label: this.label(option),
            selected: chosen.has(this.property(option, this.optionValue())),
        }));
    });

    constructor() {
        effect(() => {
            if (this.isDisabled()) {
                this.close(false);
            }
        });
        // A narrower search keeps the active option within the matches.
        effect(() => {
            const count = this.filteredOptions().length;
            this.activeIndex.update((index) => (count === 0 ? -1 : Math.min(Math.max(index, 0), count - 1)));
        });
    }

    writeValue(value: unknown): void {
        this.selectedValues.set(Array.isArray(value) ? value : []);
    }

    registerOnChange(fn: (value: unknown[]) => void): void {
        this.onChange = fn;
    }

    registerOnTouched(fn: () => void): void {
        this.onTouched = fn;
    }

    setDisabledState(isDisabled: boolean): void {
        this.disabledByForm.set(isDisabled);
    }

    label(option: unknown): string {
        const value = this.property(option, this.optionLabel());
        return typeof value === 'string' || typeof value === 'number' ? String(value) : '';
    }

    isSelected(option: unknown): boolean {
        const value = this.property(option, this.optionValue());
        return this.selectedValues().some((selected) => Object.is(selected, value));
    }

    protected optionId(index: number): string {
        return `${this.listId}-option-${index}`;
    }

    /** Opens or closes the panel from the field. */
    toggleOpen(): void {
        if (this.isOpen()) {
            this.close();
        } else {
            this.open();
        }
    }

    /** Opens the panel with an empty search, the first chosen option active, and focus in the search field. */
    open(): void {
        if (this.isOpen() || this.isDisabled()) {
            return;
        }
        this.search.set('');
        const firstSelected = this.options().findIndex((option) => this.isSelected(option));
        // Without a chosen option, the first option is active, or none when there are no options.
        const firstOption = this.options().length ? 0 : -1;
        this.activeIndex.set(firstSelected >= 0 ? firstSelected : firstOption);
        const viewportWidth = this.trigger().nativeElement.ownerDocument.defaultView?.innerWidth ?? Number.MAX_SAFE_INTEGER;
        const width = Math.max(MIN_PANEL_WIDTH_PX, this.trigger().nativeElement.getBoundingClientRect().width);
        this.panelWidth.set(Math.min(width, viewportWidth - 2 * VIEWPORT_MARGIN_PX));
        this.isOpen.set(true);
    }

    /**
     * Closes the panel.
     *
     * @param returnFocus whether focus returns to the field
     */
    close(returnFocus = true): void {
        if (!this.isOpen()) {
            return;
        }
        this.isOpen.set(false);
        this.onTouched();
        if (returnFocus) {
            this.trigger().nativeElement.focus();
        }
    }

    /** Moves focus into the search field once the panel is attached. */
    protected focusSearch(): void {
        this.searchInput()?.nativeElement.focus();
    }

    toggleOption(option: unknown): void {
        const value = this.property(option, this.optionValue());
        const next = this.isSelected(option) ? this.selectedValues().filter((selected) => !Object.is(selected, value)) : [...this.selectedValues(), value];
        this.selectedValues.set(next);
        this.onChange([...next]);
        this.selectionChange.emit([...next]);
    }

    protected onSearchInput(event: Event): void {
        this.search.set((event.target as HTMLInputElement).value);
    }

    /** Empties the search and keeps focus in the search field. */
    clearSearch(): void {
        this.search.set('');
        this.focusSearch();
    }

    /** Opens the panel with the arrow keys; Enter and Space click the field as they click every button. */
    protected onTriggerKeydown(event: KeyboardEvent): void {
        if (!this.isOpen() && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) {
            event.preventDefault();
            this.open();
        }
    }

    /** Handles the keys pressed while focus is in the panel, which lies outside the field in the overlay. */
    protected onPanelKeydown(event: KeyboardEvent): void {
        switch (event.key) {
            case 'ArrowDown':
            case 'ArrowUp':
            case 'Home':
            case 'End':
                this.moveActive(event);
                break;
            case 'Enter':
                event.preventDefault();
                this.toggleActive();
                break;
            case ' ':
                // Space types into a search that has text, which may hold several words, and a focused checkbox toggles itself.
                if (!this.search() && !isCheckbox(event.target)) {
                    event.preventDefault();
                    this.toggleActive();
                }
                break;
            case 'Escape':
                event.preventDefault();
                event.stopPropagation();
                this.close();
                break;
            case 'Tab':
                // Focus returns to the field before the browser moves it, so Tab continues from the field.
                this.close();
                break;
        }
    }

    /**
     * Moves the active option with the arrow keys, and to the first or the last option with Home and End while the search is empty, as
     * they move the cursor in a search text. A checkbox has focus only when assistive technology moved it there; focus then moves along.
     *
     * @param event the key pressed in the panel
     */
    private moveActive(event: KeyboardEvent): void {
        const count = this.filteredOptions().length;
        const index = this.activeIndex();
        let next: number;
        if (event.key === 'ArrowDown') {
            next = Math.min(index + 1, count - 1);
        } else if (event.key === 'ArrowUp') {
            next = Math.max(index - 1, 0);
        } else if (count && !this.search()) {
            next = event.key === 'Home' ? 0 : count - 1;
        } else {
            return;
        }
        event.preventDefault();
        this.activeIndex.set(next);
        this.scrollActiveIntoView();
        if (isCheckbox(event.target)) {
            this.activeOption()?.focus();
        }
    }

    private toggleActive(): void {
        const option = this.filteredOptions()[this.activeIndex()];
        if (option !== undefined) {
            this.toggleOption(option);
        }
    }

    private scrollActiveIntoView(): void {
        this.activeOption()?.scrollIntoView?.({ block: 'nearest' });
    }

    /** The checkbox of the active option, which covers its row. */
    private activeOption(): HTMLElement | null {
        const id = this.activeOptionId();
        return id ? this.trigger().nativeElement.ownerDocument.getElementById(id) : null;
    }

    private property(option: unknown, key: string | undefined): unknown {
        return key && option !== null && typeof option === 'object' ? (option as Record<string, unknown>)[key] : option;
    }
}

/** Whether the target of an event is a checkbox, that is the checkbox of an option. */
function isCheckbox(target: EventTarget | null): boolean {
    return target instanceof HTMLInputElement && target.type === 'checkbox';
}

/** The text in lower case without accents, so that "e" finds "é". */
function normalize(text: string): string {
    return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLocaleLowerCase();
}
