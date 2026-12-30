import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { EMPTY, Subject, catchError, finalize, switchMap } from 'rxjs';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { ScienceSettingsService } from 'app/account/user/settings/profile/science-settings/science-settings.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { ScienceApi } from 'app/openapi/api/science-api';
import { ScienceCourseConsentSettings } from 'app/openapi/model/science-course-consent-settings';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiListComponent, TumAetUiListItemDirective } from '@tumaet/ui-angular/list';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

@Component({
    selector: 'jhi-science-settings',
    templateUrl: 'science-settings.component.html',
    styleUrls: ['../../user-settings.css'],
    providers: [TumAetUiConfirmationService],
    imports: [
        FormsModule,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiConfirmDialogComponent,
        TumAetUiListComponent,
        TumAetUiListItemDirective,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiToggleSwitchComponent,
        TumAetUiTooltipDirective,
    ],
})
export class ScienceSettingsComponent implements OnInit {
    private readonly destroyRef = inject(DestroyRef);
    private readonly scienceSettingsService = inject(ScienceSettingsService);
    private readonly scienceApi = inject(ScienceApi);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);
    private readonly featureToggleService = inject(FeatureToggleService);
    private readonly confirmationService = inject(TumAetUiConfirmationService);

    protected readonly faCircleInfo = faCircleInfo;

    readonly consents = signal<ScienceCourseConsentSettings[]>([]);
    /** True until this page's own response arrived, so nothing but the spinner shows before it. */
    readonly loading = signal(true);
    readonly loadFailed = signal(false);
    readonly scienceFeatureActive = signal(true);
    /** A consent save or data deletion locks every action until its request finishes. */
    readonly actionPending = signal(false);

    /** Every load goes through here, so only the latest one answers and none answers after the page is gone. */
    private readonly loads = new Subject<boolean>();

    ngOnInit(): void {
        this.loads
            .pipe(
                switchMap((featureActive) =>
                    featureActive
                        ? this.scienceSettingsService.getConsents().pipe(
                              // Inside the switchMap, so a failed load does not end the stream and a later reload still works.
                              catchError((error) => {
                                  this.loading.set(false);
                                  this.loadFailed.set(true);
                                  this.alertService.error('error.unexpectedError', { error: error.message });
                                  return EMPTY;
                              }),
                          )
                        : EMPTY,
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((consents) => {
                this.consents.set(consents);
                this.loadFailed.set(false);
                this.loading.set(false);
            });

        this.featureToggleService
            .getFeatureToggleActive(FeatureToggle.Science)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((active) => {
                this.scienceFeatureActive.set(active);
                this.loadConsents();
            });
    }

    /** Loads the consents while the feature is on; switched off, it cancels a running load and shows the message. */
    loadConsents(): void {
        const featureActive = this.scienceFeatureActive();
        this.loading.set(featureActive);
        this.loads.next(featureActive);
    }

    /**
     * Stores the decision the switch has just moved to.
     *
     * The new state comes from the switch rather than from inverting the row, so a row reloaded underneath
     * the click cannot send the opposite of what the student saw. The row is updated before the request, because the
     * switch keeps its own visual state and would otherwise keep showing a decision the server never stored. The switch
     * stays locked until the server answered, and then shows the decision it confirmed.
     *
     * @param consent the row that was toggled
     * @param active  the state the switch moved to
     */
    toggleConsent(consent: ScienceCourseConsentSettings, active: boolean): void {
        if (this.actionPending()) {
            return;
        }
        const courseId = consent.courseId;
        this.actionPending.set(true);
        this.applyConsentLocally(courseId, active);
        this.scienceApi
            .saveConsentForCurrentUser(courseId, { active })
            .pipe(
                finalize(() => this.actionPending.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: () => {
                    // A list load still running may have read the decision before this save committed, and would then
                    // overwrite it. Starting it again cancels that read, and the new one sees the stored decision.
                    if (this.loading()) {
                        this.loadConsents();
                    }
                    this.alertService.success('artemisApp.userSettings.saveSettingsSuccessAlert');
                },
                error: (error) => {
                    // Re-read rather than put the row back: a withdrawal stores the decision before recording it, so a
                    // failure can still have changed the stored state, and guessing at it would show consent the server
                    // does not have.
                    this.loadConsents();
                    this.alertService.error('error.unexpectedError', { error: error.message });
                },
            });
    }

    private applyConsentLocally(courseId: number, active?: boolean): void {
        this.consents.update((consents) => consents.map((consent) => (consent.courseId === courseId ? cloneWith(consent, { active }) : consent)));
    }

    deleteData(consent: ScienceCourseConsentSettings): void {
        if (this.actionPending()) {
            return;
        }
        const courseTitle = consent.courseTitle ?? this.translateService.instant('artemisApp.userSettings.scienceSettingsPage.thisCourse');
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.userSettings.scienceSettingsPage.deleteData', { courseTitle }),
            message: this.translateService.instant('artemisApp.userSettings.scienceSettingsPage.deleteDataQuestion', { courseTitle }),
            acceptLabel: this.translateService.instant('entity.action.delete'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            icon: faTriangleExclamation,
            accept: () => this.confirmDeleteData(consent, courseTitle),
        });
    }

    private confirmDeleteData(consent: ScienceCourseConsentSettings, courseTitle: string): void {
        if (this.actionPending()) {
            return;
        }
        this.actionPending.set(true);
        this.scienceApi
            .deleteScienceDataForCurrentUser(consent.courseId)
            .pipe(
                finalize(() => this.actionPending.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                // The deletion removes interaction events only, so the consent row itself survives; it is reloaded so the
                // page cannot keep showing state from before the deletion.
                next: () => {
                    this.alertService.success('artemisApp.userSettings.scienceSettingsPage.deleteDataSuccess', { courseTitle });
                    this.loadConsents();
                },
                error: (error) => this.alertService.error('error.unexpectedError', { error: error.message }),
            });
    }
}
