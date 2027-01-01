import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, WritableSignal, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { CourseLearnerProfileApi } from 'app/openapi/api/course-learner-profile-api';
import { CourseLearnerProfile } from 'app/openapi/model/course-learner-profile';
import { firstValueFrom } from 'rxjs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { COURSE_LEARNER_PROFILE_OPTIONS } from 'app/account/user/settings/learning/entities/course-learner-profile-options.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/** Range of the profile values on a Likert scale. Must be the same as in the server in CourseLearnerProfile.java */
const MIN_PROFILE_VALUE = 1;
const MAX_PROFILE_VALUE = 5;

const isInProfileRange = (value: number): boolean => value >= MIN_PROFILE_VALUE && value <= MAX_PROFILE_VALUE;

/**
 * Component for managing course-specific learner profiles.
 * This component allows users to view and modify their learning preferences for specific courses,
 * including their aim for grades/bonus, time investment, and repetition intensity.
 */
@Component({
    selector: 'jhi-course-learner-profile',
    templateUrl: './course-learner-profile.component.html',
    imports: [TranslateDirective, FormsModule, TumAetUiPanelComponent, TumAetUiSelectComponent, ArtemisTranslatePipe],
})
export class CourseLearnerProfileComponent implements OnInit {
    private readonly alertService = inject(AlertService);
    private readonly courseLearnerProfileApi = inject(CourseLearnerProfileApi);
    protected readonly translateService = inject(TranslateService);

    /** Signal containing the list of course learner profiles for the current user */
    public readonly courseLearnerProfiles = signal<CourseLearnerProfile[]>([]);

    /** Currently selected course, or undefined while none is selected */
    readonly activeCourseId = signal<number | undefined>(undefined);

    /** Selectable courses, derived from the profiles loaded for the current user. */
    protected readonly courseOptions = computed(() => this.courseLearnerProfiles().map((profile) => ({ label: profile.courseTitle ?? '', value: profile.courseId })));

    /** Flag indicating whether the profile editing is disabled */
    readonly disabled = signal<boolean>(true);

    /**
     * Options mapped from shared options with translated labels.
     */
    protected readonly aimForGradeOrBonusOptions = COURSE_LEARNER_PROFILE_OPTIONS.map((option) => ({
        label: this.translateService.instant(option.translationKey),
        value: option.level,
    }));
    protected readonly timeInvestmentOptions = COURSE_LEARNER_PROFILE_OPTIONS.map((option) => ({
        label: this.translateService.instant(option.translationKey),
        value: option.level,
    }));
    protected readonly repetitionIntensityOptions = COURSE_LEARNER_PROFILE_OPTIONS.map((option) => ({
        label: this.translateService.instant(option.translationKey),
        value: option.level,
    }));

    /** Default value for profile settings */
    private readonly defaultProfileValue = MIN_PROFILE_VALUE;

    /** Signals for course learner profile settings */
    aimForGradeOrBonus = signal<number>(this.defaultProfileValue);
    timeInvestment = signal<number>(this.defaultProfileValue);
    repetitionIntensity = signal<number>(this.defaultProfileValue);

    ngOnInit(): void {
        void this.initializeCourseLearnerProfileComponent();
    }

    private async initializeCourseLearnerProfileComponent(): Promise<void> {
        await this.loadProfiles();
    }

    /**
     * Handles course selection.
     * Updates the active course and loads its profile, or clears the selection.
     * @param courseId - The selected course id, or undefined when the selection was cleared
     */
    courseChanged(courseId: unknown): void {
        if (typeof courseId !== 'number') {
            this.activeCourseId.set(undefined);
            this.disabled.set(true);
            return;
        }

        this.activeCourseId.set(courseId);
        this.disabled.set(false);
        this.loadProfileForCourse(courseId);
    }

    /**
     * Applies a segmented-control selection and saves the profile.
     * The control clears to `undefined` only when empty selection is allowed, which it is not here, so a
     * non-numeric value is ignored rather than written to the profile.
     */
    protected onSelectionChange(target: WritableSignal<number>, value: unknown): void {
        if (typeof value !== 'number') {
            return;
        }
        target.set(value);
        void this.onToggleChange();
    }

