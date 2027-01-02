import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, DeferBlockBehavior, DeferBlockState, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockComponent, MockPipe } from 'ng-mocks';
import { Course } from 'app/course/shared/entities/course.model';
import { Observable, Subject, of } from 'rxjs';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { StudentExamTimelineComponent } from 'app/exam/manage/student-exams/student-exam-timeline/student-exam-timeline.component';
import { ModelingExamSubmissionComponent } from 'app/exam/overview/exercises/modeling/modeling-exam-submission.component';
import { TextExamSubmissionComponent } from 'app/exam/overview/exercises/text/text-exam-submission.component';
import { QuizExamSubmissionComponent } from 'app/exam/overview/exercises/quiz/quiz-exam-submission.component';
import { FileUploadExamSubmissionComponent } from 'app/exam/overview/exercises/file-upload/file-upload-exam-submission.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExamNavigationBarComponent } from 'app/exam/manage/student-exams/student-exam-timeline/exam-navigation-bar/exam-navigation-bar.component';
import { MockTranslateValuesDirective } from 'test/helpers/mocks/directive/mock-translate-values.directive';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import dayjs from 'dayjs/esm';
import { FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { signal } from '@angular/core';
import { ExamSubmissionComponent } from 'app/exam/overview/exercises/exam-submission.component';
import { SubmissionVersionService } from 'app/exercise/submission-version/submission-version.service';
import { ProgrammingExerciseExamDiffComponent } from 'app/exam/manage/student-exams/student-exam-timeline/programming-exam-diff/programming-exercise-exam-diff.component';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { SubmissionVersion } from 'app/exam/shared/entities/submission-version.model';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import enExam from '../../../../../i18n/en/exam.json';
import deExam from '../../../../../i18n/de/exam.json';

describe('Student Exam Timeline Component', () => {
    let fixture: ComponentFixture<StudentExamTimelineComponent>;
    let component: StudentExamTimelineComponent;
    let submissionService: SubmissionService;
    let submissionVersionService: SubmissionVersionService;

    const courseValue = { id: 1 } as Course;
    const examValue = { course: courseValue, id: 2 } as Exam;
    const participation = { id: 1, exercise: { id: 1 } } as unknown as StudentParticipation;
    let programmingSubmission1 = {
        id: 1,
        submissionDate: dayjs('2023-02-07'),
        participation,
    } as unknown as ProgrammingSubmission;
    const programmingSubmission2 = {
        id: 2,
        submissionDate: dayjs('2023-03-07'),
        participation,
    } as unknown as ProgrammingSubmission;
    const programmingSubmission3 = {
        id: 3,
        submissionDate: dayjs('2023-04-07'),
        participation,
    } as unknown as ProgrammingSubmission;
    let fileUploadSubmission1 = {
        id: 5,
        submissionExerciseType: 'file-upload',
        submissionDate: dayjs('2023-05-07'),
        filePath: 'abc',
    } as unknown as FileUploadSubmission;

    let textSubmission = { id: 2, submissionDate: dayjs('2023-01-07'), text: 'abc' } as unknown as TextSubmission;
    const programmingExercise = {
        id: 1,
        type: 'programming',
        studentParticipations: [{ id: 1, submissions: [programmingSubmission1] }],
    } as ProgrammingExercise;
    const textExercise = {
        id: 2,
        type: 'text',
        studentParticipations: [{ id: 2, submissions: [textSubmission] }],
    } as TextExercise;
    const fileUploadExercise = {
        id: 3,
        type: 'file-upload',
        studentParticipations: [{ id: 3, submissions: [fileUploadSubmission1] }],
    } as FileUploadExercise;
    const studentExamValue = {
        exam: examValue,
        id: 3,
        exercises: [textExercise, programmingExercise, fileUploadExercise],
        user: { login: 'abc' },
    } as unknown as StudentExam;
    programmingSubmission1 = {
        ...programmingSubmission1,
        participation: { exercise: programmingExercise },
    } as unknown as ProgrammingSubmission;
    fileUploadSubmission1 = {
        ...fileUploadSubmission1,
        participation: { exercise: fileUploadExercise },
    } as unknown as FileUploadSubmission;
    textSubmission = { ...textSubmission, participation: { exercise: textExercise } } satisfies TextSubmission;
    const submissionVersion = {
        id: 1,
        createdDate: dayjs('2023-01-07'),
        content: 'abc',
        submission: textSubmission,
    } as unknown as SubmissionVersion;

    beforeEach(() => {
        return TestBed.configureTestingModule({
            imports: [StudentExamTimelineComponent, MockTranslateValuesDirective, MockPipe(ArtemisTranslatePipe)],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: { data: of({ studentExam: { studentExam: studentExamValue } }) },
                },
                SessionStorageService,
                LocalStorageService,
                ArtemisDatePipe,
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(StudentExamTimelineComponent, {
                set: {
                    imports: [
                        MockTranslateValuesDirective,
                        MockPipe(ArtemisTranslatePipe),
                        MockComponent(ProgrammingExerciseExamDiffComponent),
                        MockComponent(ModelingExamSubmissionComponent),
                        MockComponent(TextExamSubmissionComponent),
                        MockComponent(QuizExamSubmissionComponent),
                        MockComponent(FileUploadExamSubmissionComponent),
                        MockComponent(ExamNavigationBarComponent),
                    ],
                },
            })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(StudentExamTimelineComponent);
                component = fixture.componentInstance;
                submissionService = TestBed.inject(SubmissionService);
                submissionVersionService = TestBed.inject(SubmissionVersionService);
                fixture.detectChanges();
                vi.spyOn(component.examNavigationBarComponent(), 'changePage').mockImplementation(() => {});
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should fetch submission versions and submissions in retrieveSubmissionData', () => {
        const submissionServiceSpy = vi
            .spyOn(submissionService, 'findAllSubmissionsOfParticipation')
            .mockReturnValueOnce(of([programmingSubmission1]))
            .mockReturnValueOnce(of([fileUploadSubmission1]));
        const submissionVersionServiceSpy = vi
            .spyOn(submissionVersionService, 'findAllSubmissionVersionsOfSubmission')
            .mockReturnValueOnce(of([submissionVersion]) as unknown as Observable<SubmissionVersion[]>);
        component.studentExam.set(studentExamValue);
        component.retrieveSubmissionDataAndTimeStamps().subscribe((results) => {
            expect(results).toEqual([[submissionVersion], [programmingSubmission1], [fileUploadSubmission1]]);
        });
        expect(submissionServiceSpy).toHaveBeenCalledTimes(2);
        expect(submissionVersionServiceSpy).toHaveBeenCalledOnce();
        expect(submissionVersionServiceSpy).toHaveBeenCalledWith(2);
    });

    it('should fetch submission versions and submissions on init using retrieveSubmissionData', () => {
        const retrieveDataSpy = vi
            .spyOn(component, 'retrieveSubmissionDataAndTimeStamps')
            .mockReturnValue(of([[submissionVersion], [programmingSubmission1], [fileUploadSubmission1]]) as unknown as Observable<(SubmissionVersion[] | Submission[])[]>);
        component.ngOnInit();
        expect(retrieveDataSpy).toHaveBeenCalledOnce();
        expect(component.currentSubmission).toEqual(submissionVersion);
        expect(component.selectedTimestamp()).toEqual(dayjs('2023-01-07').valueOf());
        expect(component.submissionTimeStamps()).toEqual([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-05-07')]);
        expect(component.submissionVersions).toEqual([submissionVersion]);
        expect(component.fileUploadSubmissions).toEqual([fileUploadSubmission1]);
        expect(component.programmingSubmissions).toEqual([programmingSubmission1]);
    });

    it('should subscribe to changes in ViewAfterInit', () => {
        component.currentPageComponents = signal([]);
        component.ngAfterViewInit();
        expect(component.changesSubscription).toBeDefined();
    });

    it.each([
        { exercise: programmingExercise, submission: programmingSubmission1 },
        { exercise: fileUploadExercise, submission: fileUploadSubmission1 },
        { exercise: textExercise, submission: submissionVersion },
        { exercise: programmingExercise, submission: undefined },
        { exercise: textExercise, submission: undefined },
        { exercise: fileUploadExercise, submission: undefined },
    ])('should correctly set the values onPageChange', ({ exercise, submission }) => {
        // Create a mock model signal that supports update()
        const createMockSignal = <T>(initial: T) => ({
            value: initial,
            update: vi.fn(function (this: { value: T }, fn: (prev: T) => T) {
                this.value = fn(this.value);
                return this.value;
            }),
        });

        // Use spyOn to override activePageComponent and provide the necessary update() methods.
        vi.spyOn(component, 'activePageComponent', 'get').mockReturnValue({
            studentParticipation: createMockSignal({ submissions: [] }),
            exercise: createMockSignal({} as ProgrammingExercise),
            currentSubmission: createMockSignal({} as ProgrammingSubmission),
            previousSubmission: createMockSignal({}),
            submissions: createMockSignal([]),
            exerciseIdSubject: createMockSignal(new Subject<number>()),
            studentSubmission: { update: vi.fn() },
            onDeactivate() {},
            onActivate() {},
            updateViewFromSubmission() {},
            setSubmissionVersion() {},
        } as unknown as ExamSubmissionComponent);

        let expectedSubmission = submission;
        // Set the current timestamp needed to find the closest submission if no submission is set
        if (!submission) {
            component.selectedTimestamp.set(dayjs('2023-01-07').valueOf());
            if (exercise === programmingExercise) {
                expectedSubmission = programmingSubmission1;
                component.currentExercise = fileUploadExercise;
            }
            if (exercise === fileUploadExercise) {
                expectedSubmission = fileUploadSubmission1;
                component.currentExercise = programmingExercise;
            }
            if (exercise === textExercise) {
                expectedSubmission = submissionVersion;
                component.currentExercise = programmingExercise;
            }
        }
        component.submissionVersions = [submissionVersion];
        component.fileUploadSubmissions = [fileUploadSubmission1];
        component.programmingSubmissions = [programmingSubmission1];
        component.submissionTimeStamps.set([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-05-07')]);
        fixture.changeDetectorRef.detectChanges();

        component.onPageChange({
            exercise: exercise,
            submission: submission,
        });

        expect(component.currentSubmission).toEqual(expectedSubmission);
        expect(component.currentExercise).toEqual(exercise);
        // For text exercise, the submission version is used to set the timestamp.
        if (exercise === textExercise) {
            const submissionVersionObj = component.currentSubmission as SubmissionVersion;
            expect(component.selectedTimestamp()).toEqual(submissionVersionObj.createdDate.valueOf());
        } else if (exercise === programmingExercise) {
            const programmingSubmission = component.currentSubmission as ProgrammingSubmission;
            expect(component.selectedTimestamp()).toEqual(programmingSubmission.submissionDate?.valueOf());
        } else {
            expect(component.selectedTimestamp()).toEqual(fileUploadSubmission1.submissionDate?.valueOf());
        }
    });

    it.each([0, 1, 2])('should correctly set the values onInputChange', (index: number) => {
        component.submissionVersions = [submissionVersion];
        component.fileUploadSubmissions = [fileUploadSubmission1];
        component.programmingSubmissions = [programmingSubmission1];
        component.submissionTimeStamps.set([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-05-07')]);
        component.timestampIndex.set(index);

        //when
        component.onSliderInputChange();
        fixture.changeDetectorRef.detectChanges();
        //then
        if (dayjs(component.submissionTimeStamps()[component.timestampIndex()]).isSame(dayjs('2023-01-07'))) {
            expect(component.currentSubmission).toEqual(submissionVersion);
            expect(component.exerciseIndex()).toBe(0);
            expect(component.currentExercise).toEqual(textExercise);
        } else if (dayjs(component.submissionTimeStamps()[component.timestampIndex()]).isSame(dayjs('2023-02-07'))) {
            expect(component.currentSubmission).toEqual(programmingSubmission1);
            expect(component.exerciseIndex()).toBe(1);
            expect(component.currentExercise).toEqual(programmingExercise);
        } else {
            expect(component.currentSubmission).toEqual(fileUploadSubmission1);
            expect(component.exerciseIndex()).toBe(2);
            expect(component.currentExercise).toEqual(fileUploadExercise);
        }
        expect(component.selectedTimestamp()).toEqual(component.submissionTimeStamps()[component.timestampIndex()].valueOf());
    });
    it.each([programmingSubmission1, programmingSubmission2, programmingSubmission3])(
        'should correctly determine the previous submission',
        (currentSubmission: ProgrammingSubmission) => {
            component.programmingSubmissions = [programmingSubmission1, programmingSubmission2, programmingSubmission3];
            const exercise = { id: 1 } as ProgrammingExercise;
            const actualPreviousSubmission = component.findPreviousProgrammingSubmission(exercise, currentSubmission);
            if (currentSubmission.id === 1) {
                expect(actualPreviousSubmission).toBeUndefined();
            }
            if (currentSubmission.id === 2) {
                expect(actualPreviousSubmission).toEqual(programmingSubmission1);
            }
            if (currentSubmission.id === 3) {
                expect(actualPreviousSubmission).toEqual(programmingSubmission2);
            }
        },
    );

    describe('timeline slider', () => {
        function renderSlider(): HTMLInputElement {
            component.studentExam.set({ exercises: [] } as unknown as StudentExam);
            component.submissionTimeStamps.set([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-05-07')]);
            fixture.changeDetectorRef.detectChanges();
            const slider = fixture.nativeElement.querySelector('input[type="range"]') as HTMLInputElement;
            expect(slider).not.toBeNull();
            return slider;
        }

        it('spans one step per submission timestamp', () => {
            const slider = renderSlider();

            expect(slider.min).toBe('0');
            expect(slider.max).toBe('2');
            expect(slider.step).toBe('1');
        });

        it('follows the dragged value without navigating until the change is committed', () => {
            const inputChangeSpy = vi.spyOn(component, 'onSliderInputChange').mockImplementation(() => {});
            const slider = renderSlider();

            slider.value = '2';
            slider.dispatchEvent(new Event('input'));

            expect(component.timestampIndex()).toBe(2);
            expect(inputChangeSpy).not.toHaveBeenCalled();
        });

        it('navigates when the change is committed, by pointer release or by keyboard step', () => {
            const inputChangeSpy = vi.spyOn(component, 'onSliderInputChange').mockImplementation(() => {});
            const slider = renderSlider();

            slider.dispatchEvent(new Event('change'));

            expect(inputChangeSpy).toHaveBeenCalledOnce();
        });
    });

    // A native range input has no tick marks, so submissionTickPercentages drives custom tick markers for each submission.
    describe('submission tick markers', () => {
        it('computes an evenly-spaced percentage position for each submission timestamp', () => {
            component.submissionTimeStamps.set([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-03-07'), dayjs('2023-04-07'), dayjs('2023-05-07')]);

            expect(component.submissionTickPercentages()).toEqual([0, 25, 50, 75, 100]);
        });

        it('places the first tick at 0% and the last at 100%', () => {
            component.submissionTimeStamps.set([dayjs('2023-01-07'), dayjs('2023-02-07'), dayjs('2023-03-07')]);

            expect(component.submissionTickPercentages()).toEqual([0, 50, 100]);
        });

        it('renders no tick markers when there is at most one submission (no range to mark)', () => {
            component.submissionTimeStamps.set([dayjs('2023-01-07')]);
            expect(component.submissionTickPercentages()).toEqual([]);

            component.submissionTimeStamps.set([]);
            expect(component.submissionTickPercentages()).toEqual([]);
        });
    });
});

describe('Student Exam Timeline Component with a modeling exercise', () => {
    const classNode = (id: string) => ({
        id,
        type: 'class',
        width: 160,
        height: 100,
        position: { x: 0, y: 0 },
        measured: { width: 160, height: 100 },
        data: { name: id, methods: [], attributes: [] },
    });
    const modelWithClasses = (...ids: string[]) =>
        JSON.stringify({ version: '4.0.0', id: 'diagram', title: 'Diagram', type: UMLDiagramType.ClassDiagram, nodes: ids.map(classNode), edges: [], assessments: {} });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should show the model of the selected timestamp on the first view', async () => {
        const latestModel = modelWithClasses('First', 'Second', 'Third');
        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.id = 4;
        modelingExercise.studentParticipations = [{ id: 4, submissions: [{ id: 4, model: latestModel } as ModelingSubmission] } as StudentParticipation];
        const submission = { id: 4, participation: { exercise: modelingExercise } };
        const versions = [
            { id: 1, createdDate: dayjs('2023-01-07'), content: `Model: ${modelWithClasses('First')}; Explanation: first explanation`, submission },
            { id: 2, createdDate: dayjs('2023-01-08'), content: `Model: ${latestModel}; Explanation: latest explanation`, submission },
        ] as unknown as SubmissionVersion[];
        const loadedVersions = new Subject<SubmissionVersion[]>();

        await TestBed.configureTestingModule({
            imports: [StudentExamTimelineComponent],
            providers: [
                { provide: ActivatedRoute, useValue: { data: of({ studentExam: { studentExam: { id: 3, exercises: [modelingExercise] } } }) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
            deferBlockBehavior: DeferBlockBehavior.Manual,
        })
            .overrideComponent(ModelingExamSubmissionComponent, {
                remove: { imports: [ModelingEditorComponent] },
                add: { imports: [MockComponent(ModelingEditorComponent)] },
            })
            .compileComponents();
        vi.spyOn(TestBed.inject(SubmissionVersionService), 'findAllSubmissionVersionsOfSubmission').mockReturnValue(loadedVersions);
        const fixture = TestBed.createComponent(StudentExamTimelineComponent);
        fixture.detectChanges();
        loadedVersions.next(versions);
        loadedVersions.complete();
        fixture.detectChanges();

        const [modelingBlock] = await fixture.getDeferBlocks();
        await modelingBlock.render(DeferBlockState.Complete);
        await fixture.whenStable();

        const editor = fixture.debugElement.query(By.directive(ModelingEditorComponent)).componentInstance as ModelingEditorComponent;
        expect(fixture.componentInstance.selectedTimestamp()).toBe(dayjs('2023-01-07').valueOf());
        expect(editor.umlModel()?.nodes.map((node) => node.id)).toEqual(['First']);
        expect(editor.explanation()).toBe('first explanation');
    });
});

describe('Student Exam Timeline Component with an empty file upload', () => {
    const textExercise = { id: 2, type: 'text', studentParticipations: [{ id: 2, submissions: [{ id: 2 }] }] } as TextExercise;
    const fileUploadExercise = { id: 3, type: 'file-upload', studentParticipations: [{ id: 3, submissions: [{ id: 5 }] }] } as FileUploadExercise;
    const textVersions = [
        { id: 1, createdDate: '2023-01-07T10:00:00Z', content: 'first text', submission: { id: 2, participation: { id: 2, exercise: { id: 2, type: 'text' } } } },
        { id: 2, createdDate: '2023-01-07T10:20:00Z', content: 'last text', submission: { id: 2, participation: { id: 2, exercise: { id: 2, type: 'text' } } } },
    ];
    // the server leaves out the submission date and the file path if the student did not upload a file
    const emptyFileUpload = { id: 5, submissionExerciseType: 'file-upload', submitted: false, participation: { id: 3, exercise: { id: 3, type: 'file-upload' } } };

    let fixture: ComponentFixture<StudentExamTimelineComponent>;

    async function openTimeline(exercises: Exercise[]) {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { data: of({ studentExam: { studentExam: { id: 3, exercises } } }) } },
                { provide: AccountService, useClass: MockAccountService },
                provideTranslateService(),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        const translateService = TestBed.inject(TranslateService);
        translateService.setTranslation('en', enExam);
        translateService.setTranslation('de', deExam);
        translateService.use('en');
        fixture = TestBed.createComponent(StudentExamTimelineComponent);
        fixture.detectChanges();
        const httpMock = TestBed.inject(HttpTestingController);
        httpMock.match((request) => request.url.endsWith('submissions/2/versions')).forEach((request) => request.flush(textVersions));
        httpMock.expectOne((request) => request.url.endsWith('participations/3/submissions')).flush([emptyFileUpload]);
        await fixture.whenStable();
    }

    /** The exercise that is not hidden. */
    function shownExercise(): HTMLElement | null {
        return fixture.nativeElement.querySelector('div:not([hidden]) > :is(jhi-text-editor-exam, jhi-file-upload-submission-exam)');
    }

    it('should open the exercise and say that no file was uploaded', async () => {
        await openTimeline([textExercise, fileUploadExercise]);

        fixture.nativeElement.querySelector('jhi-exam-navigation-bar .navigation-item:last-child button').click();
        await fixture.whenStable();

        expect(shownExercise()?.tagName).toBe('JHI-FILE-UPLOAD-SUBMISSION-EXAM');
        expect(shownExercise()?.textContent).toContain('No file was uploaded.');
        TestBed.inject(TranslateService).use('de');
        await fixture.whenStable();
        expect(shownExercise()?.textContent).toContain('Es wurde keine Datei hochgeladen.');
    });

    it('should show the last submission at the end of the slider', async () => {
        await openTimeline([textExercise, fileUploadExercise]);
        const slider = fixture.nativeElement.querySelector('input[type="range"]') as HTMLInputElement;

        slider.value = slider.max;
        slider.dispatchEvent(new Event('input'));
        slider.dispatchEvent(new Event('change'));
        await fixture.whenStable();

        expect(fixture.nativeElement.querySelector('#exam-timeline-selected-timestamp').textContent).toContain(dayjs('2023-01-07T10:20:00Z').format('HH:mm:ss'));
        expect(shownExercise()?.querySelector('textarea')?.value).toBe('last text');
    });

    it('should open an exam that has no other exercise', async () => {
        await openTimeline([fileUploadExercise]);

        expect(shownExercise()?.tagName).toBe('JHI-FILE-UPLOAD-SUBMISSION-EXAM');
    });
});
