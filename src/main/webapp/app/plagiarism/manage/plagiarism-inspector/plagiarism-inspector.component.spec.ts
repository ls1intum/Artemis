import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { Subject, of, throwError } from 'rxjs';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { downloadFile, downloadZipFileFromResponse } from 'app/foundation/util/download.util';
import { Range } from 'app/foundation/util/utils';
import { PlagiarismStatus } from 'app/plagiarism/shared/entities/PlagiarismStatus';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { PlagiarismResultDTO } from 'app/plagiarism/shared/entities/PlagiarismResultDTO';
import { downloadCsv } from 'app/foundation/util/csv-download.util';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { PlagiarismInspectorComponent } from 'app/plagiarism/manage/plagiarism-inspector/plagiarism-inspector.component';
import { PlagiarismInspectorService } from 'app/plagiarism/manage/plagiarism-inspector/plagiarism-inspector.service';
import { PlagiarismResult } from 'app/plagiarism/shared/entities/PlagiarismResult';
import { PlagiarismOptions } from 'app/plagiarism/shared/entities/PlagiarismOptions';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';

vi.mock('app/foundation/util/download.util', () => ({
    downloadFile: vi.fn(),
    downloadZipFileFromResponse: vi.fn(),
}));

vi.mock('app/foundation/util/csv-download.util', () => {
    return {
        downloadCsv: vi.fn(),
    };
});

