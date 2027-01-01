import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseLearnerProfileComponent } from 'app/account/user/settings/learning/course-learner-profile/course-learner-profile.component';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseLearnerProfileApi } from 'app/openapi/api/course-learner-profile-api';
import { CourseLearnerProfile } from 'app/openapi/model/course-learner-profile';
import { Course } from 'app/course/shared/entities/course.model';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('CourseLearnerProfileComponent', () => {
    let fixture: ComponentFixture<CourseLearnerProfileComponent>;
    let component: CourseLearnerProfileComponent;

    let courseManagementService: CourseManagementService;
    let courseLearnerProfileApi: CourseLearnerProfileApi;
    let alertService: AlertService;

    let updateCourseLearnerProfileSpy: ReturnType<typeof vi.spyOn>;

    const course1: Course = {
        id: 1,
        title: 'Course 1',
    };
    const course2: Course = {
        id: 2,
        title: 'Course 2',
    };
    const courses = [course1, course2];

    // The ids differ from the course ids, so a mix-up of the two fails.
    const clp1: CourseLearnerProfile = { id: 11, courseId: 1, courseTitle: 'Course 1', aimForGradeOrBonus: 2, timeInvestment: 2, repetitionIntensity: 2 };
    const clp2: CourseLearnerProfile = { id: 12, courseId: 2, courseTitle: 'Course 2', aimForGradeOrBonus: 1, timeInvestment: 1, repetitionIntensity: 1 };
    const profiles = [clp1, clp2];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                SessionStorageService,
                { provide: AlertService, useClass: MockAlertService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        courseLearnerProfileApi = TestBed.inject(CourseLearnerProfileApi);
        alertService = TestBed.inject(AlertService);

        courseManagementService = TestBed.inject(CourseManagementService);

        fixture = TestBed.createComponent(CourseLearnerProfileComponent);
        component = fixture.componentInstance;

        vi.spyOn(courseManagementService, 'find').mockImplementation((courseId) => {
            if (courseId < 1 || courseId > 2) {
                return of(new HttpResponse<Course>({ status: 200 }));
            }

            return of(
                new HttpResponse<Course>({
                    status: 200,
                    body: courses[courseId - 1],
                }),
            );
        });

        vi.spyOn(courseLearnerProfileApi, 'createMissingCourseLearnerProfiles').mockReturnValue(of(profiles));

        updateCourseLearnerProfileSpy = vi.spyOn(courseLearnerProfileApi, 'updateCourseLearnerProfile');

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        await fixture.whenStable();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    /** Selects a course the way the select control does: by emitting the option's value. */
    function selectCourse(id: number | undefined) {
        component.courseChanged(id);
        fixture.detectChanges();
    }

    it('should initialize', () => {
        expect(component).toBeTruthy();
        expect(component.courseLearnerProfiles()).toEqual(profiles);
        expect(component.activeCourseId()).toBe(profiles[0].courseId);
        expect(component.disabled()).toBe(false);
        expect(component.aimForGradeOrBonus()).toBe(profiles[0].aimForGradeOrBonus);
    });

    it('should select active course', () => {
        const course = 1;
        selectCourse(course);
        expect(component.activeCourseId()).toBe(course);
    });

    async function setupUpdateTest(courseIndex: number, courseId: number, mockUpdate: boolean): Promise<CourseLearnerProfile> {
        const newProfile: CourseLearnerProfile = { ...profiles[courseIndex], repetitionIntensity: 1, aimForGradeOrBonus: 2, timeInvestment: 3 };

        // Set up component state
        component.courseLearnerProfiles.set([...profiles]);
        component.activeCourseId.set(courseId);
        component.disabled.set(false);

        // Set the profile values in the component's signals
        component.aimForGradeOrBonus.set(newProfile.aimForGradeOrBonus);
        component.timeInvestment.set(newProfile.timeInvestment);
        component.repetitionIntensity.set(newProfile.repetitionIntensity);

        // Update the profile in the component's state
        const updatedProfiles = [...profiles];
        updatedProfiles[courseIndex] = newProfile;
        component.courseLearnerProfiles.set(updatedProfiles);

        if (mockUpdate) {
            updateCourseLearnerProfileSpy.mockReturnValue(of(newProfile));
        } else {
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => new Error('Bad Request')));
        }

        await component.onToggleChange();
        await fixture.whenStable();
        fixture.detectChanges();

        return newProfile;
    }

    function validateUpdate(index: number, profile: CourseLearnerProfile) {
        expect(updateCourseLearnerProfileSpy).toHaveBeenCalled();
        expect(updateCourseLearnerProfileSpy).toHaveBeenCalledWith(profile.id, profile);
        expect(component.courseLearnerProfiles()[index]).toEqual(profile);
    }

    async function validateError(courseId: number, index: number, profile: CourseLearnerProfile) {
        await fixture.whenStable();
        expect(updateCourseLearnerProfileSpy).toHaveBeenCalled();
        expect(updateCourseLearnerProfileSpy).toHaveBeenCalledWith(profile.id, profile);
        expect(component.courseLearnerProfiles()[index]).toEqual(profile);
    }

    describe('Making put requests', () => {
        it('should store the values of the selected course under the id of its profile', async () => {
            component.courseChanged(clp2.courseId);
            component.aimForGradeOrBonus.set(4);

            const saved = component.onToggleChange();

            const request = TestBed.inject(HttpTestingController).expectOne({ method: 'PUT', url: '/api/atlas/course-learner-profiles/12' });
            const expected = { ...clp2, aimForGradeOrBonus: 4 };
            expect(request.request.body).toEqual(expected);
            request.flush(expected);
            await saved;
            expect(component.courseLearnerProfiles()).toEqual([clp1, expected]);
        });

        it('should update profile on successful request', async () => {
            const courseIndex = 1;
            const profile = await setupUpdateTest(courseIndex, profiles[courseIndex].courseId, true);
            validateUpdate(courseIndex, profile);
        });

        it('should error on bad request', async () => {
            const courseIndex = 1;
            const profile = await setupUpdateTest(courseIndex, profiles[courseIndex].courseId, false);
            await validateError(profiles[courseIndex].courseId, courseIndex, profile);
        });

        it('should not update profile when activeCourseId is null', async () => {
            // Arrange
            component.activeCourseId.set(undefined);
            component.disabled.set(false);

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(updateCourseLearnerProfileSpy).not.toHaveBeenCalled();
        });

        it('should not update profile when course profile is not found', async () => {
            // Arrange
            component.activeCourseId.set(999); // Non-existent course ID
            component.disabled.set(false);

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(updateCourseLearnerProfileSpy).not.toHaveBeenCalled();
        });

        it('should show error when profile values are invalid', async () => {
            // Arrange
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            // Set invalid values (outside valid range)
            component.aimForGradeOrBonus.set(-1);
            component.timeInvestment.set(6);
            component.repetitionIntensity.set(7);

            // Act
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(updateCourseLearnerProfileSpy).not.toHaveBeenCalled();
        });
    });

    describe('Error handling', () => {
        it('should handle non-HTTP error when loading profiles', async () => {
            // Arrange
            const genericError = new Error('Network error');
            vi.spyOn(courseLearnerProfileApi, 'createMissingCourseLearnerProfiles').mockReturnValue(throwError(() => genericError));
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Act - Call ngOnInit which internally calls loadProfiles
            await component['initializeCourseLearnerProfileComponent']();
            await fixture.whenStable();

            // Assert
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'An unexpected error occurred',
                disableTranslation: true,
            });
        });

        it('should handle HTTP error during profile update', async () => {
            // Arrange
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            const httpError = new HttpErrorResponse({
                error: { title: 'Server Error' },
                status: 500,
            });
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => httpError));
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert
            expect(updateCourseLearnerProfileSpy).toHaveBeenCalled();
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Server Error',
                disableTranslation: true,
            });
        });

        it('should handle HTTP error with headers during profile update', async () => {
            // Arrange
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            const httpError = new HttpErrorResponse({
                error: { title: 'Server Error' },
                status: 500,
                headers: new HttpHeaders().set('x-artemisapp-alert', 'Custom Error Message'),
            });
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => httpError));
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert - handleError prioritizes error.error?.title over header
            expect(updateCourseLearnerProfileSpy).toHaveBeenCalled();
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Server Error',
                disableTranslation: true,
            });
        });

        it('should handle HTTP error with only header message during profile update', async () => {
            // Arrange
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            const httpError = new HttpErrorResponse({
                status: 500,
                headers: new HttpHeaders().set('x-artemisapp-alert', 'Custom Error Message'),
            });
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => httpError));
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            // Assert - handleError uses header when no title is present
            expect(updateCourseLearnerProfileSpy).toHaveBeenCalled();
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Custom Error Message',
                disableTranslation: true,
            });
        });

        it('should handle HTTP error with title through API failure', async () => {
            // Arrange
            const httpError = new HttpErrorResponse({
                error: { title: 'Custom error message' },
                status: 400,
            });
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Set up component state and trigger error through API call
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => httpError));
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Custom error message',
                disableTranslation: true,
            });
        });

        it('should handle HTTP error with x-artemisapp-alert header through API failure', async () => {
            // Arrange
            const httpError = new HttpErrorResponse({
                headers: new HttpHeaders().set('x-artemisapp-alert', 'Header error message'),
                status: 400,
            });
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Set up component state and trigger error through API call
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => httpError));
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'Header error message',
                disableTranslation: true,
            });
        });

        it('should handle generic error through API failure', async () => {
            // Arrange
            const genericError = new Error('Generic error');
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            // Set up component state and trigger error through API call
            updateCourseLearnerProfileSpy.mockReturnValue(throwError(() => genericError));
            const courseIndex = 1;
            const courseId = profiles[courseIndex].courseId;
            component.courseLearnerProfiles.set([...profiles]);
            component.activeCourseId.set(courseId);
            component.disabled.set(false);

            // Act - Call onToggleChange which will trigger handleError
            await component.onToggleChange();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'An unexpected error occurred',
                disableTranslation: true,
            });
        });
    });

    describe('Course selection', () => {
        it('should load the profile when a course is picked in the select', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            // Drive the real control so the template's (selectionChange) binding is covered, not just the handler.
            const trigger = fixture.nativeElement.querySelector('tumaet-ui-select button[role="combobox"]') as HTMLButtonElement;
            expect(trigger).not.toBeNull();
            trigger.click();
            fixture.detectChanges();

            const option = [...document.querySelectorAll('[role="option"]')].find((o) => o.textContent?.includes(courses[0].title!)) as HTMLElement;
            expect(option).not.toBeNull();
            option.click();
            fixture.detectChanges();

            expect(component.activeCourseId()).toBe(clp1.courseId);
            expect(component.disabled()).toBeFalsy();
        });

        it('should handle selection of no course', () => {
            // Arrange
            selectCourse(undefined);

            // Assert
            expect(component.activeCourseId()).toBeUndefined();
            expect(component.disabled()).toBeTruthy();
        });

        it('should load profile when course is selected', () => {
            // Arrange
            const courseId = 1;
            selectCourse(courseId);

            // Assert
            expect(component.activeCourseId()).toBe(courseId);
            expect(component.disabled()).toBeFalsy();
            expect(component.aimForGradeOrBonus()).toBe(clp1.aimForGradeOrBonus);
            expect(component.timeInvestment()).toBe(clp1.timeInvestment);
            expect(component.repetitionIntensity()).toBe(clp1.repetitionIntensity);
        });
    });

    describe('Profile management', () => {
        it('should update profile values correctly through course selection', () => {
            // Arrange
            const profile: CourseLearnerProfile = { id: 11, courseId: 1, courseTitle: 'Test Course', aimForGradeOrBonus: 3, timeInvestment: 4, repetitionIntensity: 5 };
            component.courseLearnerProfiles.set([profile]);

            // Act - Test through course selection which internally calls updateProfileValues
            component.courseChanged(1);

            // Assert
            expect(component.aimForGradeOrBonus()).toBe(3);
            expect(component.timeInvestment()).toBe(4);
            expect(component.repetitionIntensity()).toBe(5);
        });

        it('should get course learner profile by course ID through course selection', () => {
            // Arrange
            component.courseLearnerProfiles.set(profiles);

            // Act - Test through course selection which internally calls getCourseLearnerProfile
            component.courseChanged(1);

            // Assert - Should load the profile for course 1
            expect(component.aimForGradeOrBonus()).toBe(clp1.aimForGradeOrBonus);
            expect(component.timeInvestment()).toBe(clp1.timeInvestment);
            expect(component.repetitionIntensity()).toBe(clp1.repetitionIntensity);
        });

        it('should keep the current values for a non-existent course ID', () => {
            // Arrange
            component.courseLearnerProfiles.set(profiles);

            // Act - Test through course selection with non-existent course
            component.courseChanged(999);

            // No profile was found, so the existing values stay in place.
            expect(component.aimForGradeOrBonus()).toBe(clp1.aimForGradeOrBonus);
            expect(component.timeInvestment()).toBe(clp1.timeInvestment);
            expect(component.repetitionIntensity()).toBe(clp1.repetitionIntensity);
        });
    });
});
