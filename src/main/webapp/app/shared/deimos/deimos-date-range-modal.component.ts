import { Component, computed, effect, inject, input, linkedSignal, output, signal } from '@angular/core';
import { Dayjs } from 'dayjs/esm';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

export interface DeimosDateRangeSelection {
    from: Dayjs;
    to: Dayjs;
}

const MILLISECONDS_PER_DAY = 24 * 60 * 60 * 1000;

@Component({
    selector: 'jhi-deimos-date-range-modal',
    templateUrl: './deimos-date-range-modal.component.html',
    imports: [TumAetUiDialogComponent, TumAetUiDatePickerComponent, TumAetUiButtonDirective, TumAetUiMessageComponent, TranslateDirective, ArtemisTranslatePipe],
})
export class DeimosDateRangeModalComponent {
    private readonly profileService = inject(ProfileService);

    titleTranslationKey = input.required<string>();
    isSubmitting = input(false);

    /**
     * The longest window the server accepts, published by the server so the two cannot diverge. It is only absent when
     * the Deimos module is disabled, in which case no trigger opens this dialog; the dialog then skips its own check
     * and the server stays authoritative.
     */
    protected readonly maxWindowDays = this.profileService.getProfileInfo()?.deimosMaxWindowDays;

    confirmSelection = output<DeimosDateRangeSelection>();

    visible = signal(false);
    fromDate = signal<Dayjs | undefined>(undefined);
    toDate = signal<Dayjs | undefined>(undefined);
    // A picker keeps its last committed value while its text is not a date, so a submit must wait for the text to parse.
    readonly fromTextValid = signal(true);
    readonly toTextValid = signal(true);

    readonly hasRequiredDates = computed(() => !!this.fromDate() && !!this.toDate());

    readonly isOrderInvalid = computed(() => {
        const from = this.fromDate();
        const to = this.toDate();
        return !!from && !!to && from.isAfter(to);
    });

    readonly isWindowTooLarge = computed(() => {
        const maxDays = this.maxWindowDays;
        const from = this.fromDate();
        const to = this.toDate();
        if (!maxDays || !from || !to || this.isOrderInvalid()) {
            return false;
        }
        // Compared in elapsed milliseconds to match the server, which uses Duration.between(from, to) on instants.
        // dayjs' .diff(..., 'day', true) compensates for UTC-offset changes, so across a DST transition it reports one
        // hour less than the server measures. That let the client enable Submit for a window the server then rejected.
        const rangeInMilliseconds = to.valueOf() - from.valueOf();
        return rangeInMilliseconds > maxDays * MILLISECONDS_PER_DAY;
    });

    // Check freshly entered dates immediately and wake up only when a future end becomes valid.
    private readonly clock = linkedSignal({ source: this.toDate, computation: () => Date.now() });

    constructor() {
        effect((onCleanup) => {
            const end = this.toDate()?.valueOf();
            if (!this.visible() || end === undefined || end <= this.clock()) {
                return;
            }
            // Longer delays overflow the signed 32-bit timeout supported by browsers.
            const timer = setTimeout(() => this.clock.set(Date.now()), Math.min(end - Date.now(), 2_147_483_647));
            onCleanup(() => clearTimeout(timer));
        });
    }

    /** The end bounds both dates once the range is ordered. */
    protected readonly rangeErrorId = computed(() => {
        if (this.isOrderInvalid()) {
            return 'deimos-order-error';
        }
        if (this.toDate()?.isAfter(this.clock())) {
            return 'deimos-future-error';
        }
        return this.isWindowTooLarge() ? 'deimos-window-error' : undefined;
    });

    readonly isSubmitDisabled = computed(() => !this.hasRequiredDates() || !this.fromTextValid() || !this.toTextValid() || !!this.rangeErrorId() || this.isSubmitting());

    open(defaultFrom?: Dayjs, defaultTo?: Dayjs): void {
        this.fromDate.set(defaultFrom);
        this.toDate.set(defaultTo);
        this.fromTextValid.set(true);
        this.toTextValid.set(true);
        this.visible.set(true);
    }

    cancel(): void {
        this.visible.set(false);
    }

    submit(): void {
        const from = this.fromDate();
        const to = this.toDate();
        if (this.isSubmitDisabled() || !from || !to) {
            return;
        }

        this.confirmSelection.emit({ from, to });
        this.visible.set(false);
    }
}