    /**
     * Loads the learner profile for a specific course.
     * @param courseId - The ID of the course to load the profile for
     */
    private loadProfileForCourse(courseId: number): void {
        const courseLearnerProfile = this.getCourseLearnerProfile(courseId);
        if (!courseLearnerProfile) {
            return;
        }

        this.updateProfileValues(courseLearnerProfile);
    }

    /**
     * Updates the profile values in the component's signals.
     * @param courseLearnerProfile - The course learner profile containing the values to update
     */
    private updateProfileValues(courseLearnerProfile: CourseLearnerProfile): void {
        this.aimForGradeOrBonus.set(courseLearnerProfile.aimForGradeOrBonus);
        this.timeInvestment.set(courseLearnerProfile.timeInvestment);
        this.repetitionIntensity.set(courseLearnerProfile.repetitionIntensity);
    }

    /**
     * Retrieves the learner profile for a specific course.
     * @param courseId - The ID of the course to get the profile for
     * @returns The course learner profile or undefined if not found
     */
    private getCourseLearnerProfile(courseId: number): CourseLearnerProfile | undefined {
        return this.courseLearnerProfiles().find((profile) => profile.courseId === courseId);
    }

    /**
     * Loads all course learner profiles for the current user. The server creates the missing ones, because an update needs their ids.
     * Handles any errors that occur during the loading process.
     */
    private async loadProfiles(): Promise<void> {
        try {
            const profiles = await firstValueFrom(this.courseLearnerProfileApi.createMissingCourseLearnerProfiles());
            this.courseLearnerProfiles.set(profiles);
            if (profiles.length > 0) {
                this.courseChanged(profiles[0].courseId);
            }
        } catch (error) {
            this.handleError(error);
        }
    }

    /**
     * Handles changes to any of the profile toggles.
     * Validates and saves the updated profile if valid.
     */
    async onToggleChange(): Promise<void> {
        const activeCourseId = this.activeCourseId();
        if (!activeCourseId) return;

        const courseLearnerProfile = this.getCourseLearnerProfile(activeCourseId);
        if (!courseLearnerProfile) return;

        const updatedProfile = cloneWith(courseLearnerProfile, {
            aimForGradeOrBonus: this.aimForGradeOrBonus(),
            timeInvestment: this.timeInvestment(),
            repetitionIntensity: this.repetitionIntensity(),
        });

        if (![updatedProfile.aimForGradeOrBonus, updatedProfile.timeInvestment, updatedProfile.repetitionIntensity].every(isInProfileRange)) {
            this.alertService.addAlert({
                type: AlertType.DANGER,
                message: 'artemisApp.learnerProfile.courseLearnerProfile.invalidRange',
            });
            return;
        }

        // Save the updated profile
        try {
            const savedProfile = await firstValueFrom(this.courseLearnerProfileApi.updateCourseLearnerProfile(updatedProfile.id, updatedProfile));

            // Update the profiles array using signal's update method
            this.courseLearnerProfiles.update((profiles) => profiles.map((profile) => (profile.id === savedProfile.id ? savedProfile : profile)));

            this.updateProfileValues(savedProfile);

            this.alertService.closeAll();
            this.alertService.addAlert({
                type: AlertType.SUCCESS,
                message: 'artemisApp.learnerProfile.courseLearnerProfile.profileSaved',
            });
        } catch (error) {
            this.handleError(error);
        }
    }

    /**
     * Handles errors that occur during API calls or other operations.
     * Displays appropriate error messages to the user.
     * @param error - The error that occurred
     */
    private handleError(error: unknown): void {
        let errorMessage: string;

        if (error instanceof HttpErrorResponse) {
            errorMessage = error.error?.title || error.headers?.get('x-artemisapp-alert') || 'An error occurred';
        } else {
            errorMessage = 'An unexpected error occurred';
        }

        this.alertService.addAlert({
            type: AlertType.DANGER,
            message: errorMessage,
            disableTranslation: true,
        });
    }
}
