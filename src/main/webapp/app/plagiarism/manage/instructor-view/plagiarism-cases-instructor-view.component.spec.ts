import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { PlagiarismCasesInstructorViewComponent } from 'app/plagiarism/manage/instructor-view/plagiarism-cases-instructor-view.component';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { ActivatedRoute, ActivatedRouteSnapshot, RouterModule, convertToParamMap } from '@angular/router';
import { NEVER, Observable, of } from 'rxjs';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { PlagiarismCase } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { TranslateService } from '@ngx-translate/core';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import * as DownloadUtil from 'app/foundation/util/download.util';
import dayjs from 'dayjs/esm';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { MockComponent } from 'ng-mocks';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ProgressBarComponent } from 'app/exercise/dashboards/tutor-participation-graph/progress-bar/progress-bar.component';
import { PlagiarismCaseVerdictComponent } from 'app/plagiarism/shared/verdict/plagiarism-case-verdict.component';
import { Component, ElementRef, signal } from '@angular/core';
import { Location } from '@angular/common';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { AlertService } from 'app/foundation/service/alert.service';

@Component({ template: '' })
class DummyComponent {}

vi.mock('app/foundation/util/download.util', () => ({
    downloadFile: vi.fn(),
}));

describe('Plagiarism Cases Instructor View Component', () => {
    let component: PlagiarismCasesInstructorViewComponent;
    let fixture: ComponentFixture<PlagiarismCasesInstructorViewComponent>;
    let plagiarismCasesService: PlagiarismCasesService;

    let route: ActivatedRoute;

    const date = dayjs();

    const exercise1 = {
        id: 1,
        title: 'Test Exercise 1',
        type: ExerciseType.TEXT,
    } as TextExercise;
    const exercise2 = {
        id: 2,
        title: 'Test Exercise 2',
        type: ExerciseType.TEXT,
    } as TextExercise;

    const plagiarismCase1 = {
        id: 1,
        exercise: exercise1,

        student: { id: 1, login: 'Student 1' },
        verdict: PlagiarismVerdict.PLAGIARISM,
        verdictBy: {
            name: 'Test Instructor 1',
        },
        verdictDate: date,
        post: {
            id: 1,
        },
        plagiarismSubmissionCount: 1,
        hasStudentAnswer: true,
    } as PlagiarismCase;
    const plagiarismCase2 = {
        id: 2,
        student: { id: 2 },
        exercise: exercise1,
        verdict: PlagiarismVerdict.WARNING,
    } as PlagiarismCase;
    const plagiarismCase3 = {
        id: 3,
        student: { id: 3 },
        exercise: exercise2,
        verdict: PlagiarismVerdict.POINT_DEDUCTION,
        post: { id: 2 },
    } as PlagiarismCase;
    const plagiarismCase4 = {
        id: 4,
        student: { id: 4, login: 'Student 2' },
        exercise: exercise2,
    } as PlagiarismCase;
    const plagiarismCase5 = {
        id: 5,
        student: { id: 5, login: 'Student 2' },
        exercise: exercise2,
        verdict: PlagiarismVerdict.NO_PLAGIARISM,
        post: { id: 3 },
    } as PlagiarismCase;

    beforeEach(() => {
        route = { snapshot: { paramMap: convertToParamMap({ courseId: 1 }) } } as any as ActivatedRoute;

        TestBed.configureTestingModule({
            imports: [
                ArtemisDatePipe,
                RouterModule.forRoot([
                    {
                        path: 'course-management/:courseId/:exerciseType/:exerciseId/plagiarism',
                        component: DummyComponent,
                    },
                ]),
                FaIconComponent,
                PlagiarismCasesInstructorViewComponent,
                MockComponent(DocumentationButtonComponent),
                MockComponent(ProgressBarComponent),
                MockComponent(PlagiarismCaseVerdictComponent),
            ],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(PlagiarismCasesInstructorViewComponent);
        component = fixture.componentInstance;
        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
        vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForInstructor').mockReturnValue(
            of({ body: [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4] }) as Observable<HttpResponse<PlagiarismCase[]>>,
        );
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set plagiarism cases and exercises on initialization', async () => {
        component.ngOnInit();
        await Promise.resolve();
        expect(component.courseId()).toBe(1);
        expect(component.examId).toBe(0);
        expect(component.plagiarismCases()).toEqual([plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4]);
        expect(component.exercisesWithPlagiarismCases()).toEqual([exercise1, exercise2]);
        expect(component.groupedPlagiarismCases()).toEqual({
            1: [plagiarismCase1, plagiarismCase2],
            2: [plagiarismCase3, plagiarismCase4],
        });
    });

    it('should get plagiarism cases for course when exam id is not set', async () => {
        vi.spyOn(plagiarismCasesService, 'getExamPlagiarismCasesForInstructor');
        component.ngOnInit();
        await Promise.resolve();

        expect(component.courseId()).toBe(1);
        expect(component.examId).toBe(0);
        expect(plagiarismCasesService.getCoursePlagiarismCasesForInstructor).toHaveBeenCalledOnce();
        expect(plagiarismCasesService.getExamPlagiarismCasesForInstructor).not.toHaveBeenCalled();
    });

    it('should get plagiarism cases for exam when exam id is set', async () => {
        vi.spyOn(plagiarismCasesService, 'getExamPlagiarismCasesForInstructor');

        const newSnapshot = { paramMap: convertToParamMap({ courseId: 1, examId: 1 }) } as ActivatedRouteSnapshot;
        const activatedRoute: ActivatedRoute = TestBed.inject(ActivatedRoute);
        activatedRoute.snapshot = newSnapshot;

        component.ngOnInit();
        await Promise.resolve();

        expect(component.courseId()).toBe(1);
        expect(component.examId).toBe(1);
        expect(plagiarismCasesService.getCoursePlagiarismCasesForInstructor).not.toHaveBeenCalled();
        expect(plagiarismCasesService.getExamPlagiarismCasesForInstructor).toHaveBeenCalledOnce();
    });

    it('should calculate number of plagiarism cases', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4, plagiarismCase5];
        expect(component.numberOfCases(plagiarismCases)).toBe(5);
    });

    it('should calculate number of plagiarism cases with verdict', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4, plagiarismCase5];
        expect(component.numberOfCasesWithVerdict(plagiarismCases)).toBe(4);
    });

    it('should calculate percentage of plagiarism cases with verdict', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4, plagiarismCase5];
        expect(component.percentageOfCasesWithVerdict(plagiarismCases)).toBe(80);
    });

    it('should calculate number of plagiarism cases with post', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4, plagiarismCase5];
        expect(component.numberOfCasesWithPost(plagiarismCases)).toBe(3);
    });

    it('should calculate percentage of plagiarism cases with post', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4];
        expect(component.percentageOfCasesWithPost(plagiarismCases)).toBe(50);
    });

    it('should calculate number of plagiarism cases with student answer', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4, plagiarismCase5];
        expect(component.numberOfCasesWithStudentAnswer(plagiarismCases)).toBe(1);
    });

    it('should calculate percentage of plagiarism cases with student answer', () => {
        const plagiarismCases = [plagiarismCase1, plagiarismCase2, plagiarismCase3, plagiarismCase4];
        expect(component.percentageOfCasesWithStudentAnswer(plagiarismCases)).toBe(50);
    });

    it('should check if student has responded for a plagiarism case', () => {
        expect(component.hasStudentAnswer(plagiarismCase1)).toBe(true);
        expect(component.hasStudentAnswer(plagiarismCase2)).toBe(false);
        expect(component.hasStudentAnswer(plagiarismCase3)).toBe(false);
    });

    it('should export plagiarism cases as CSV', () => {
        const downloadSpy = vi.spyOn(DownloadUtil, 'downloadFile');
        component.plagiarismCases.set([plagiarismCase1, plagiarismCase4]);
        const expectedBlob = [
            'Student Login; Matr. Nr.; Exercise;Verdict; Verdict Date\n',
            `Student 1; -; Test Exercise 1; PLAGIARISM; ${date}; Test Instructor 1\n`,
            'Student 2; -; Test Exercise 2; No verdict yet; -; -\n',
        ];
        component.exportPlagiarismCases();
        expect(downloadSpy).toHaveBeenCalledOnce();
        expect(downloadSpy).toHaveBeenCalledWith(new Blob(expectedBlob, { type: 'text/csv' }), 'plagiarism-cases.csv');
    });

    it('should navigate to plagiarism detection page on click', async () => {
        const location = TestBed.inject(Location);
        const courseId = route.snapshot.paramMap.get('courseId');
        // exercise id = exercise1.id for first element of first group (0-0)
        const exerciseId = exercise1.id;

        fixture.detectChanges();
        const plagiarismDetectionLink = fixture.debugElement.nativeElement.querySelector('#plagiarism-detection-link-' + exercise1.id);
        expect(plagiarismDetectionLink).toBeTruthy();
        plagiarismDetectionLink.click();
        await fixture.whenStable();
        expect(location.path()).toBe(`/course-management/${courseId}/${exercise1.type}-exercises/${exerciseId}/plagiarism`);
    });

    it('should handle empty plagiarism cases list', () => {
        const emptyPlagiarismCases: PlagiarismCase[] = [];
        expect(component.numberOfCases(emptyPlagiarismCases)).toBe(0);
        expect(component.numberOfCasesWithVerdict(emptyPlagiarismCases)).toBe(0);
        expect(component.percentageOfCasesWithVerdict(emptyPlagiarismCases)).toBe(0);
        expect(component.numberOfCasesWithPost(emptyPlagiarismCases)).toBe(0);
        expect(component.percentageOfCasesWithPost(emptyPlagiarismCases)).toBe(0);
        expect(component.numberOfCasesWithStudentAnswer(emptyPlagiarismCases)).toBe(0);
        expect(component.percentageOfCasesWithStudentAnswer(emptyPlagiarismCases)).toBe(0);
    });

    it('should find the rendered card of an exercise to scroll to', () => {
        component.ngOnInit();
        fixture.detectChanges();

        const card = fixture.nativeElement.querySelector('#exercise-with-plagiarism-case-2') as HTMLElement;
        expect(card).not.toBeNull();
        expect(fixture.nativeElement.querySelectorAll('[data-testid^="exercise-with-plagiarism-case-"]')).toHaveLength(2);
        card.scrollIntoView = vi.fn();

        component.scrollToExerciseAfterViewInit(2);

        expect(card.scrollIntoView).toHaveBeenCalledOnce();
    });

    it('should scroll to the correct exercise element when scrollToExercise is called', () => {
        const nativeElement1 = { id: 'exercise-with-plagiarism-case-1', scrollIntoView: vi.fn() };
        const nativeElement2 = { id: 'exercise-with-plagiarism-case-2', scrollIntoView: vi.fn() };

        const elementRef1 = new ElementRef(nativeElement1);
        const elementRef2 = new ElementRef(nativeElement2);

        component.exerciseWithPlagCasesElements = signal([elementRef1, elementRef2]);

        component.scrollToExerciseAfterViewInit(1);

        expect(nativeElement1.scrollIntoView).toHaveBeenCalledWith({
            behavior: 'smooth',
            block: 'start',
            inline: 'nearest',
        });
        expect(nativeElement2.scrollIntoView).not.toHaveBeenCalled();
    });

    describe('CSV export, grouping and scrolling', () => {
        const exportedCsv = async () => {
            const [blob, fileName] = vi.mocked(DownloadUtil.downloadFile).mock.calls[0];
            expect(fileName).toBe('plagiarism-cases.csv');
            expect((blob as Blob).type).toBe('text/csv');
            return (blob as Blob).text();
        };

        beforeEach(() => {
            vi.mocked(DownloadUtil.downloadFile).mockReset();
        });

        it('should export one row per case with the verdict details or placeholders', async () => {
            component.plagiarismCases.set([
                { ...plagiarismCase1, student: { id: 1, login: 'Student 1', visibleRegistrationNumber: '0815' } } as PlagiarismCase,
                plagiarismCase4,
                { id: 6, verdict: PlagiarismVerdict.WARNING } as PlagiarismCase,
            ]);

            component.exportPlagiarismCases();

            expect(await exportedCsv()).toBe(
                'Student Login;Matr. Nr.;Exercise;Verdict;Verdict Date;Verdict By\n' +
                    `Student 1;0815;Test Exercise 1;PLAGIARISM;${String(date)};Test Instructor 1\n` +
                    'Student 2;-;Test Exercise 2;No verdict yet;-;-\n' +
                    '-;-;-;WARNING;-;-\n',
            );
        });

        it('should export only the header before any case is loaded', async () => {
            component.exportPlagiarismCases();

            expect(await exportedCsv()).toBe('Student Login;Matr. Nr.;Exercise;Verdict;Verdict Date;Verdict By\n');
        });

        it('should show an error when the export fails', () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            vi.mocked(DownloadUtil.downloadFile).mockImplementationOnce(() => {
                throw new Error('download failed');
            });

            component.exportPlagiarismCases();

            expect(errorSpy).toHaveBeenCalledWith('artemisApp.plagiarism.plagiarismCases.export.error');
        });

        it('should skip cases without an exercise when grouping', () => {
            const caseWithoutExercise = { id: 8, student: { id: 8 } } as PlagiarismCase;
            vi.spyOn(plagiarismCasesService, 'getCoursePlagiarismCasesForInstructor').mockReturnValue(
                of({ body: [caseWithoutExercise, plagiarismCase3] }) as Observable<HttpResponse<PlagiarismCase[]>>,
            );

            component.ngOnInit();

            expect(component.plagiarismCases()).toEqual([caseWithoutExercise, plagiarismCase3]);
            expect(component.exercisesWithPlagiarismCases()).toEqual([exercise2]);
            expect(component.groupedPlagiarismCases()).toEqual({ 2: [plagiarismCase3] });
        });

        it('should load the exam cases of the exam in the route', () => {
            route.snapshot = { paramMap: convertToParamMap({ courseId: 3, examId: 4 }) } as ActivatedRouteSnapshot;
            const examSpy = vi.spyOn(plagiarismCasesService, 'getExamPlagiarismCasesForInstructor').mockReturnValue(NEVER);

            component.ngOnInit();

            expect(examSpy).toHaveBeenCalledWith(3, 4);
        });

        it('should load the course cases of the course in the route', () => {
            component.ngOnInit();

            expect(plagiarismCasesService.getCoursePlagiarismCasesForInstructor).toHaveBeenCalledWith(1);
        });

        it('should not scroll when no rendered exercise matches', () => {
            const nativeElement = { id: 'exercise-with-plagiarism-case-1', scrollIntoView: vi.fn() };
            component.exerciseWithPlagCasesElements = signal([new ElementRef(nativeElement)]);

            component.scrollToExerciseAfterViewInit(3);

            expect(nativeElement.scrollIntoView).not.toHaveBeenCalled();
        });

        it('should scroll to the exercise named in the query parameters once it is rendered', () => {
            route.snapshot = { paramMap: convertToParamMap({ courseId: 1 }), queryParamMap: convertToParamMap({ exerciseId: '2' }) } as ActivatedRouteSnapshot;
            const scrollSpy = vi.fn();
            const originalScrollIntoView = Element.prototype.scrollIntoView;
            Element.prototype.scrollIntoView = scrollSpy;

            try {
                fixture.detectChanges();
            } finally {
                Element.prototype.scrollIntoView = originalScrollIntoView;
            }

            expect(scrollSpy).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start', inline: 'nearest' });
            expect(scrollSpy.mock.contexts[0]).toBe(fixture.nativeElement.querySelector('#exercise-with-plagiarism-case-2'));
        });
    });
});