describe('Plagiarism Inspector Component', () => {
    let comp: PlagiarismInspectorComponent;
    let fixture: ComponentFixture<PlagiarismInspectorComponent>;
    let programmingExerciseService: ProgrammingExerciseService;
    let textExerciseService: TextExerciseService;
    let inspectorService: PlagiarismInspectorService;
    let plagiarismCasesService: PlagiarismCasesService;

    const modelingExercise = { id: 123, type: ExerciseType.MODELING } as ModelingExercise;
    const textExercise = { id: 234, type: ExerciseType.TEXT } as TextExercise;
    const programmingExercise = { id: 345, type: ExerciseType.PROGRAMMING } as ProgrammingExercise;
    const activatedRoute = {
        data: of({ exercise: modelingExercise }),
    };
    const comparisons = [
        {
            id: 1,
            submissionA: { studentLogin: 'student1A' },
            submissionB: { studentLogin: 'student1B' },
            similarity: 0.5,
            status: PlagiarismStatus.NONE,
        },
        {
            id: 2,
            submissionA: { studentLogin: 'student2A' },
            submissionB: { studentLogin: 'student2B' },
            similarity: 0.8,
            status: PlagiarismStatus.NONE,
        },
        {
            id: 3,
            submissionA: { studentLogin: 'student3A' },
            submissionB: { studentLogin: 'student3B' },
            similarity: 0.7,
            status: PlagiarismStatus.NONE,
        },
    ];

    const textPlagiarismResult = {
        id: 123,
        comparisons,
    } as PlagiarismResult;
    const textPlagiarismResultDTO = {
        plagiarismResult: textPlagiarismResult,
        plagiarismResultStats: {},
    } as PlagiarismResultDTO;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: activatedRoute },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
            ],
        });

        fixture = TestBed.createComponent(PlagiarismInspectorComponent);
        comp = fixture.componentInstance;
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        textExerciseService = TestBed.inject(TextExerciseService);
        inspectorService = TestBed.inject(PlagiarismInspectorService);
        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should return the correct topic url', () => {
        const exerciseTypes = [ExerciseType.PROGRAMMING, ExerciseType.TEXT];
        exerciseTypes.forEach((exerciseType) => {
            comp.exercise.set({ id: 1, type: exerciseType } as Exercise);
            expect(comp.getPlagarismDetectionTopic()).toBe(`/topic/${exerciseType}-exercises/1/plagiarism-check`);
        });
    });

    it('should get the minimumSize tooltip for programming', () => {
        comp.exercise.set({ type: ExerciseType.PROGRAMMING } as Exercise);

        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumTokenCountTooltipProgrammingExercise');
    });

    it('should get the minimumSize tootip for text', () => {
        comp.exercise.set({ type: ExerciseType.TEXT } as Exercise);

        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumSizeTooltipTextExercise');
    });

    it('should get the minimumSize label for programming', () => {
        comp.exercise.set({ type: ExerciseType.PROGRAMMING } as Exercise);
        expect(comp.getMinimumSizeLabel()).toBe('artemisApp.plagiarism.minimumTokenCount');
    });

    it('should get the minimumSize label for text', () => {
        comp.exercise.set({ type: ExerciseType.TEXT } as Exercise);
        expect(comp.getMinimumSizeLabel()).toBe('artemisApp.plagiarism.minimumSize');
    });

    it('should fetch the plagiarism detection results for programming exercises', () => {
        comp.exercise.set(programmingExercise);
        vi.spyOn(programmingExerciseService, 'checkPlagiarism').mockReturnValue(of(textPlagiarismResultDTO));

        comp.checkPlagiarism();

        expect(programmingExerciseService.checkPlagiarism).toHaveBeenCalledOnce();
    });

    it('should fetch the plagiarism detection results for text exercises', () => {
        comp.exercise.set(textExercise);
        vi.spyOn(textExerciseService, 'checkPlagiarism').mockReturnValue(of(textPlagiarismResultDTO));

        comp.checkPlagiarism();

        expect(textExerciseService.checkPlagiarism).toHaveBeenCalledOnce();
    });

    it.each([
        { similarityThreshold: 150, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: false, minimumSize: 0 },
        { similarityThreshold: -10, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: false, minimumSize: 0 },
        { similarityThreshold: 12.5, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: false, minimumSize: 0 },
        { similarityThreshold: null as unknown as number, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: false, minimumSize: 0 },
        { similarityThreshold: 50, enableMinimumScore: true, minimumScore: 101, enableMinimumSize: false, minimumSize: 0 },
        { similarityThreshold: 50, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: true, minimumSize: -1 },
        { similarityThreshold: 50, enableMinimumScore: false, minimumScore: 0, enableMinimumSize: true, minimumSize: 2147483648 },
    ])('should not start the detection with invalid options %o', (options) => {
        comp.exercise.set(textExercise);
        comp.similarityThreshold.set(options.similarityThreshold);
        comp.enableMinimumScore.set(options.enableMinimumScore);
        comp.minimumScore.set(options.minimumScore);
        comp.enableMinimumSize.set(options.enableMinimumSize);
        comp.minimumSize.set(options.minimumSize);
        const checkSpy = vi.spyOn(textExerciseService, 'checkPlagiarism');

        comp.checkPlagiarism();

        expect(comp.areOptionsValid()).toBe(false);
        expect(checkSpy).not.toHaveBeenCalled();
    });

    it('should ignore invalid values of disabled options', () => {
        comp.similarityThreshold.set(50);
        comp.enableMinimumScore.set(false);
        comp.minimumScore.set(500);
        comp.enableMinimumSize.set(false);
        comp.minimumSize.set(-5);

        expect(comp.areOptionsValid()).toBe(true);
    });

    it('should mark only the invalid option', () => {
        comp.similarityThreshold.set(50);
        comp.enableMinimumScore.set(true);
        comp.minimumScore.set(101);
        comp.enableMinimumSize.set(true);
        comp.minimumSize.set(2147483647);

        expect(comp.isSimilarityThresholdValid()).toBe(true);
        expect(comp.isMinimumScoreValid()).toBe(false);
        expect(comp.isMinimumSizeValid()).toBe(true);
        expect(comp.areOptionsValid()).toBe(false);

        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('#plagiarism-minimum-score').getAttribute('aria-invalid')).toBe('true');
        expect(fixture.nativeElement.querySelector('#plagiarism-similarity-threshold').getAttribute('aria-invalid')).not.toBe('true');
    });

    it('should allow minimum sizes beyond 100 in the input', () => {
        fixture.detectChanges();
        const minimumSizeInput: HTMLInputElement = fixture.nativeElement.querySelector('#plagiarism-minimum-size');

        expect(Number(minimumSizeInput.max)).toBe(2147483647);
    });

    it('should select a comparison at the given index', () => {
        comp.selectedComparisonId.set(0);
        comp.selectComparisonWithID(1);

        expect(comp.selectedComparisonId()).toBe(1);
    });

    it('should download the plagiarism detection results as JSON', () => {
        comp.exercise.set(textExercise);
        comp.plagiarismResult.set(textPlagiarismResult);
        comp.downloadPlagiarismResultsJson();

        expect(downloadFile).toHaveBeenCalledOnce();
    });

    it('should download the plagiarism detection results as CSV', () => {
        comp.exercise.set(textExercise);
        comp.plagiarismResult.set(textPlagiarismResult);
        comp.downloadPlagiarismResultsCsv();

        expect(downloadCsv).toHaveBeenCalledOnce();
    });

    it('should get the latest plagiarism result for programming exercise', async () => {
        comp.exercise.set(programmingExercise);

        vi.spyOn(programmingExerciseService, 'getLatestPlagiarismResult').mockReturnValue(of(textPlagiarismResultDTO));
        vi.spyOn(comp, 'handlePlagiarismResult');

        comp.getLatestPlagiarismResult();
        expect(comp.detectionInProgress()).toBe(false);

        await fixture.whenStable();

        expect(programmingExerciseService.getLatestPlagiarismResult).toHaveBeenCalledWith(programmingExercise.id);
        expect(comp.handlePlagiarismResult).toHaveBeenCalledWith(textPlagiarismResultDTO);
    });

    it('should get the latest plagiarism result for text exercise', async () => {
        comp.exercise.set(textExercise);

        vi.spyOn(textExerciseService, 'getLatestPlagiarismResult').mockReturnValue(of(textPlagiarismResultDTO));
        vi.spyOn(comp, 'handlePlagiarismResult');

        comp.getLatestPlagiarismResult();
        expect(comp.detectionInProgress()).toBe(false);

        await fixture.whenStable();

        expect(textExerciseService.getLatestPlagiarismResult).toHaveBeenCalledWith(textExercise.id);
        expect(comp.handlePlagiarismResult).toHaveBeenCalledWith(textPlagiarismResultDTO);
    });

    it('should be programming exercise', () => {
        comp.exercise.set({ type: ExerciseType.PROGRAMMING } as ProgrammingExercise);

        expect(comp.isProgrammingExercise()).toBe(true);
    });

    it('should not be programming exercise', () => {
        comp.exercise.set({ type: ExerciseType.TEXT } as TextExercise);

        expect(comp.isProgrammingExercise()).toBe(false);
    });

    it('should trigger similarity distribution', () => {
        const getLatestPlagiarismResultStub = vi.spyOn(comp, 'getLatestPlagiarismResult').mockImplementation(() => {});
        const resetFilterStub = vi.spyOn(comp, 'resetFilter').mockImplementation(() => {});

        comp.showSimilarityDistribution(true);

        expect(resetFilterStub).toHaveBeenCalledOnce();
        expect(getLatestPlagiarismResultStub).toHaveBeenCalledOnce();
        expect(comp.showRunDetails()).toBe(true);
    });

    describe('test chart interactivity', () => {
        it('should apply filter and reset it', () => {
            const filterComparisonsMock = vi.spyOn(inspectorService, 'filterComparisons').mockReturnValue([]);
            const range = new Range(20, 30);
            comp.plagiarismResult.set(textPlagiarismResult);

            comp.filterByChart(range);

            expect(filterComparisonsMock).toHaveBeenCalledOnce();
            expect(filterComparisonsMock).toHaveBeenCalledWith(range, comparisons);
            expect(comp.visibleComparisons()).toEqual([]);
            expect(comp.sidebarOffset()).toBe(0);
            expect(comp.chartFilterApplied()).toBe(true);

            comp.resetFilter();

            expect(comp.visibleComparisons()).toEqual(comparisons);
            expect(comp.sidebarOffset()).toBe(0);
            expect(comp.chartFilterApplied()).toBe(false);
        });

        it('should return the selected comparison', () => {
            comp.selectedComparisonId.set(2);
            comp.visibleComparisons.set(comparisons as PlagiarismComparison[]);
            const expected = {
                id: 2,
                submissionA: { studentLogin: 'student2A' },
                submissionB: { studentLogin: 'student2B' },
                similarity: 0.8,
                status: PlagiarismStatus.NONE,
            };

            const selected = comp.getSelectedComparison();

            expect(selected).toEqual(expected);
        });
    });

    it('should clean up plagiarism', async () => {
        const cleanUpPlagiarismSpy = vi.spyOn(plagiarismCasesService, 'cleanUpPlagiarism').mockReturnValue(of(undefined));
        const getLatestPlagiarismResultSpy = vi.spyOn(comp, 'getLatestPlagiarismResult');
        comp.exercise.set(textExercise);
        comp.plagiarismResult.set(textPlagiarismResult);

        comp.cleanUpPlagiarism();

        await Promise.resolve();

        expect(cleanUpPlagiarismSpy).toHaveBeenCalledWith(textExercise.id, textPlagiarismResult.id, false);
        expect(getLatestPlagiarismResultSpy).toHaveBeenCalledOnce();
        expect(comp.deleteAllPlagiarismComparisons()).toBe(false);
    });

    it('should clean up plagiarism and delete all plagiarism comparisons', async () => {
        const cleanUpPlagiarismSpy = vi.spyOn(plagiarismCasesService, 'cleanUpPlagiarism').mockReturnValue(of(undefined));
        comp.exercise.set(textExercise);
        comp.plagiarismResult.set(textPlagiarismResult);
        comp.deleteAllPlagiarismComparisons.set(true);

        comp.cleanUpPlagiarism();

        await Promise.resolve();

        expect(cleanUpPlagiarismSpy).toHaveBeenCalledWith(textExercise.id, textPlagiarismResult.id, true);
        expect(comp.deleteAllPlagiarismComparisons()).toBe(false);
        expect(comp.plagiarismResult()).toBeUndefined();
    });

    it('should open the clean-up confirmation dialog', () => {
        expect(comp.cleanUpModalVisible()).toBe(false);

        comp.openCleanUpModal();

        expect(comp.cleanUpModalVisible()).toBe(true);
    });

    it('should call cleanUpPlagiarism when confirming the clean-up dialog', () => {
        const cleanUpPlagiarismSpy = vi.spyOn(comp, 'cleanUpPlagiarism').mockImplementation(() => {});
        comp.exercise.set(textExercise);
        comp.plagiarismResult.set(textPlagiarismResult);
        comp.cleanUpModalVisible.set(true);

        comp.confirmCleanUp();

        expect(comp.cleanUpModalVisible()).toBe(false);
        expect(cleanUpPlagiarismSpy).toHaveBeenCalledOnce();
    });

    it('should handle plagiarism check state change when completed', () => {
        comp.exercise.set(textExercise);
        const getLatestPlagiarismResultSpy = vi.spyOn(comp, 'getLatestPlagiarismResult').mockImplementation(() => {});
        const checkState = { state: 'COMPLETED' as const, messages: 'Plagiarism check completed' };

        comp.handlePlagiarismCheckStateChange(checkState);

        expect(comp.detectionInProgress()).toBeFalsy();
        expect(comp.detectionInProgressMessage()).toBe('artemisApp.plagiarism.fetchingResults');
        expect(getLatestPlagiarismResultSpy).toHaveBeenCalled();
    });

    it('should handle plagiarism check state change when running', () => {
        const checkState = { state: 'RUNNING' as const, messages: 'Plagiarism check running' };

        comp.handlePlagiarismCheckStateChange(checkState);

        expect(comp.detectionInProgress()).toBeTruthy();
        expect(comp.detectionInProgressMessage()).toBe('Plagiarism check running');
    });

    it('should handle error', () => {
        comp.handleError();

        expect(comp.detectionInProgress()).toBeFalsy();
    });

    it('should toggle delete all plagiarism comparisons', () => {
        comp.deleteAllPlagiarismComparisons.set(false);

        comp.toggleDeleteAllPlagiarismComparisons();

        expect(comp.deleteAllPlagiarismComparisons()).toBeTruthy();

        comp.toggleDeleteAllPlagiarismComparisons();

        expect(comp.deleteAllPlagiarismComparisons()).toBeFalsy();
    });

    it('should check plagiarism JPlag report for programming exercise', () => {
        comp.exercise.set(programmingExercise);
        const checkPlagiarismJPlagReportSpy = vi.spyOn(programmingExerciseService, 'checkPlagiarismJPlagReport').mockReturnValue(of(new HttpResponse<Blob>()));

        comp.checkPlagiarismJPlagReport();

        expect(checkPlagiarismJPlagReportSpy).toHaveBeenCalled();
    });

    it('should sort comparisons for result', () => {
        const unsortedResult = {
            ...textPlagiarismResult,
            comparisons: [
                { id: 1, similarity: 0.5 },
                { id: 3, similarity: 0.9 },
                { id: 2, similarity: 0.7 },
            ] as PlagiarismComparison[],
        };

        comp.sortComparisonsForResult(unsortedResult);

        expect(unsortedResult.comparisons[0].similarity).toBe(0.9);
        expect(unsortedResult.comparisons[1].similarity).toBe(0.7);
        expect(unsortedResult.comparisons[2].similarity).toBe(0.5);
    });

    it('should handle plagiarism result', () => {
        const sortComparisonsForResultSpy = vi.spyOn(comp, 'sortComparisonsForResult');

        comp.handlePlagiarismResult(textPlagiarismResultDTO);

        expect(comp.plagiarismResult()).toBe(textPlagiarismResultDTO.plagiarismResult);
        expect(comp.plagiarismResultStats()).toBe(textPlagiarismResultDTO.plagiarismResultStats);
        expect(comp.visibleComparisons()).toBe(textPlagiarismResultDTO.plagiarismResult.comparisons);
        expect(sortComparisonsForResultSpy).toHaveBeenCalledWith(textPlagiarismResultDTO.plagiarismResult);
    });

    it('should return undefined when no comparison is selected', () => {
        comp.selectedComparisonId.set(-1);
        comp.visibleComparisons.set(comparisons as PlagiarismComparison[]);

        const selected = comp.getSelectedComparison();

        expect(selected).toBeUndefined();
    });

    describe('detection lifecycle and downloads', () => {
        let alertService: AlertService;
        let websocketService: MockWebsocketService;

        const buildComparison = (id: number, similarity: number, status = PlagiarismStatus.NONE) =>
            ({
                id,
                similarity,
                status,
                submissionA: { studentLogin: `a${id}`, submissionId: id * 10, score: 50, size: 100 },
                submissionB: { studentLogin: `b${id}`, submissionId: id * 10 + 1, score: 60, size: 120 },
            }) as PlagiarismComparison;

        beforeEach(() => {
            vi.clearAllMocks();
            alertService = TestBed.inject(AlertService);
            websocketService = TestBed.inject(WebsocketService) as unknown as MockWebsocketService;
        });

        afterEach(() => {
            activatedRoute.data = of({ exercise: modelingExercise });
        });

        it('should start idle with the options collapsed and no filter applied', () => {
            expect(comp.detectionInProgress()).toBe(false);
            expect(comp.detectionInProgressMessage()).toBe('');
            expect(comp.showRunDetails()).toBe(false);
            expect(comp.showOptions).toBe(false);
            expect(comp.enableMinimumScore()).toBe(false);
            expect(comp.enableMinimumSize()).toBe(false);
            expect(comp.chartFilterApplied()).toBe(false);
        });

        it('should load the exercise from the route, fetch the latest result and follow the websocket topic', () => {
            activatedRoute.data = of({ exercise: programmingExercise });
            const getLatestSpy = vi.spyOn(programmingExerciseService, 'getLatestPlagiarismResult').mockReturnValue(new Subject<PlagiarismResultDTO>());

            comp.ngOnInit();

            expect(comp.exercise()).toBe(programmingExercise);
            expect(getLatestSpy).toHaveBeenCalledWith(programmingExercise.id);

            websocketService.emit('/topic/programming-exercises/345/plagiarism-check', { state: 'RUNNING', messages: 'Comparing submissions' });

            expect(comp.detectionInProgress()).toBe(true);
            expect(comp.detectionInProgressMessage()).toBe('Comparing submissions');
        });

        it('should stop following the websocket topic when destroyed', () => {
            activatedRoute.data = of({ exercise: programmingExercise });
            vi.spyOn(programmingExerciseService, 'getLatestPlagiarismResult').mockReturnValue(new Subject<PlagiarismResultDTO>());
            comp.ngOnInit();

            comp.ngOnDestroy();
            websocketService.emit('/topic/programming-exercises/345/plagiarism-check', { state: 'RUNNING', messages: 'Comparing submissions' });

            expect(comp.detectionInProgressMessage()).toBe('');
        });

        it('should mark the detection as running while the latest result is loading', () => {
            comp.exercise.set(textExercise);
            const pending = new Subject<PlagiarismResultDTO>();
            vi.spyOn(textExerciseService, 'getLatestPlagiarismResult').mockReturnValue(pending);

            comp.getLatestPlagiarismResult();

            expect(comp.detectionInProgress()).toBe(true);

            pending.error(new Error('failed'));

            expect(comp.detectionInProgress()).toBe(false);
        });

        it('should stop the detection when loading the latest programming result fails', () => {
            comp.exercise.set(programmingExercise);
            vi.spyOn(programmingExerciseService, 'getLatestPlagiarismResult').mockReturnValue(throwError(() => new Error('failed')));
            comp.detectionInProgress.set(true);

            comp.getLatestPlagiarismResult();

            expect(comp.detectionInProgress()).toBe(false);
        });

        it('should not load a result for an unsupported exercise type', () => {
            comp.exercise.set(modelingExercise);
            const programmingSpy = vi.spyOn(programmingExerciseService, 'getLatestPlagiarismResult');
            const textSpy = vi.spyOn(textExerciseService, 'getLatestPlagiarismResult');

            comp.getLatestPlagiarismResult();

            expect(comp.detectionInProgress()).toBe(false);
            expect(programmingSpy).not.toHaveBeenCalled();
            expect(textSpy).not.toHaveBeenCalled();
        });

        it('should ignore the minimum score and size unless they are enabled', () => {
            comp.exercise.set(programmingExercise);
            const checkSpy = vi.spyOn(programmingExerciseService, 'checkPlagiarism').mockReturnValue(new Subject<PlagiarismResultDTO>());
            comp.similarityThreshold.set(40);
            comp.minimumScore.set(30);
            comp.minimumSize.set(70);

            comp.checkPlagiarism();

            expect(checkSpy).toHaveBeenCalledWith(programmingExercise.id, new PlagiarismOptions(40, 0, 0));
            expect(comp.detectionInProgress()).toBe(true);
        });

        it('should pass the minimum score and size when they are enabled', () => {
            comp.exercise.set(textExercise);
            const checkSpy = vi.spyOn(textExerciseService, 'checkPlagiarism').mockReturnValue(new Subject<PlagiarismResultDTO>());
            comp.enableMinimumScore.set(true);
            comp.enableMinimumSize.set(true);
            comp.minimumScore.set(30);
            comp.minimumSize.set(70);

            comp.checkPlagiarism();

            expect(checkSpy).toHaveBeenCalledWith(textExercise.id, new PlagiarismOptions(90, 30, 70));
        });

        it.each([
            { exercise: textExercise, type: 'text' },
            { exercise: programmingExercise, type: 'programming' },
        ])('should show the run details after a $type detection returns comparisons', ({ exercise }) => {
            comp.exercise.set(exercise);
            const result = { id: 5, comparisons: [buildComparison(1, 40), buildComparison(2, 80)] } as PlagiarismResult;
            const dto = { plagiarismResult: result, plagiarismResultStats: { numberOfDetectedSubmissions: 2 } } as PlagiarismResultDTO;
            const service = exercise === textExercise ? textExerciseService : programmingExerciseService;
            vi.spyOn(service, 'checkPlagiarism').mockReturnValue(of(dto));

            comp.checkPlagiarism();

            expect(comp.detectionInProgress()).toBe(false);
            expect(comp.showRunDetails()).toBe(true);
            expect(comp.plagiarismResult()).toBe(result);
            expect(comp.visibleComparisons()!.map((comparison) => comparison.id)).toEqual([2, 1]);
        });

        it.each([
            { exercise: textExercise, type: 'text' },
            { exercise: programmingExercise, type: 'programming' },
        ])('should stop the detection when a $type detection fails', ({ exercise }) => {
            comp.exercise.set(exercise);
            const service = exercise === textExercise ? textExerciseService : programmingExerciseService;
            vi.spyOn(service, 'checkPlagiarism').mockReturnValue(throwError(() => new Error('failed')));

            comp.checkPlagiarism();

            expect(comp.detectionInProgress()).toBe(false);
            expect(comp.plagiarismResult()).toBeUndefined();
        });

        it('should download the JPlag report instead of running the regular detection when requested', () => {
            comp.exercise.set(programmingExercise);
            comp.generateJPlagReport = true;
            const response = new HttpResponse<Blob>({ body: new Blob(['zip']) });
            const reportSpy = vi.spyOn(programmingExerciseService, 'checkPlagiarismJPlagReport').mockReturnValue(of(response));
            const checkSpy = vi.spyOn(programmingExerciseService, 'checkPlagiarism');

            comp.checkPlagiarism();

            expect(reportSpy).toHaveBeenCalledWith(programmingExercise.id, new PlagiarismOptions(90, 0, 0));
            expect(checkSpy).not.toHaveBeenCalled();
            expect(downloadZipFileFromResponse).toHaveBeenCalledWith(response);
            expect(comp.detectionInProgress()).toBe(false);
        });

        it('should keep the detection running until the JPlag report has arrived', () => {
            comp.exercise.set(programmingExercise);
            vi.spyOn(programmingExerciseService, 'checkPlagiarismJPlagReport').mockReturnValue(new Subject<HttpResponse<Blob>>());

            comp.checkPlagiarismJPlagReport();

            expect(comp.detectionInProgress()).toBe(true);
            expect(downloadZipFileFromResponse).not.toHaveBeenCalled();
        });

        it('should show an alert when there are not enough submissions for a JPlag report', () => {
            comp.exercise.set(programmingExercise);
            const error = new HttpErrorResponse({ status: 400, headers: new HttpHeaders({ 'x-artemisapp-error': 'error.notEnoughSubmissions' }) });
            vi.spyOn(programmingExerciseService, 'checkPlagiarismJPlagReport').mockReturnValue(throwError(() => error));
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');

            comp.checkPlagiarismJPlagReport();

            expect(addAlertSpy).toHaveBeenCalledOnce();
            expect(addAlertSpy).toHaveBeenCalledWith(expect.objectContaining({ type: AlertType.DANGER, disableTranslation: true }));
            expect(comp.detectionInProgress()).toBe(false);
            expect(downloadZipFileFromResponse).not.toHaveBeenCalled();
        });

        it('should not show the submissions alert for other JPlag report errors', () => {
            comp.exercise.set(programmingExercise);
            const error = new HttpErrorResponse({ status: 500, headers: new HttpHeaders({ 'x-artemisapp-error': 'error.internal' }) });
            vi.spyOn(programmingExerciseService, 'checkPlagiarismJPlagReport').mockReturnValue(throwError(() => error));
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');

            comp.checkPlagiarismJPlagReport();

            expect(addAlertSpy).not.toHaveBeenCalled();
            expect(comp.detectionInProgress()).toBe(false);
        });

        it('should hide the run details when a comparison is selected', () => {
            comp.showRunDetails.set(true);

            comp.selectComparisonWithID(3);

            expect(comp.showRunDetails()).toBe(false);
        });

        it('should not report a programming exercise before the exercise is loaded', () => {
            expect(comp.isProgrammingExercise()).toBe(false);
        });

        it('should keep the run details hidden when the result has no comparisons', () => {
            comp.handlePlagiarismResult({ plagiarismResultStats: {} } as PlagiarismResultDTO);

            expect(comp.showRunDetails()).toBe(false);
            expect(comp.plagiarismResult()).toBeUndefined();
            expect(comp.visibleComparisons()).toBeUndefined();
            expect(comp.detectionInProgress()).toBe(false);
        });

        it('should clear the result, its statistics and the visible comparisons when no result exists', () => {
            comp.plagiarismResult.set(textPlagiarismResult);
            comp.plagiarismResultStats.set({ numberOfDetectedSubmissions: 1 } as PlagiarismResultDTO['plagiarismResultStats']);
            comp.visibleComparisons.set(textPlagiarismResult.comparisons);

            comp.handlePlagiarismResult(undefined as unknown as PlagiarismResultDTO);

            expect(comp.plagiarismResult()).toBeUndefined();
            expect(comp.plagiarismResultStats()).toBeUndefined();
            expect(comp.visibleComparisons()).toBeUndefined();
        });

        it('should order comparisons with equal similarity by descending id', () => {
            const result = { comparisons: [buildComparison(1, 70), buildComparison(4, 90), buildComparison(3, 70), buildComparison(2, 70)] } as PlagiarismResult;

            comp.sortComparisonsForResult(result);

            expect(result.comparisons.map((comparison) => comparison.id)).toEqual([4, 3, 2, 1]);
        });

        it('should download the result as a JSON file named after the exercise', async () => {
            comp.exercise.set(textExercise);
            const result = { id: 7, comparisons: [buildComparison(1, 50)] } as PlagiarismResult;
            comp.plagiarismResult.set(result);

            comp.downloadPlagiarismResultsJson();

            expect(downloadFile).toHaveBeenCalledWith(expect.any(Blob), 'plagiarism-result_text-exercise-234.json');
            const blob = vi.mocked(downloadFile).mock.calls[0][0] as Blob;
            expect(blob.type).toBe('application/json');
            expect(JSON.parse(await blob.text())).toEqual(JSON.parse(JSON.stringify(result)));
        });

        it('should download one CSV row per comparison with the participants of both submissions', () => {
            comp.exercise.set(programmingExercise);
            comp.plagiarismResult.set({ comparisons: [buildComparison(1, 55, PlagiarismStatus.CONFIRMED)] } as PlagiarismResult);

            comp.downloadPlagiarismResultsCsv();

            expect(downloadCsv).toHaveBeenCalledWith(
                [
                    {
                        Similarity: 55,
                        Status: PlagiarismStatus.CONFIRMED,
                        'Participant 1': 'a1',
                        'Submission 1': 10,
                        'Score 1': 50,
                        'Size 1': 100,
                        'Participant 2': 'b1',
                        'Submission 2': 11,
                        'Score 2': 60,
                        'Size 2': 120,
                    },
                ],
                {
                    columnHeaders: ['Similarity', 'Status', 'Participant 1', 'Submission 1', 'Score 1', 'Size 1', 'Participant 2', 'Submission 2', 'Score 2', 'Size 2'],
                    fileName: 'plagiarism-result_programming-exercise-345',
                    fieldSeparator: ';',
                    quoteStrings: true,
                    quoteCharacter: '"',
                    decimalSeparator: 'locale',
                },
            );
        });

        it('should not download a CSV file without comparisons', () => {
            comp.exercise.set(textExercise);
            comp.plagiarismResult.set({ comparisons: [] as PlagiarismComparison[] } as PlagiarismResult);

            comp.downloadPlagiarismResultsCsv();

            expect(downloadCsv).not.toHaveBeenCalled();
        });

        it('should not download a CSV file without a result', () => {
            comp.exercise.set(textExercise);

            comp.downloadPlagiarismResultsCsv();

            expect(downloadCsv).not.toHaveBeenCalled();
        });

        it('should return no minimum size label or tooltip for unsupported exercise types', () => {
            comp.exercise.set(modelingExercise);

            expect(comp.getMinimumSizeLabel()).toBe('');
            expect(comp.getMinimumSizeTooltip()).toBe('');
        });

        it('should keep the sidebar numbering when the chart filter skips the first comparisons', () => {
            const allComparisons = [buildComparison(1, 90), buildComparison(2, 80), buildComparison(3, 30)];
            comp.plagiarismResult.set({ comparisons: allComparisons } as PlagiarismResult);
            vi.spyOn(inspectorService, 'filterComparisons').mockReturnValue([allComparisons[2]]);

            comp.filterByChart(new Range(30, 40));

            expect(comp.visibleComparisons()).toEqual([allComparisons[2]]);
            expect(comp.sidebarOffset()).toBe(2);

            comp.resetFilter();

            expect(comp.sidebarOffset()).toBe(0);
            expect(comp.visibleComparisons()).toBe(allComparisons);
        });

        it('should filter by chart without a result', () => {
            const filterSpy = vi.spyOn(inspectorService, 'filterComparisons').mockReturnValue([]);
            const range = new Range(0, 10);

            comp.filterByChart(range);

            expect(filterSpy).toHaveBeenCalledWith(range, undefined);
            expect(comp.sidebarOffset()).toBe(0);
            expect(comp.chartFilterApplied()).toBe(true);
        });
    });
});
