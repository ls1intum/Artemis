import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { of } from 'rxjs';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { downloadFile } from 'app/foundation/util/download.util';
import { Range } from 'app/foundation/util/utils';
import { PlagiarismStatus } from 'app/plagiarism/shared/entities/PlagiarismStatus';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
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

    it('should show the run details of a later result without comparisons', () => {
        comp.handlePlagiarismResult(textPlagiarismResultDTO);
        comp.selectComparisonWithID(comparisons[0].id!);
        expect(comp.showRunDetails()).toBe(false);

        comp.handlePlagiarismResult({ plagiarismResult: { id: 124 } as PlagiarismResult, plagiarismResultStats: {} } as PlagiarismResultDTO);

        expect(comp.showRunDetails()).toBe(true);
    });

    it('should keep the run details open when they are reloaded for a result without comparisons', () => {
        vi.spyOn(comp, 'getLatestPlagiarismResult').mockImplementation(() => {});
        comp.showSimilarityDistribution(true);

        comp.handlePlagiarismResult({ plagiarismResult: { id: 124 } as PlagiarismResult, plagiarismResultStats: {} } as PlagiarismResultDTO);

        expect(comp.showRunDetails()).toBe(true);
    });

    it('should drop the chart filter of the previous result when a new result arrives', () => {
        comp.handlePlagiarismResult(textPlagiarismResultDTO);
        comp.chartFilterApplied.set(true);
        comp.sidebarOffset.set(1);
        comp.visibleComparisons.set([]);

        comp.handlePlagiarismResult(textPlagiarismResultDTO);

        expect(comp.visibleComparisons()).toEqual(comparisons);
        expect(comp.chartFilterApplied()).toBe(false);
        expect(comp.sidebarOffset()).toBe(0);
    });

    it('should render a translated download menu and a secondary reset filter button', () => {
        fixture.detectChanges();
        comp.plagiarismResult.set(textPlagiarismResult);
        comp.chartFilterApplied.set(true);
        // keeps the result body, which is not under test here, out of the page
        comp.detectionInProgress.set(true);
        fixture.detectChanges();

        const downloadLabel = fixture.nativeElement.querySelector('#download-plagiarism span');
        expect(downloadLabel.getAttribute('jhiTranslate')).toBe('entity.action.download');
        const resetFilterButton = fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.plagiarism.resetFilter"]').closest('button');
        expect(resetFilterButton.getAttribute('severity')).toBe('secondary');
    });

    describe('test chart interactivity', () => {
        it('should filter by chart for a result without comparisons', () => {
            // the server omits an empty list of comparisons
            comp.plagiarismResult.set({ id: 124 } as PlagiarismResult);

            comp.filterByChart(new Range(90, 100));

            expect(comp.visibleComparisons()).toEqual([]);
            expect(comp.sidebarOffset()).toBe(0);
            expect(comp.chartFilterApplied()).toBe(true);
        });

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
});
