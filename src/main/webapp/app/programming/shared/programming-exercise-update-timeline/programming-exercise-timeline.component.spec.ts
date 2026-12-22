import dayjs from 'dayjs/esm';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ProgrammingExerciseTimelineComponent } from './programming-exercise-timeline.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { BehaviorSubject } from 'rxjs';
import { ActivatedRoute, UrlSegment, convertToParamMap } from '@angular/router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { IS_DISPLAYED_IN_SIMPLE_MODE, ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { Course } from 'app/course/shared/entities/course.model';
import { BuildPhasesTemplateService } from 'app/programming/shared/services/build-phases-template.service';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { TimelineComponent, TimelineStatus } from 'app/shared-ui/timeline/timeline.component';

describe('ProgrammingExerciseUpdateTimelineComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseTimelineComponent>;
    let component: ProgrammingExerciseTimelineComponent;
    let activatedRouteUrlSubject: BehaviorSubject<UrlSegment[]>;
    let httpTestingController: HttpTestingController;
    let profileService: ProfileService;

    const startDate = dayjs().add(5, 'days');
    const nextDueDate = dayjs().add(6, 'days');
    const afterDueDate = dayjs().add(7, 'days');
    const exampleSolutionPublicationDate = dayjs().add(9, 'days');
    let exercise: ProgrammingExercise;

    beforeEach(() => {
        activatedRouteUrlSubject = new BehaviorSubject<UrlSegment[]>([{ path: 'programming-exercises' }] as UrlSegment[]);
        TestBed.configureTestingModule({
            imports: [ProgrammingExerciseTimelineComponent],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: { params: { courseId: '1' }, paramMap: convertToParamMap({ courseId: '1' }) },
                        url: activatedRouteUrlSubject.asObservable(),
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                BuildPhasesTemplateService,
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        httpTestingController = TestBed.inject(HttpTestingController);
        profileService = TestBed.inject(ProfileService);

        exercise = {
            id: 42,
            dueDate: nextDueDate,
            startDate,
            buildAndTestStudentSubmissionsAfterDueDate: afterDueDate,
            exampleSolutionPublicationDate,
        } as ProgrammingExercise;
    });

    function createTestComponent() {
        fixture = TestBed.createComponent(ProgrammingExerciseTimelineComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('isExamMode', false);
        fixture.componentRef.setInput('exampleSolutionPublicationDateSet', !!exercise.exampleSolutionPublicationDate);
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', undefined);
        fixture.componentRef.setInput('startDate', exercise.startDate);
        fixture.componentRef.setInput('dueDate', exercise.dueDate);
        fixture.componentRef.setInput('buildAndTestStudentSubmissionsAfterDueDate', exercise.buildAndTestStudentSubmissionsAfterDueDate);
        fixture.componentRef.setInput('assessmentDueDate', exercise.assessmentDueDate);
        fixture.componentRef.setInput('exampleSolutionPublicationDate', exercise.exampleSolutionPublicationDate);
        fixture.componentRef.setInput('assessmentType', exercise.assessmentType);
        fixture.componentRef.setInput('releaseTestsWithExampleSolution', exercise.releaseTestsWithExampleSolution);
        fixture.detectChanges();
    }

    afterEach(() => {
        httpTestingController.verify();
        vi.restoreAllMocks();
    });

    const itemLabels = (items = component.timelineItems()) => items.map((item) => item.labelStringKey.replace('artemisApp.exercise.', ''));
    const setSimpleMode = () => {
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', IS_DISPLAYED_IN_SIMPLE_MODE);
        fixture.detectChanges();
    };

    it('shows every date of a course exercise in the order in which they happen', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        createTestComponent();

        expect(itemLabels()).toEqual(['releaseDate', 'startDate', 'dueDate', 'dateForRunningTestsAfterDueDate', 'assessmentDueDate', 'exampleSolutionPublicationDate']);
        expect(component.timelineItems().some((item) => item.collapsed)).toBe(false);
    });

    it('keeps hidden dates in the simple mode', () => {
        exercise.buildAndTestStudentSubmissionsAfterDueDate = undefined;
        createTestComponent();
        setSimpleMode();

        expect(component.startDate()).toEqual(startDate);
        expect(component.exampleSolutionPublicationDate()).toEqual(exampleSolutionPublicationDate);
        expect(itemLabels(component.timelineItems().filter((item) => item.collapsed))).toEqual(['startDate', 'exampleSolutionPublicationDate']);
    });

    it('keeps the date for running the tests again in the simple mode without showing it', () => {
        createTestComponent();
        setSimpleMode();

        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toEqual(afterDueDate);
        expect(component.timelineItems().find((item) => item.labelStringKey === 'artemisApp.exercise.dateForRunningTestsAfterDueDate')?.collapsed).toBe(true);
        expect(fixture.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate')).toBeNull();
    });

    it('keeps the hidden date for running the tests again while there is no due date', () => {
        createTestComponent();
        setSimpleMode();

        component.dueDate.set(undefined);
        fixture.detectChanges();
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toEqual(afterDueDate);
        expect(itemLabels()).not.toContain('dateForRunningTestsAfterDueDate');

        component.dueDate.set(nextDueDate.add(1, 'hour'));
        fixture.detectChanges();
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toEqual(afterDueDate);
        expect(itemLabels()).toContain('dateForRunningTestsAfterDueDate');
    });

    it('does not check the order of the hidden date for running the tests again while there is no due date', () => {
        exercise.startDate = afterDueDate.add(1, 'hour');
        createTestComponent();
        setSimpleMode();
        let status: TimelineStatus | undefined;
        component.timelineStatus.subscribe((value) => (status = value));
        component.dueDate.set(undefined);
        fixture.detectChanges();
        // The start date conflicted with the due date, so it is shown and counts.
        expect(status).toEqual({ valid: true, empty: false, invalidItems: [] });
    });

    it('removes the date for running the tests again when the advanced mode shows it without a due date', () => {
        createTestComponent();
        setSimpleMode();
        component.dueDate.set(undefined);
        fixture.detectChanges();
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', undefined);
        fixture.detectChanges();
        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(false);
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toBeUndefined();
    });

    it('keeps the row of the date for running the tests again while the user replaces the date', () => {
        createTestComponent();
        setSimpleMode();
        component.buildAndTestStudentSubmissionsAfterDueDate.set(undefined);
        fixture.detectChanges();
        expect(itemLabels()).toContain('dateForRunningTestsAfterDueDate');
    });

    describe('when another editor changes the exercise', () => {
        const replaceExercise = (dueDate?: dayjs.Dayjs, runTestsDate?: dayjs.Dayjs) => {
            fixture.componentRef.setInput('exercise', { ...exercise, dueDate, buildAndTestStudentSubmissionsAfterDueDate: runTestsDate });
            fixture.componentRef.setInput('dueDate', dueDate);
            fixture.componentRef.setInput('buildAndTestStudentSubmissionsAfterDueDate', runTestsDate);
            fixture.detectChanges();
        };
        const newerDate = afterDueDate.add(1, 'day');

        it.each([true, false])('keeps a new due date with a new date for running the tests again (simple: %s)', (simple) => {
            createTestComponent();
            if (simple) {
                setSimpleMode();
            }
            component.dueDate.set(undefined);
            fixture.detectChanges();
            // setInput ignores the date that it already set before
            replaceExercise(nextDueDate.add(1, 'minute'), newerDate);
            expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toEqual(newerDate);
            expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(true);
        });

        it.each([true, false])('does not ask for a date for running the tests again that was removed (due date: %s)', (hasDueDate) => {
            createTestComponent();
            setSimpleMode();
            component.dueDate.set(hasDueDate ? nextDueDate : undefined);
            fixture.detectChanges();
            replaceExercise(component.dueDate(), undefined);
            component.dueDate.set(nextDueDate.add(1, 'hour'));
            fixture.detectChanges();
            expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toBeUndefined();
            expect(itemLabels()).not.toContain('dateForRunningTestsAfterDueDate');
        });
    });

    it('does not restore a date for running the tests again that was removed in the advanced mode', () => {
        createTestComponent();
        component.dueDate.set(undefined);
        fixture.detectChanges();
        setSimpleMode();
        component.dueDate.set(nextDueDate);
        fixture.detectChanges();

        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toBeUndefined();
    });

    it('shows the hidden dates in the simple mode when their order is wrong', () => {
        exercise.startDate = dayjs().add(20, 'days');
        createTestComponent();
        setSimpleMode();

        const rows: HTMLElement[] = Array.from(fixture.nativeElement.querySelectorAll('.timeline-item-row'));
        expect(rows).toHaveLength(5);
        expect(rows.some((row) => row.hidden)).toBe(false);
    });

    it.each(['import', 'import-from-file'])('clears the publication date only when importing: %s', (path) => {
        createTestComponent();
        expect(component.exampleSolutionPublicationDate()).toEqual(exampleSolutionPublicationDate);

        activatedRouteUrlSubject.next([{ path }] as UrlSegment[]);
        createTestComponent();
        expect(component.exampleSolutionPublicationDate()).toBeUndefined();
        expect(itemLabels()).not.toContain('exampleSolutionPublicationDate');
    });

    it('offers the publication date without a checkbox', () => {
        exercise.exampleSolutionPublicationDate = undefined;
        createTestComponent();

        expect(itemLabels()).toContain('exampleSolutionPublicationDate');
        expect(fixture.nativeElement.querySelector('#exampleSolutionPublicationDateEnabled')).toBeNull();
    });

    it('has no dates in exams, only the date for running the tests again if it is wanted', () => {
        exercise.buildAndTestStudentSubmissionsAfterDueDate = undefined;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();
        expect(component.timelineItems()).toEqual([]);
        expect(fixture.nativeElement.querySelector('jhi-timeline')).toBeNull();

        component.isDatePickerForRunningTestsAfterDueDateVisible.set(true);
        fixture.detectChanges();
        expect(itemLabels()).toEqual(['dateForRunningTestsAfterDueDate']);
    });

    it('is valid again in exams when the missing date for running the tests again is no longer wanted', () => {
        exercise.buildAndTestStudentSubmissionsAfterDueDate = undefined;
        createTestComponent();
        const statuses: TimelineStatus[] = [];
        component.timelineStatus.subscribe((status) => statuses.push(status));
        fixture.componentRef.setInput('isExamMode', true);
        component.isDatePickerForRunningTestsAfterDueDateVisible.set(true);
        fixture.detectChanges();
        expect(statuses.at(-1)?.valid).toBe(false);

        component.isDatePickerForRunningTestsAfterDueDateVisible.set(false);
        fixture.detectChanges();
        expect(statuses.at(-1)).toEqual({ valid: true, empty: false, invalidItems: [] });
    });

    it.each([
        [false, 'enableManualAssessment'],
        [true, 'enableManualAssessmentInExam'],
    ])('says when tutors assess: in exams %s', (isExamMode, key) => {
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', isExamMode);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('label[for="manualAssessmentEnabled"]').textContent).toContain(`artemisApp.programmingExercise.timeline.${key}`);
    });

    it('locks the dates of an exercise group, but not the date for running the tests again', () => {
        createTestComponent();
        fixture.componentRef.setInput('exercisePartOfExerciseGroup', true);
        fixture.detectChanges();

        const editableItems = component.timelineItems().filter((item) => !item.disabled);
        expect(component.timelineItems().length).toBeGreaterThan(1);
        expect(itemLabels(editableItems)).toEqual(['dateForRunningTestsAfterDueDate']);
    });

    it('should display enabling to run tests after due date toggle if in exam mode and no current mode record is available', () => {
        exercise.dueDate = undefined;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate')).not.toBeNull();
    });

    it('should display enabling to run tests after due date toggle if in exam mode and current mode record allows it', () => {
        exercise.dueDate = undefined;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', { runTestsAfterDueDate: true } as Record<
            ProgrammingExerciseInputField,
            boolean
        >);
        fixture.detectChanges();

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate')).not.toBeNull();
    });

    it('should display enabled enabling to run tests after due date toggle if due date is available and no current mode record is available', () => {
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate');

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(component.isEnablingToRunTestsAfterDueDateToggleEnabled()).toBe(true);
        expect(checkbox).not.toBeNull();
        expect(checkbox.disabled).toBe(false);
    });

    it('should display enabling to run tests after due date toggle if due date is available and current mode record allows it', () => {
        createTestComponent();
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', { runTestsAfterDueDate: true } as Record<
            ProgrammingExerciseInputField,
            boolean
        >);
        fixture.detectChanges();

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate')).not.toBeNull();
    });

    it('should display disabled enabling to run tests after due date toggle if not in exam mode and due date is unavailable', async () => {
        exercise.dueDate = undefined;
        createTestComponent();
        await fixture.whenStable();
        fixture.detectChanges();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate');

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(component.isEnablingToRunTestsAfterDueDateToggleEnabled()).toBe(false);
        expect(checkbox).not.toBeNull();
        expect(checkbox.disabled).toBe(true);
    });

    it('should hide running tests after due date picker and clear its date if enabling toggle becomes disabled', () => {
        exercise.buildAndTestStudentSubmissionsAfterDueDate = afterDueDate;
        createTestComponent();

        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(true);
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toEqual(afterDueDate);

        component.dueDate.set(undefined);
        fixture.detectChanges();

        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(component.isEnablingToRunTestsAfterDueDateToggleEnabled()).toBe(false);
        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(false);
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toBeUndefined();
    });

    it('should show and hide running tests after due date picker when toggling it', async () => {
        exercise.buildAndTestStudentSubmissionsAfterDueDate = undefined;
        createTestComponent();
        expect(component.isEnablingToRunTestsAfterDueDateToggleVisible()).toBe(true);
        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(false);
        expect(component.timelineItems().some((item) => item.labelStringKey === 'artemisApp.exercise.dateForRunningTestsAfterDueDate')).toBe(false);

        fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate').click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(true);
        expect(component.timelineItems().some((item) => item.labelStringKey === 'artemisApp.exercise.dateForRunningTestsAfterDueDate')).toBe(true);

        const enabledCheckbox = fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate');
        enabledCheckbox.checked = true;
        enabledCheckbox.click();
        fixture.detectChanges();

        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(false);
        expect(component.timelineItems().some((item) => item.labelStringKey === 'artemisApp.exercise.dateForRunningTestsAfterDueDate')).toBe(false);
    });

    it('should preview the run tests after due date in LocalCI mode', () => {
        vi.spyOn(profileService, 'isProfileActive').mockImplementation((profile) => profile === PROFILE_LOCALCI);
        exercise.buildAndTestStudentSubmissionsAfterDueDate = undefined;
        createTestComponent();

        const req = httpTestingController.expectOne('api/localci/programming-exercises/timeline/automatic-after-due-date-preview');
        expect(req.request.method).toBe('POST');
        expect(req.request.body.programmingExerciseId).toBe(42);
        expect(req.request.body.dueDate).toBeTruthy();

        req.flush(afterDueDate.toISOString());
        fixture.detectChanges();

        expect(component.buildAndTestStudentSubmissionsAfterDueDate()?.toISOString()).toBe(afterDueDate.toISOString());
        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#defineDateForRunningTestsAfterDueDate')).toBeNull();
    });

    it('should not preview a LocalCI import when the imported build plan has no after due date phase', () => {
        vi.spyOn(profileService, 'isProfileActive').mockImplementation((profile) => profile === PROFILE_LOCALCI);
        activatedRouteUrlSubject.next([{ path: 'import' }] as UrlSegment[]);
        exercise.buildConfig = {
            buildPlanConfiguration: JSON.stringify({
                phases: [{ name: 'test', script: 'echo test', condition: 'ALWAYS', forceRun: false, resultPaths: [] }],
            }),
        } as any;
        createTestComponent();

        httpTestingController.expectNone('api/localci/programming-exercises/timeline/automatic-after-due-date-preview');
        expect(component.buildAndTestStudentSubmissionsAfterDueDate()).toBeUndefined();
        expect(component.isDatePickerForRunningTestsAfterDueDateVisible()).toBe(false);
    });

    it('should display semi-automatic assessment toggle if in exam mode and no current mode record is available', () => {
        exercise.dueDate = undefined;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled')).not.toBeNull();
    });

    it('should display semi-automatic assessment toggle if in exam mode and current mode record allows assessment due date', () => {
        exercise.dueDate = undefined;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', { assessmentDueDate: true } as Record<
            ProgrammingExerciseInputField,
            boolean
        >);
        fixture.detectChanges();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled')).not.toBeNull();
    });

    it('should display semi-automatic assessment toggle if importing and no current mode record is available', () => {
        exercise.dueDate = undefined;
        activatedRouteUrlSubject.next([{ path: 'import' }] as UrlSegment[]);
        createTestComponent();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled')).not.toBeNull();
    });

    it('should display semi-automatic assessment toggle if importing and current mode record allows assessment due date', () => {
        exercise.dueDate = undefined;
        activatedRouteUrlSubject.next([{ path: 'import' }] as UrlSegment[]);
        createTestComponent();
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', { assessmentDueDate: true } as Record<
            ProgrammingExerciseInputField,
            boolean
        >);
        fixture.detectChanges();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled')).not.toBeNull();
    });

    it('should display enabled semi-automatic assessment toggle if due date is available and no current mode record is available', () => {
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled');

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(component.isSemiAutomaticAssessmentToggleEnabled()).toBe(true);
        expect(checkbox).not.toBeNull();
        expect(checkbox.disabled).toBe(false);
    });

    it('should display semi-automatic assessment toggle if due date is available and current mode record allows assessment due date', () => {
        createTestComponent();
        fixture.componentRef.setInput('isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord', { assessmentDueDate: true } as Record<
            ProgrammingExerciseInputField,
            boolean
        >);
        fixture.detectChanges();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled')).not.toBeNull();
    });

    it('should display disabled semi-automatic assessment toggle if not in exam mode, not importing, and due date is unavailable', () => {
        exercise.dueDate = undefined;
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled');

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(component.isSemiAutomaticAssessmentToggleEnabled()).toBe(false);
        expect(checkbox).not.toBeNull();
        expect(checkbox.disabled).toBe(true);
    });

    it('should show semi-automatic assessment due date picker if semi-automatic assessment is enabled for a course exercise', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        createTestComponent();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(component.isDatePickerForSemiAutomaticAssessmentDueDateVisible()).toBe(true);
        expect(component.timelineItems().some((item) => item.labelStringKey === 'artemisApp.exercise.assessmentDueDate')).toBe(true);
    });

    it('should not show semi-automatic assessment due date picker in exam mode', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();

        expect(component.isSemiAutomaticAssessmentToggleVisible()).toBe(true);
        expect(component.isDatePickerForSemiAutomaticAssessmentDueDateVisible()).toBe(false);
        expect(component.timelineItems().some((item) => item.labelStringKey === 'artemisApp.exercise.assessmentDueDate')).toBe(false);
    });

    it('should clear assessment due date if semi-automatic assessment due date picker becomes unavailable', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        exercise.assessmentDueDate = afterDueDate;
        createTestComponent();

        expect(component.isDatePickerForSemiAutomaticAssessmentDueDateVisible()).toBe(true);
        expect(component.assessmentDueDate()).toEqual(afterDueDate);

        fixture.componentRef.setInput('isExamMode', true);
        fixture.detectChanges();

        expect(component.isDatePickerForSemiAutomaticAssessmentDueDateVisible()).toBe(false);
        expect(component.assessmentDueDate()).toBeUndefined();
    });

    it.each([true, false])('keeps the assessment due date while there is no due date (simple mode: %s)', (simple) => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        exercise.assessmentDueDate = afterDueDate;
        createTestComponent();
        if (simple) {
            setSimpleMode();
        }

        component.dueDate.set(undefined);
        fixture.detectChanges();
        expect(itemLabels()).not.toContain('assessmentDueDate');
        expect(component.assessmentDueDate()).toEqual(afterDueDate);

        component.dueDate.set(nextDueDate);
        fixture.detectChanges();
        expect(itemLabels()).toContain('assessmentDueDate');
        expect(component.assessmentDueDate()).toEqual(afterDueDate);
    });

    it('shows the assessment due date of an import only with a due date, but keeps it and the option', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        exercise.assessmentDueDate = afterDueDate;
        activatedRouteUrlSubject.next([{ path: 'import' }] as UrlSegment[]);
        createTestComponent();
        expect(itemLabels()).toContain('assessmentDueDate');

        component.dueDate.set(undefined);
        fixture.detectChanges();
        expect(itemLabels()).not.toContain('assessmentDueDate');
        expect(component.assessmentDueDate()).toEqual(afterDueDate);
        expect(fixture.nativeElement.querySelector('#manualAssessmentEnabled').disabled).toBe(false);

        component.dueDate.set(nextDueDate);
        fixture.detectChanges();
        expect(itemLabels()).toContain('assessmentDueDate');
    });

    it('clears the assessment due date with automatic assessment', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        createTestComponent();
        component.assessmentDueDate.set(afterDueDate);
        component.assessmentType.set(AssessmentType.AUTOMATIC);
        fixture.detectChanges();

        expect(component.assessmentDueDate()).toBeUndefined();
    });

    it('is vertical, as in the dialog, unless the form asks for the grid', () => {
        createTestComponent();
        const timeline = fixture.debugElement.query(By.directive(TimelineComponent)).componentInstance as TimelineComponent;
        expect(timeline.layout()).toBe('vertical');

        fixture.componentRef.setInput('layout', 'grid');
        fixture.detectChanges();
        expect(timeline.layout()).toBe('grid');
    });

    it('should emit timeline status changes', () => {
        createTestComponent();
        const timelineStatusSpy = vi.fn();
        component.timelineStatus.subscribe(timelineStatusSpy);
        const timeline = fixture.debugElement.query(By.directive(TimelineComponent)).componentInstance as TimelineComponent;

        timeline.timelineStatusChange.emit({ valid: false, empty: true, invalidItems: [] });

        expect(timelineStatusSpy).toHaveBeenCalledWith({ valid: false, empty: true, invalidItems: [] });
    });

    it('should change assessment type from automatic to semi-automatic', () => {
        exercise.assessmentType = AssessmentType.AUTOMATIC;
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled');

        expect(component.assessmentType()).toBe(AssessmentType.AUTOMATIC);
        expect(checkbox.checked).toBe(false);

        checkbox.click();
        fixture.detectChanges();

        expect(component.assessmentType()).toBe(AssessmentType.SEMI_AUTOMATIC);
    });

    it('should change assessment type from semi-automatic to automatic', () => {
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        exercise.assessmentDueDate = afterDueDate;
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#manualAssessmentEnabled');

        expect(component.assessmentType()).toBe(AssessmentType.SEMI_AUTOMATIC);
        expect(checkbox.checked).toBe(true);

        checkbox.click();
        fixture.detectChanges();

        expect(component.assessmentType()).toBe(AssessmentType.AUTOMATIC);
        expect(component.assessmentDueDate()).toBeUndefined();
    });

    it('should enable release tests with example solution', () => {
        exercise.exampleSolutionPublicationDate = dayjs();
        exercise.releaseTestsWithExampleSolution = false;
        createTestComponent();

        const checkbox: HTMLInputElement = fixture.debugElement.nativeElement.querySelector('#releaseTestsWithExampleSolution');

        expect(component.releaseTestsWithExampleSolution()).toBe(false);
        expect(checkbox.checked).toBe(false);

        checkbox.click();
        fixture.detectChanges();

        expect(component.releaseTestsWithExampleSolution()).toBe(true);
    });

    it.each([true, false])('should enable checkbox to include tests in example solution', (examMode: boolean) => {
        if (!examMode) {
            exercise.course = new Course();
            exercise.course.complaintsEnabled = true;
        } else {
            exercise.exampleSolutionPublicationDate = undefined;
            exercise.exerciseGroup = { exam: { exampleSolutionPublicationDate } };
        }
        createTestComponent();
        fixture.componentRef.setInput('isExamMode', examMode);
        // The parent form derives this flag from the exercise or, for an exam exercise, from the exam.
        fixture.componentRef.setInput('exampleSolutionPublicationDateSet', true);
        fixture.detectChanges();

        expect(fixture.debugElement.nativeElement.querySelector('#releaseTestsWithExampleSolution').disabled).toBe(false);
    });

    it('should disable checkbox to include tests in example solution without example solution publication date', async () => {
        exercise.exampleSolutionPublicationDate = undefined;
        createTestComponent();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.debugElement.nativeElement.querySelector('#releaseTestsWithExampleSolution').disabled).toBe(true);
    });
});
