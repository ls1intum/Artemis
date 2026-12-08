import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DecimalPipe } from '@angular/common';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { MAX_FILE_SIZE } from 'app/foundation/constants/input.constants';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { InteractiveSlidesApi } from 'app/openapi/api/interactive-slides-api';
import { InteractiveSlides } from 'app/openapi/model/interactive-slides';

/**
 * Lets an editor attach interactive slides, an HTML presentation exported as a zip archive, to an attachment video unit, replace them or remove them.
 * The server checks the archive and refuses anything it does not serve, and it reports the reason as an alert, so this component only prepares the request.
 */
@Component({
    selector: 'jhi-interactive-slides-upload',
    templateUrl: './interactive-slides-upload.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [DecimalPipe, ArtemisDatePipe, ArtemisTranslatePipe, TumAetUiButtonDirective, TumAetUiMessageComponent, TumAetUiProgressSpinnerComponent],
})
export class InteractiveSlidesUploadComponent {
    private readonly interactiveSlidesApi = inject(InteractiveSlidesApi);
    private readonly confirmation = inject(TumAetUiConfirmationService);
    private readonly translate = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    readonly lectureId = input.required<number>();
    readonly unitId = input.required<number>();

    protected readonly current = signal<InteractiveSlides | undefined>(undefined);
    protected readonly file = signal<File | undefined>(undefined);
    protected readonly invalidFile = signal(false);
    protected readonly entryPath = signal('');
    protected readonly isLoading = signal(false);
    protected readonly loadFailed = signal(false);
    protected readonly isBusy = signal(false);
    protected readonly uploadedNow = signal(false);

    constructor() {
        effect(() => {
            const lectureId = this.lectureId();
            const unitId = this.unitId();
            untracked(() => this.loadCurrent(lectureId, unitId));
        });
    }

    protected choose(picker: HTMLInputElement): void {
        const chosen = picker.files?.[0];
        picker.value = '';
        if (!chosen) {
            return;
        }
        const valid = chosen.size > 0 && chosen.size <= MAX_FILE_SIZE && /\.zip$/i.test(chosen.name);
        this.file.set(valid ? chosen : undefined);
        this.invalidFile.set(!valid);
        this.uploadedNow.set(false);
    }

    protected clearFile(): void {
        this.file.set(undefined);
        this.invalidFile.set(false);
    }

    protected onEntryPathInput(input: HTMLInputElement): void {
        this.entryPath.set(input.value);
    }

    protected upload(): void {
        const file = this.file();
        if (!file || this.isBusy()) {
            return;
        }
        this.isBusy.set(true);
        this.uploadedNow.set(false);
        const entryPath = this.entryPath().trim() || undefined;
        this.interactiveSlidesApi
            .uploadInteractiveSlides(this.lectureId(), this.unitId(), file, entryPath)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (slides) => {
                    this.current.set(slides);
                    this.file.set(undefined);
                    this.uploadedNow.set(true);
                    this.isBusy.set(false);
                },
                // The alert service shows the reason of the server, for example the file that the archive must not contain.
                error: () => this.isBusy.set(false),
            });
    }

    protected confirmRemoval(): void {
        this.confirmation.confirm({
            header: this.translate.instant('artemisApp.interactiveSlides.manage.removeTitle'),
            message: this.translate.instant('artemisApp.interactiveSlides.manage.removeQuestion'),
            acceptLabel: this.translate.instant('artemisApp.interactiveSlides.manage.remove'),
            rejectLabel: this.translate.instant('artemisApp.interactiveSlides.manage.keep'),
            acceptSeverity: 'danger',
            rejectSeverity: 'primary',
            accept: () => this.remove(),
        });
    }

    private remove(): void {
        this.isBusy.set(true);
        this.interactiveSlidesApi
            .deleteInteractiveSlides(this.lectureId(), this.unitId())
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    this.current.set(undefined);
                    this.uploadedNow.set(false);
                    this.isBusy.set(false);
                },
                error: () => this.isBusy.set(false),
            });
    }

    protected retry(): void {
        this.loadCurrent(this.lectureId(), this.unitId());
    }

    private loadCurrent(lectureId: number, unitId: number): void {
        this.isLoading.set(true);
        this.loadFailed.set(false);
        this.interactiveSlidesApi
            .getInteractiveSlides(lectureId, unitId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                // The server answers 204 without a body when the unit has no interactive slides.
                next: (slides) => {
                    this.current.set(slides ?? undefined);
                    this.isLoading.set(false);
                },
                error: () => {
                    this.loadFailed.set(true);
                    this.isLoading.set(false);
                },
            });
    }
}
