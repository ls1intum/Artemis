import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import dayjs from 'dayjs/esm';
import { Observable } from 'rxjs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadFile } from 'app/foundation/util/download.util';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';

/**
 * The solution study of an exercise on its detail page: end it, export its data as often as needed, and delete the data.
 * Ending makes the exercise ordinary again; the groups stay for the export until they are deleted, and the box keeps saying that it was a study.
 */
@Component({
    selector: 'jhi-iris-solution-study-end',
    template: `
        <section class="mb-8 rounded-md border border-(--border-color) p-6" data-testid="iris-solution-study-end-section">
            <h3 jhiTranslate="artemisApp.iris.solutionStudySetting.title"></h3>
            @if (active()) {
                <p jhiTranslate="artemisApp.iris.solutionStudySetting.runningHint"></p>
                <button
                    type="button"
                    tumAetUiButton
                    severity="danger"
                    class="mb-6"
                    data-testid="iris-solution-study-end"
                    [disabled]="busy()"
                    (click)="confirmEnd()"
                    jhiTranslate="artemisApp.iris.solutionStudySetting.end"
                ></button>
            } @else if (hasData()) {
                <p jhiTranslate="artemisApp.iris.solutionStudySetting.endedHint"></p>
            } @else if (hasData() === false) {
                <p class="mb-0" data-testid="iris-solution-study-deleted" jhiTranslate="artemisApp.iris.solutionStudySetting.deletedHint"></p>
            }
            @if (active() || hasData()) {
                <div class="flex flex-wrap items-end gap-4">
                    <tumaet-ui-date-picker
                        inputId="iris-solution-study-until"
                        data-testid="iris-solution-study-until"
                        labelName="artemisApp.iris.solutionStudySetting.until"
                        [shouldDisplayTimeZoneWarning]="false"
                        [(value)]="until"
                        (inputValidityChange)="untilValid.set($event)"
                    />
                    <button
                        type="button"
                        tumAetUiButton
                        severity="secondary"
                        data-testid="iris-solution-study-export"
                        [disabled]="!until() || !untilValid() || busy()"
                        (click)="export()"
                        jhiTranslate="artemisApp.iris.solutionStudySetting.export"
                    ></button>
                    @if (!active()) {
                        <button
                            type="button"
                            tumAetUiButton
                            severity="danger"
                            data-button-intent="destructive"
                            data-button-intent-reason="Permanently deletes the study group assignments."
                            data-testid="iris-solution-study-delete"
                            [disabled]="busy()"
                            (click)="confirmDelete()"
                            jhiTranslate="artemisApp.iris.solutionStudySetting.delete"
                        ></button>
                    }
                </div>
            }
        </section>
        <tumaet-ui-confirm-dialog />
    `,
    imports: [TumAetUiButtonDirective, TumAetUiConfirmDialogComponent, TumAetUiDatePickerComponent, TranslateDirective],
    providers: [TumAetUiConfirmationService],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudyEndComponent implements OnInit {
    private readonly irisSolutionStudyService = inject(IrisSolutionStudyService);
    private readonly confirmation = inject(TumAetUiConfirmationService);
    private readonly translate = inject(TranslateService);
    private readonly alertService = inject(AlertService);

    readonly exerciseId = input.required<number>();
    /** Whether the study is running, from the loaded exercise; otherwise it has ended. */
    readonly running = input(false);

    protected readonly active = signal(false);
    /** Undefined until an ended study has asked whether its data still exists. */
    protected readonly hasData = signal<boolean | undefined>(undefined);
    protected readonly until = signal<dayjs.Dayjs | undefined>(undefined);
    /** The picker keeps its last valid date while the typed text is invalid, so the export waits for valid text. */
    protected readonly untilValid = signal(true);
    protected readonly busy = signal(false);

    ngOnInit(): void {
        this.active.set(this.running());
        // An ended study shows its data until it is deleted; only that needs a request.
        if (!this.running()) {
            this.loadHasData();
        }
    }

    private loadHasData(): void {
        this.irisSolutionStudyService.hasData(this.exerciseId()).subscribe((hasData) => this.hasData.set(hasData));
    }

    protected confirmEnd(): void {
        this.confirm('end', 'endConfirm', () =>
            this.run(this.irisSolutionStudyService.end(this.exerciseId()), () => {
                this.active.set(false);
                // A study ended before anyone was started has no data to export.
                this.loadHasData();
            }),
        );
    }

    protected export(): void {
        const exerciseId = this.exerciseId();
        this.run(this.irisSolutionStudyService.export(exerciseId, this.until()!.toISOString()), (zip) => downloadFile(zip, `iris-solution-study-${exerciseId}.zip`));
    }

    protected confirmDelete(): void {
        this.confirm('delete', 'deleteConfirm', () => this.run(this.irisSolutionStudyService.deleteData(this.exerciseId()), () => this.hasData.set(false)));
    }

    private confirm(action: string, message: string, accept: () => void): void {
        const label = this.translate.instant(`artemisApp.iris.solutionStudySetting.${action}`);
        this.confirmation.confirm({
            header: label,
            message: this.translate.instant(`artemisApp.iris.solutionStudySetting.${message}`),
            acceptLabel: label,
            rejectLabel: this.translate.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            accept,
        });
    }

    private run<T>(request: Observable<T>, done: (result: T) => void): void {
        this.busy.set(true);
        request.subscribe({
            next: (result) => {
                this.busy.set(false);
                done(result);
            },
            error: () => {
                this.busy.set(false);
                this.alertService.error('artemisApp.iris.solutionStudySetting.failed');
            },
        });
    }
}
