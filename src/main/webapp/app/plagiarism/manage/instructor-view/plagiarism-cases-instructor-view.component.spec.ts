import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { PlagiarismCasesInstructorViewComponent } from 'app/plagiarism/manage/instructor-view/plagiarism-cases-instructor-view.component';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { ActivatedRoute, ActivatedRouteSnapshot, RouterModule, convertToParamMap } from '@angular/router';
import { Observable, of } from 'rxjs';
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

    it('should quote CSV fields that contain the separator or quotes', async () => {
        const downloadSpy = vi.spyOn(DownloadUtil, 'downloadFile').mockImplementation(() => {});
        const caseWithSpecialCharacters = {
            id: 6,
            student: { id: 6, login: 'a;b' },
            exercise: { ...exercise2, title: 'Say "hi"' },
        } as PlagiarismCase;
        component.plagiarismCases.set([caseWithSpecialCharacters]);

        component.exportPlagiarismCases();

        const blob = downloadSpy.mock.calls[0][0] as Blob;
        const lines = (await blob.text()).split('\n');
        expect(lines[1]).toBe('"a;b";-;"Say ""hi""";No verdict yet;-;-');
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
});
