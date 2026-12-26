import { Location } from '@angular/common';
import { By } from '@angular/platform-browser';
import { HttpResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Navigation, ParamMap, Router, convertToParamMap, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MODULE_FEATURE_LECTURE, MODULE_FEATURE_LTI } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ExerciseTitle } from 'app/exercise/shared/entities/exercise/exercise-title.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { LectureForOverview } from 'app/lecture/shared/entities/lecture-for-overview.model';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { PreparationPdfSelection } from 'app/lecture/manage/pdf-upload-target-dialog/preparation-pdf-selection';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseMaterialImportDialogComponent } from '../course-material-import/course-material-import-dialog.component';
import { CourseMaterialImportResultDTO } from '../course-material-import/course-material-import.model';
import { PDF_UPLOAD_CONFIRMATION_STATE_KEY } from 'app/lecture/manage/lecture-update/pdf-upload-confirmation.model';
import { CoursePreparationComponent } from './course-preparation.component';

describe('Course preparation', () => {
    const user = signal({ id: 21 });
    const course: Course = {
        id: 6,
        title: 'Software Engineering',
        semester: 'WS25/26',
        isAtLeastInstructor: true,
        isAtLeastEditor: true,
        onboardingDone: true,
        hasTeachingMaterial: false,
    };
    const listExercises = vi.fn(() => of<ExerciseTitle[]>([]));
    const listLectures = vi.fn(() => of<LectureForOverview[]>([]));
    const exerciseDetail = vi.fn<(id: number) => ReturnType<ExerciseService['findForStaff']>>();
    const lectureDetail = vi.fn<(id: number) => ReturnType<LectureService['findWithDetails']>>();
    const featureActive = vi.fn((feature: string) => feature === MODULE_FEATURE_LECTURE || feature === MODULE_FEATURE_LTI);
    let fixture: ComponentFixture<CoursePreparationComponent>;
    let query: BehaviorSubject<ParamMap>;

    beforeEach(() => {
        localStorage.clear();
        vi.clearAllMocks();
        user.set({ id: 21 });
        listExercises.mockReturnValue(of([]));
        listLectures.mockReturnValue(of([]));
        featureActive.mockImplementation((feature) => feature === MODULE_FEATURE_LECTURE || feature === MODULE_FEATURE_LTI);
        TestBed.configureTestingModule({
            providers: [
                provideRouter([]),
                { provide: AccountService, useValue: { userIdentity: user } },
                { provide: ExerciseService, useValue: { getTitlesForCourseForStaff: listExercises, findForStaff: exerciseDetail } },
                { provide: LectureService, useValue: { findAllByCourseIdForOverview: listLectures, findWithDetails: lectureDetail } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useValue: { isModuleFeatureActive: featureActive } },
            ],
        });
    });

    async function render(current = course) {
        const route = TestBed.inject(ActivatedRoute);
        query = new BehaviorSubject(route.snapshot.queryParamMap);
        vi.spyOn(route, 'queryParamMap', 'get').mockReturnValue(query.asObservable());
        fixture = TestBed.createComponent(CoursePreparationComponent);
        fixture.componentRef.setInput('course', current);
        await fixture.whenStable();
    }

    /** The actions of the collapsed checklist are in the title bar of the page, which the test renders beside the component. */
    function element(testId: string): HTMLElement | null {
        const selector = '[data-testid="' + testId + '"]';
        const template = TestBed.inject(CourseTitleBarService).actionsTemplate();
        if (['preparation-reopen', 'import-course-material'].includes(testId) && template) {
            const view = template.createEmbeddedView({});
            view.detectChanges();
            return view.rootNodes.find((node): node is HTMLElement => node instanceof HTMLElement)?.querySelector<HTMLElement>(selector) ?? null;
        }
        return fixture.nativeElement.querySelector(selector);
    }

    const emptyResult: CourseMaterialImportResultDTO = {
        exercisesImported: 0,
        lecturesImported: 0,
        examsImported: 0,
        competenciesImported: 0,
        tutorialGroupsImported: 0,
        faqsImported: 0,
    };

    function beginImport() {
        const dialog: CourseMaterialImportDialogComponent = fixture.debugElement.query(By.directive(CourseMaterialImportDialogComponent)).componentInstance;
        vi.spyOn(dialog, 'open').mockImplementation(() => undefined);
        element('preparation-import')!.click();
        return dialog.importCompleted;
    }

    it('asks the page for the import into the course overview while it is collapsed', async () => {
        await render();
        expect(element('import-course-material')).toBeNull();
        element('preparation-dismiss')!.click();
        await fixture.whenStable();
        const requested = vi.fn();
        fixture.componentInstance.importRequested.subscribe(requested);
        element('import-course-material')!.click();
        expect(requested).toHaveBeenCalledOnce();
    });

    it('opens for a new colleague even after the old course-wide wizard was completed, and preserves dismissal only for this account and course', async () => {
        await render();
        expect(element('course-preparation')?.textContent).toContain('Software Engineering');
        expect(element('course-preparation')?.textContent).toContain('WS25/26');
        expect(element('preparation-create-exercise')).toBeTruthy();
        expect(element('preparation-import')).toBeTruthy();
        element('preparation-dismiss')!.click();
        await fixture.whenStable();
        expect(element('course-preparation')).toBeNull();
        TestBed.inject(LocalStorageService).clear(); // Logout retains the preference.
        fixture.destroy();
        await render();
        expect(element('preparation-reopen')).toBeTruthy();
        expect(listExercises).toHaveBeenCalledTimes(1);
        user.set({ id: 22 });
        await fixture.whenStable();
        expect(element('course-preparation')).toBeTruthy();
        user.set({ id: 21 });
        fixture.componentRef.setInput('course', { ...course, id: 7 });
        await fixture.whenStable();
        expect(element('course-preparation')).toBeTruthy();
    });

    it('honors an explicit preparation link and gates the PDF workflow by the lecture module', async () => {
        TestBed.inject(ActivatedRoute).snapshot.data = { openPreparation: true };
        TestBed.inject(LocalStorageService).store('coursePreparation.dismissed.21.6', true);
        featureActive.mockReturnValue(false);
        await render();
        expect(element('course-preparation')).toBeTruthy();
        expect(element('preparation-share-materials')).toBeNull();
        expect(listLectures).not.toHaveBeenCalled();
    });

    it('opens the actual PDF picker and sends files only as transient navigation information', async () => {
        await render();
        element('preparation-share-materials')!.click();
        await fixture.whenStable();
        expect(element('pdf-drop-zone')).toBeTruthy();
        const files = [new File(['pdf'], 'Week 1.pdf')];
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        fixture.componentInstance['openPdfTarget'](files);
        expect(navigate).toHaveBeenCalledWith(['/course-management', 6, 'lectures'], { info: new PreparationPdfSelection(6, files) });
    });

    it('shows the saved PDF by name with the later of its attachment and unit release dates, without treating the lecture meeting as a release', async () => {
        const unit = new AttachmentVideoUnit();
        unit.name = 'Unit';
        unit.releaseDate = dayjs().subtract(1, 'day');
        unit.attachment = { name: 'Course reader', releaseDate: dayjs().add(1, 'day') };
        listLectures.mockReturnValue(of([{ id: 55, title: 'First lecture' }]));
        lectureDetail.mockReturnValue(of({ id: 55, startDate: dayjs().add(10, 'days'), lectureUnits: [unit] } as Lecture));
        await render();
        const text = element('preparation-content')?.textContent;
        expect(text).toContain('Course reader');
        expect(text).toContain('artemisApp.course.preparation.scheduled');
        expect(fixture.componentInstance['item'].value()?.releaseDate).toEqual(unit.attachment.releaseDate);
        expect(element('preparation-access')?.querySelector('a')?.getAttribute('href')).toBe('/course-management/6/groups/students');
    });

    it('keeps the normal dashboard for established courses and reads only the selected item on reopening', async () => {
        listExercises.mockReturnValue(
            of([
                { id: 8, type: ExerciseType.TEXT },
                { id: 9, type: ExerciseType.TEXT },
            ]),
        );
        TestBed.inject(ActivatedRoute).snapshot.queryParams = { exercise: '9' };
        const exercise = new TextExercise(course, undefined);
        exercise.id = 9;
        exercise.title = 'Practice problems';
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: exercise })));
        await render({ ...course, hasTeachingMaterial: true });
        expect(element('preparation-reopen')).toBeTruthy();
        expect(listExercises).not.toHaveBeenCalled();
        expect(exerciseDetail).not.toHaveBeenCalled();
        element('preparation-reopen')!.click();
        await fixture.whenStable();
        expect(exerciseDetail).toHaveBeenCalledExactlyOnceWith(9);
        expect(element('preparation-content')?.textContent).toContain('Practice problems');
        expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.released');
    });

    it.each([
        [{ enrollmentEnabled: true }, 'selfOpen', '/course-management/6/onboarding/settings?step=1'],
        [{ enrollmentEnabled: true, enrollmentStartDate: dayjs().add(1, 'day') }, 'selfScheduled', '/course-management/6/onboarding/settings?step=1'],
        [{ enrollmentEnabled: true, enrollmentEndDate: dayjs().subtract(1, 'day') }, 'selfClosed', '/course-management/6/onboarding/settings?step=1'],
        [{ onlineCourse: true }, 'ltiUnconfigured', '/course-management/6/lti-configuration'],
        [
            {
                onlineCourse: true,
                onlineCourseConfiguration: {
                    ltiPlatformConfiguration: { registrationId: 'lms', clientId: 'client', authorizationUri: 'authorize', jwkSetUri: 'keys', tokenUri: 'token' },
                },
            },
            'lti',
            '/course-management/6/lti-configuration',
        ],
    ] as const)('shows the active access method for %o', async (settings, access, link) => {
        listExercises.mockReturnValue(of([{ id: 9, type: ExerciseType.TEXT }]));
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: new TextExercise(course, undefined) })));
        await render({ ...course, ...settings });
        expect(element('preparation-access')?.textContent).toContain('artemisApp.course.preparation.access.' + access);
        if (access === 'lti' || access === 'ltiUnconfigured') {
            expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.' + (access === 'lti' ? 'releasedLti' : 'releasedInArtemis'));
        }
        expect(element('preparation-access')?.querySelector('a')?.getAttribute('href')).toBe(link);
        expect(element('preparation-access')?.textContent?.includes('/courses/6/register')).toBe(access === 'selfOpen');
    });

    it.each([{ hasTeachingMaterial: true }, { numberOfStudents: 2 }, { endDate: dayjs().subtract(2, 'years') }, { courseArchivePath: 'archive' }])(
        'keeps populated or historical courses on the overview without a catalog read (%o)',
        async (settings) => {
            await render({ ...course, ...settings });
            expect(element('preparation-reopen')).toBeTruthy();
            expect(listExercises).not.toHaveBeenCalled();
            expect(listLectures).not.toHaveBeenCalled();
        },
    );

    it('uses the title projections with an older server and never opens a populated lecture automatically', async () => {
        listLectures.mockReturnValue(of([{ id: 21, title: 'Lecture with multiple units' }]));
        await render({ ...course, hasTeachingMaterial: undefined });
        expect(element('preparation-reopen')).toBeTruthy();
        expect(lectureDetail).not.toHaveBeenCalled();
    });

    it('keeps dismissal and reopening available on an explicit preparation link when browser storage refuses the operation', async () => {
        TestBed.inject(ActivatedRoute).snapshot.data = { openPreparation: true };
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        await render();
        const storage = TestBed.inject(LocalStorageService);
        vi.spyOn(storage, 'store').mockImplementation(() => {
            throw new Error('full');
        });
        vi.spyOn(storage, 'remove').mockImplementation(() => {
            throw new Error('denied');
        });
        element('preparation-dismiss')!.click();
        await fixture.whenStable();
        expect(navigate).not.toHaveBeenCalled();
        element('preparation-reopen')!.click();
        await fixture.whenStable();
        expect(element('course-preparation')).toBeTruthy();
    });

    it('replaces a stale exercise return with the genuinely new lecture even when older exercises remain', async () => {
        const route = TestBed.inject(ActivatedRoute);
        route.snapshot.queryParams = { exercise: 8 };
        route.snapshot.data = { openPreparation: true };
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        listExercises.mockReturnValue(of([{ id: 8, type: ExerciseType.TEXT }]));
        listLectures.mockReturnValue(of([{ id: 10, title: 'Existing lecture' }]));
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: new TextExercise(course, undefined) })));
        await render({ ...course, hasTeachingMaterial: true });
        const completed = beginImport();
        listLectures.mockReturnValue(of([{ id: 10 }, { id: 25 }]));
        lectureDetail.mockReturnValue(of({ id: 25, title: 'Imported lecture' }));
        completed.emit({ targetCourseId: 6, result: { ...emptyResult, lecturesImported: 1 } });
        await fixture.whenStable();
        expect(lectureDetail).toHaveBeenCalledExactlyOnceWith(25);
        expect(element('preparation-content')?.textContent).toContain('Imported lecture');
        expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.noUnits');
        expect(navigate).toHaveBeenCalledWith([], expect.objectContaining({ queryParams: { exercise: undefined, lecture: 25, unit: undefined }, replaceUrl: true }));
    });

    it('confirms every PDF and shows the chosen unit’s visibility, then clears the confirmation when an exercise is imported', async () => {
        const route = TestBed.inject(ActivatedRoute);
        route.snapshot.queryParams = { lecture: 12, unit: 4 };
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({
            [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: { lectureCreated: false, fileNames: ['Reader.pdf', 'Appendix.pdf'] },
        });
        const unit = new AttachmentVideoUnit();
        unit.id = 4;
        unit.attachment = { name: 'Reader', releaseDate: dayjs().add(1, 'week') };
        listLectures.mockReturnValue(of([{ id: 12 }]));
        lectureDetail.mockReturnValue(of({ id: 12, lectureUnits: [{ id: 20 }, unit] } as Lecture));
        await render();
        expect(element('preparation-content')?.textContent).toContain('Reader.pdf');
        expect(element('preparation-content')?.textContent).toContain('Appendix.pdf');
        expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.scheduled');
        const completed = beginImport();
        listExercises.mockReturnValue(of([{ id: 42, type: ExerciseType.FILE_UPLOAD }]));
        const exercise = new FileUploadExercise(course, undefined);
        exercise.title = 'Imported assignment';
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: exercise })));
        completed.emit({ targetCourseId: 6, result: { ...emptyResult, exercisesImported: 1 } });
        await fixture.whenStable();
        expect(element('preparation-content')?.textContent).not.toContain('Appendix.pdf');
        expect(element('preparation-content')?.querySelector('a')?.getAttribute('href')).toBe('/course-management/6/file-upload-exercises/42');
        expect(navigate).toHaveBeenCalledWith(
            ['/course-management', 6, 'onboarding'],
            expect.objectContaining({ queryParams: { exercise: 42, lecture: undefined, unit: undefined }, replaceUrl: true }),
        );
        const info = navigate.mock.lastCall![1]?.info;
        fixture.destroy();
        route.snapshot.data = { openPreparation: true };
        vi.spyOn(route.snapshot, 'queryParamMap', 'get').mockReturnValue(convertToParamMap({ exercise: 42 }));
        const router = TestBed.inject(Router);
        // The detail route can finish activating before its preparation child first renders.
        vi.spyOn(router, 'currentNavigation').mockReturnValue(null);
        const navigation = signal<Navigation | null>({ extras: { info } } as Navigation);
        Object.defineProperty(router, 'lastSuccessfulNavigation', { value: navigation, configurable: true });
        await render({ ...course, hasTeachingMaterial: true });
        expect(element('preparation-import-result')?.textContent).toContain('artemisApp.course.import.exercises (1)');
        expect(element('preparation-content')?.textContent).toContain('Imported assignment');
        expect(navigate).toHaveBeenCalledOnce();
        fixture.destroy();
        // A browser refresh loses navigation info but still activates the explicit guide and its saved item.
        navigation.set(null);
        await render({ ...course, hasTeachingMaterial: true });
        expect(element('preparation-content')?.textContent).toContain('Imported assignment');
        expect(element('preparation-import-result')).toBeNull();
    });

    it.each([
        { counts: { examsImported: 2, competenciesImported: 1, tutorialGroupsImported: 1, faqsImported: 1 }, paths: ['exams', 'competency-management', 'tutorial-groups', 'faqs'] },
        { counts: { exercisesImported: 1 }, paths: ['exercises'] },
        { counts: { errors: ['Unavailable'] }, paths: [] },
    ])('reports only copied categories and never an unrelated existing item when the result is $counts', async ({ counts, paths }) => {
        listExercises.mockReturnValue(of([{ id: 8, type: ExerciseType.TEXT }]));
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: new TextExercise(course, undefined) })));
        await render();
        const completed = beginImport();
        // Two concurrent additions cannot safely be attributed to an import reporting only one.
        listExercises.mockReturnValue(of([8, 9, 10].map((id) => ({ id, type: ExerciseType.TEXT }))));
        completed.emit({ targetCourseId: 6, result: { ...emptyResult, ...counts } });
        await fixture.whenStable();
        const result = element('preparation-import-result')!;
        expect(Array.from(result.querySelectorAll('a'), (link) => link.getAttribute('href'))).toEqual(paths.map((path) => '/course-management/6/' + path));
        if (!paths.length) expect(result.textContent).toContain('artemisApp.course.import.noneImported');
        expect(element('preparation-content')).toBeNull();
        expect(exerciseDetail).toHaveBeenCalledOnce();
    });

    it('ignores a completion from the previous course', async () => {
        await render();
        const completed = beginImport();
        fixture.componentRef.setInput('course', { ...course, id: 14 });
        await fixture.whenStable();
        completed.emit({ targetCourseId: 6, result: { ...emptyResult, examsImported: 1 } });
        await fixture.whenStable();
        expect(element('preparation-import-result')).toBeNull();
    });

    it('opens the detailed overview from the wizard and allows returning to preparation', async () => {
        TestBed.inject(ActivatedRoute).snapshot.data = { openPreparation: true };
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        await render();
        element('preparation-dismiss')!.click();
        await fixture.whenStable();
        expect(navigate).toHaveBeenCalledWith(['/course-management', 6], { replaceUrl: true });
        fixture.componentRef.setInput('fromWizard', true);
        await fixture.whenStable();
        expect(element('preparation-reopen')).toBeTruthy();
    });

    it('describes the effective release restrictions on the selected content', async () => {
        await render({ ...course, startDate: dayjs().add(1, 'week') });
        const component = fixture.componentInstance;
        component['item'].set({ link: [], hidden: true });
        expect(component['visibilityText']()).toBe('artemisApp.course.preparation.hidden');
        component['item'].set({ link: [] });
        expect(component['visibilityText']()).toBe('artemisApp.course.preparation.releasedInArtemis');
        fixture.componentRef.setInput('course', course);
        component['item'].set({ link: [], variant: true });
        expect(component['visibilityText']()).toBe('artemisApp.course.preparation.releasedVariant');
        fixture.componentRef.setInput('course', { ...course, onlineCourse: true });
        component['item'].set({ link: [] });
        expect(component['visibilityText']()).toBe('artemisApp.course.preparation.releasedInArtemis');
    });

    it('uses the URL selection on Back and Forward without reloading the course catalog', async () => {
        TestBed.inject(ActivatedRoute).snapshot.queryParams = { exercise: 8 };
        listExercises.mockReturnValue(of([8, 9].map((id) => ({ id, type: ExerciseType.TEXT }))));
        exerciseDetail.mockImplementation((id) => {
            const exercise = new TextExercise(course, undefined);
            exercise.title = 'Assignment ' + id;
            return of(new HttpResponse({ body: exercise }));
        });
        await render();
        for (const id of [9, 8, 9]) {
            query.next(convertToParamMap({ exercise: id }));
            await fixture.whenStable();
            expect(element('preparation-content')?.textContent).toContain('Assignment ' + id);
        }
        expect(listExercises).toHaveBeenCalledOnce();
        expect(listLectures).toHaveBeenCalledOnce();
    });

    it('updates both the PDF confirmation and the live release when history selects another unit in the same lecture', async () => {
        TestBed.inject(ActivatedRoute).snapshot.queryParams = { lecture: 10, unit: 11 };
        const released = new AttachmentVideoUnit();
        released.id = 11;
        released.attachment = { name: 'Published notes' };
        const scheduled = new AttachmentVideoUnit();
        scheduled.id = 12;
        scheduled.attachment = { name: 'Future notes', releaseDate: dayjs().add(1, 'week') };
        listLectures.mockReturnValue(of([{ id: 10 }]));
        lectureDetail.mockReturnValue(of({ id: 10, lectureUnits: [released, scheduled] }));
        const entryState = vi.spyOn(TestBed.inject(Location), 'getState');
        entryState.mockReturnValue({ [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: { fileNames: ['Notes.pdf', 'Appendix.pdf'] } });
        await render();
        expect(element('preparation-content')?.textContent).toContain('Appendix.pdf');
        entryState.mockReturnValue({});
        query.next(convertToParamMap({ lecture: 10, unit: 12 }));
        await fixture.whenStable();
        expect(element('preparation-content')?.textContent).toContain('Future notes');
        expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.scheduled');
        expect(element('preparation-content')?.textContent).not.toContain('Appendix.pdf');
        expect(listLectures).toHaveBeenCalledOnce();
    });

    it.each([{ exercise: 99 }, { lecture: 99 }, { lecture: 10, unit: 99 }])('reports a deleted explicit target %o without substituting unrelated material', async (params) => {
        TestBed.inject(ActivatedRoute).snapshot.queryParams = params;
        listExercises.mockReturnValue(of([{ id: 8, type: ExerciseType.TEXT }]));
        listLectures.mockReturnValue(of([{ id: 10 }]));
        lectureDetail.mockReturnValue(of({ id: 10, lectureUnits: [{ id: 22, name: 'Other material' }] } as Lecture));
        vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({ [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: { fileNames: ['Removed.pdf', 'Appendix.pdf'] } });
        await render();
        expect(element('preparation-content')).toBeNull();
        expect(element('course-preparation')?.textContent).toContain('artemisApp.course.preparation.itemUnavailable');
        expect(element('course-preparation')?.textContent).not.toContain('Removed.pdf');
        expect(exerciseDetail).not.toHaveBeenCalled();
    });

    it('reports an unavailable LTI connection without promising a learning-platform link', async () => {
        featureActive.mockReturnValue(false);
        listExercises.mockReturnValue(of([{ id: 8, type: ExerciseType.TEXT }]));
        exerciseDetail.mockReturnValue(of(new HttpResponse({ body: new TextExercise(course, undefined) })));
        await render({ ...course, onlineCourse: true });
        expect(element('preparation-content')?.textContent).toContain('artemisApp.course.preparation.releasedInArtemis');
        expect(element('preparation-access')?.textContent).toContain('artemisApp.course.preparation.access.ltiUnavailable');
    });

    it('shows the reported import after a catalog failure without attributing an old item to it', async () => {
        listExercises.mockReturnValueOnce(throwError(() => new Error('offline')));
        await render();
        const completed = beginImport();
        listLectures.mockReturnValue(of([{ id: 21, title: 'Existing lecture' }]));
        completed.emit({ targetCourseId: 6, result: { ...emptyResult, lecturesImported: 1 } });
        await fixture.whenStable();
        expect(element('preparation-import-result')?.textContent).toContain('artemisApp.course.import.lectures (1)');
        expect(element('preparation-content')).toBeNull();
    });

    it('recovers from a failed catalogue read when the instructor retries', async () => {
        listExercises.mockReturnValueOnce(throwError(() => new Error('offline')));
        await render();
        expect(element('course-preparation')?.textContent).toContain('artemisApp.course.preparation.loadError');
        expect(element('preparation-content')).toBeNull();
        element('preparation-retry')!.click();
        await fixture.whenStable();
        expect(element('preparation-retry')).toBeNull();
        expect(element('course-preparation')?.textContent).not.toContain('artemisApp.course.preparation.loadError');
        expect(element('preparation-create-exercise')).toBeTruthy();
    });
});
