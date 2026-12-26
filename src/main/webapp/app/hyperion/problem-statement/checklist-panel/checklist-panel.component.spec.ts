import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ChecklistPanelComponent, ChecklistSectionType } from './checklist-panel.component';
import { HyperionProblemStatementApi } from 'app/openapi/api/hyperion-problem-statement-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';
import { MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { of, throwError } from 'rxjs';
import { ChecklistAnalysisResponse } from 'app/openapi/model/checklist-analysis-response';
import { ChecklistActionResponse } from 'app/openapi/model/checklist-action-response';
import { QualityIssue } from 'app/openapi/model/quality-issue';
import { By } from '@angular/platform-browser';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { HttpResponse } from '@angular/common/http';
import {
    Competency,
    CompetencyExerciseLink,
    CompetencyTaxonomy,
    CourseCompetency,
    HIGH_COMPETENCY_LINK_WEIGHT,
    LOW_COMPETENCY_LINK_WEIGHT,
    MEDIUM_COMPETENCY_LINK_WEIGHT,
} from 'app/atlas/shared/entities/competency.model';
import { MAX_PROBLEM_STATEMENT_LENGTH } from 'app/hyperion/problem-statement/problem-statement.utils';

describe('ChecklistPanelComponent', () => {
    let component: ChecklistPanelComponent;
    let fixture: ComponentFixture<ChecklistPanelComponent>;
    let apiService: HyperionProblemStatementApi;
    let alertService: AlertService;
    let competencyService: CompetencyService;

    const courseId = 42;

    const mockResponse: ChecklistAnalysisResponse = {
        inferredCompetencies: [
            {
                competencyTitle: 'Loops',
                taxonomyLevel: 'APPLY',
                confidence: 0.9,
                whyThisMatches: 'Explanation',
                relatedTaskNames: ['Implement loop'],
            },
        ],
        difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true, taskCount: 5, testCount: 10 },
        qualityIssues: [],
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FontAwesomeModule, ChecklistPanelComponent],
            providers: [MockProvider(HyperionProblemStatementApi), MockProvider(AlertService), MockProvider(TranslateService), MockProvider(CompetencyService)],
        })
            .overrideComponent(ChecklistPanelComponent, {
                remove: { imports: [ArtemisTranslatePipe, TranslateDirective] },
                add: { imports: [MockPipe(ArtemisTranslatePipe), MockDirective(TranslateDirective)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ChecklistPanelComponent);
        component = fixture.componentInstance;
        apiService = TestBed.inject(HyperionProblemStatementApi);
        alertService = TestBed.inject(AlertService);
        competencyService = TestBed.inject(CompetencyService);

        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.id = 123;
        exercise.problemStatement = 'Problem statement';
        exercise.difficulty = DifficultyLevel.EASY;

        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('courseId', courseId);
        fixture.componentRef.setInput('problemStatement', 'Problem statement');
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should call analyzeChecklist on button click', () => {
        const analyzeSpy = vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);

        // Find analyze button by data-testid
        const button = fixture.debugElement.query(By.css('[data-testid="analyze-button"]'));
        expect(button).toBeTruthy();
        button.nativeElement.click();

        expect(analyzeSpy).toHaveBeenCalledWith(courseId, expect.objectContaining({ problemStatementMarkdown: 'Problem statement' }));

        // Wait for observable
        fixture.detectChanges();

        expect(component.isLoading()).toBeFalsy();
        expect(component.analysisResult()).toEqual(mockResponse);
        expect(component.analysisResult()).toBeDefined();
    });

    it('should handle analysis error', () => {
        vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(throwError(() => new Error('Error')) as any);
        const errorSpy = vi.spyOn(alertService, 'error');

        component.analyze();

        expect(component.isLoading()).toBeFalsy();
        expect(errorSpy).toHaveBeenCalled();
        expect(component.analysisResult()).toBeUndefined();
    });

    it('should show a friendly error and not analyze when the problem statement is too long', () => {
        fixture.componentRef.setInput('problemStatement', 'x'.repeat(MAX_PROBLEM_STATEMENT_LENGTH + 1));
        fixture.detectChanges();
        const analyzeSpy = vi.spyOn(apiService, 'analyzeChecklist');
        const errorSpy = vi.spyOn(alertService, 'error');

        component.analyze();

        expect(analyzeSpy).not.toHaveBeenCalled();
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.problemStatementTooLong', { max: MAX_PROBLEM_STATEMENT_LENGTH });
        expect(component.isLoading()).toBeFalsy();
    });

    it('should show a friendly error and not re-analyze a section when the problem statement is too long', () => {
        fixture.componentRef.setInput('problemStatement', 'x'.repeat(MAX_PROBLEM_STATEMENT_LENGTH + 1));
        fixture.detectChanges();
        const sectionSpy = vi.spyOn(apiService, 'analyzeChecklistSection');
        const errorSpy = vi.spyOn(alertService, 'error');

        component.reanalyzeSection('quality');

        expect(sectionSpy).not.toHaveBeenCalled();
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.problemStatementTooLong', { max: MAX_PROBLEM_STATEMENT_LENGTH });
        expect(component.isSectionLoading('quality')).toBeFalsy();
    });

    it('should display results when available', () => {
        component.analysisResult.set(mockResponse);
        fixture.detectChanges();

        const goalsSection = fixture.debugElement.query(By.css('[data-testid="checklist-section-quality"]'));
        expect(goalsSection).toBeTruthy();
        expect(component.analysisResult()).toBeDefined();
    });

    it('hides competency suggestions while keeping the quality checklist available in Simple mode', () => {
        fixture.componentRef.setInput('showCompetencies', false);
        component.analysisResult.set(mockResponse);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid=checklist-section-competencies]').hidden).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid=checklist-section-quality]').hidden).toBe(false);
    });

    describe('Category chips', () => {
        it('colors a known category in any case and falls back to the neutral color', () => {
            expect(component.getCategoryColorClass('CLARITY')).toBe('bg-(--primary) text-white');
            expect(component.getCategoryColorClass('coherence')).toBe('bg-(--category-teal) text-white');
            expect(component.getCategoryColorClass('Completeness')).toBe('bg-state-success text-(--module-bg)');
            expect(component.getCategoryColorClass('SOMETHING_ELSE')).toBe('bg-(--category-slate) text-white');
            expect(component.getCategoryColorClass(undefined)).toBe('bg-(--category-slate) text-white');
        });

        it('colors a known difficulty delta and falls back to the muted text color', () => {
            expect(component.getDeltaClass('HIGHER')).toBe('text-state-danger');
            expect(component.getDeltaClass('LOWER')).toBe('text-state-warning');
            expect(component.getDeltaClass('MATCH')).toBe('text-state-success');
            expect(component.getDeltaClass('SOMETHING_ELSE')).toBe('text-muted-color');
            expect(component.getDeltaClass(undefined)).toBe('text-muted-color');
        });
    });

    describe('AI Action Methods', () => {
        const mockActionResponse: ChecklistActionResponse = {
            updatedProblemStatement: 'Updated problem statement',
            applied: true,
            summary: 'Fixed quality issue',
        };

        it('should fix a single quality issue and remove it optimistically', () => {
            const issueToFix: QualityIssue = {
                description: 'Unclear wording',
                suggestedFix: 'Reword it',
                category: 'CLARITY',
                severity: 'MEDIUM',
            };
            const otherIssue: QualityIssue = { description: 'Missing info', category: 'COMPLETENESS', severity: 'HIGH' };
            component.analysisResult.set(Object.assign({}, mockResponse, { qualityIssues: [issueToFix, otherIssue] }));

            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);
            const emitSpy = vi.spyOn(component.problemStatementDiffRequest, 'emit');

            component.fixQualityIssue(issueToFix, 0);

            expect(actionSpy).toHaveBeenCalledWith(
                courseId,
                expect.objectContaining({
                    actionType: 'FIX_QUALITY_ISSUE',
                    problemStatementMarkdown: 'Problem statement',
                }),
            );
            expect(emitSpy).toHaveBeenCalledWith('Updated problem statement');
            expect(component.isApplyingAction()).toBeFalsy();
            expect(component.analysisResult()?.qualityIssues).toHaveLength(1);
            expect(component.analysisResult()?.qualityIssues?.[0]).toEqual(otherIssue);
        });

        it('should fix all quality issues and clear them optimistically', () => {
            component.analysisResult.set(
                Object.assign({}, mockResponse, {
                    qualityIssues: [
                        { description: 'Issue 1', category: 'CLARITY', severity: 'MEDIUM' },
                        { description: 'Issue 2', category: 'COMPLETENESS', severity: 'HIGH' },
                    ],
                }),
            );
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);

            component.fixAllQualityIssues();

            expect(actionSpy).toHaveBeenCalledWith(
                courseId,
                expect.objectContaining({
                    actionType: 'FIX_ALL_QUALITY_ISSUES',
                }),
            );
            expect(component.analysisResult()?.qualityIssues).toEqual([]);
        });

        it('should adapt difficulty and update assessment optimistically', () => {
            component.analysisResult.set(mockResponse);
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);
            const difficultyEmitSpy = vi.spyOn(component.difficultyChange, 'emit');

            component.adaptDifficulty('HARD');

            expect(actionSpy).toHaveBeenCalledWith(
                courseId,
                expect.objectContaining({
                    actionType: 'ADAPT_DIFFICULTY',
                    context: expect.objectContaining({ targetDifficulty: 'HARD' }),
                }),
            );
            expect(component.analysisResult()?.difficultyAssessment?.suggested).toBe('HARD');
            expect(component.analysisResult()?.difficultyAssessment?.delta).toBe('MATCH');
            expect(difficultyEmitSpy).toHaveBeenCalledWith('HARD');
        });

        it('should handle action error', () => {
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(throwError(() => new Error('Failed')) as any);
            const errorSpy = vi.spyOn(alertService, 'error');

            component.fixQualityIssue({ description: 'Test', category: 'CLARITY' }, 0);

            expect(errorSpy).toHaveBeenCalled();
            expect(component.isApplyingAction()).toBeFalsy();
            expect(component.actionLoadingKey()).toBeUndefined();
        });

        it('should show a friendly error and not apply an action when the problem statement is too long', () => {
            fixture.componentRef.setInput('problemStatement', 'x'.repeat(MAX_PROBLEM_STATEMENT_LENGTH + 1));
            fixture.detectChanges();
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction');
            const errorSpy = vi.spyOn(alertService, 'error');

            component.fixQualityIssue({ description: 'Test', category: 'CLARITY' }, 0);

            expect(actionSpy).not.toHaveBeenCalled();
            expect(errorSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.problemStatementTooLong', { max: MAX_PROBLEM_STATEMENT_LENGTH });
            expect(component.isApplyingAction()).toBeFalsy();
            expect(component.actionLoadingKey()).toBeUndefined();
        });

        it('should not apply action when already applying', () => {
            component.isApplyingAction.set(true);
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction');

            component.fixQualityIssue({ description: 'Test', category: 'CLARITY' }, 0);

            expect(actionSpy).not.toHaveBeenCalled();
        });

        it('should show warning when action produces no changes', () => {
            const noChangeResponse: ChecklistActionResponse = {
                updatedProblemStatement: 'Problem statement',
                applied: false,
            };
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(noChangeResponse) as any);
            const warningSpy = vi.spyOn(alertService, 'warning');

            component.fixQualityIssue({ description: 'Test', category: 'CLARITY' }, 0);

            expect(warningSpy).toHaveBeenCalled();
        });
    });

    describe('Apply Competencies (unified link + create)', () => {
        const mockCourseCompetency: CourseCompetency = Object.assign(new Competency(), {
            id: 1,
            title: 'Loops',
            taxonomy: CompetencyTaxonomy.APPLY,
        });

        const mockResponseWithCompetencies: ChecklistAnalysisResponse = {
            inferredCompetencies: [
                {
                    competencyTitle: 'Loops',
                    taxonomyLevel: 'APPLY',
                    confidence: 0.9,
                    whyThisMatches: 'Uses loop constructs',
                    rank: 1,
                    matchedCourseCompetencyId: 1,
                    isLikelyPrimary: true,
                },
                {
                    competencyTitle: 'Recursion',
                    taxonomyLevel: 'ANALYZE',
                    confidence: 0.7,
                    whyThisMatches: 'Recursive patterns',
                    rank: 2,
                },
            ],
            difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true, taskCount: 5, testCount: 10 },
            qualityIssues: [],
        };

        it('should link matched competencies and create unmatched ones in a single call', async () => {
            component.analysisResult.set(mockResponseWithCompetencies);
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mockCourseCompetency] })) as any);

            const createdCompetency = Object.assign(new Competency(), { id: 99, title: 'Recursion', taxonomy: CompetencyTaxonomy.ANALYZE });
            vi.spyOn(competencyService, 'createFromHyperionChecklist').mockReturnValue(of(new HttpResponse({ body: createdCompetency })) as any);

            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');
            const successSpy = vi.spyOn(alertService, 'success');

            component.applyCompetencies();

            // Flush microtasks from observable pipeline
            await new Promise<void>((resolve) => setTimeout(resolve));

            expect(competencyService.getAllForCourse).toHaveBeenCalledWith(courseId);
            // 'Recursion' should be created (not matched by AI)
            expect(competencyService.createFromHyperionChecklist).toHaveBeenCalledWith(expect.objectContaining({ title: 'Recursion' }), courseId);
            expect(emitSpy).toHaveBeenCalled();
            const emittedLinks = emitSpy.mock.calls[0][0] as CompetencyExerciseLink[];
            // Both 'Loops' (linked) and 'Recursion' (created) should be in the emitted links
            expect(emittedLinks).toHaveLength(2);
            expect(emittedLinks.map((l) => l.competency?.title).sort()).toEqual(['Loops', 'Recursion']);
            // Loops is primary (rank 1, confidence 0.9) → HIGH weight; Recursion is non-primary, confidence 0.7 → MEDIUM weight
            const loopsLink = emittedLinks.find((l) => l.competency?.title === 'Loops');
            const recursionLink = emittedLinks.find((l) => l.competency?.title === 'Recursion');
            expect(loopsLink?.weight).toBe(HIGH_COMPETENCY_LINK_WEIGHT);
            expect(recursionLink?.weight).toBe(MEDIUM_COMPETENCY_LINK_WEIGHT);
            expect(loopsLink?.generatedByAi).toBe(true);
            expect(recursionLink?.generatedByAi).toBe(true);
            expect(successSpy).toHaveBeenCalled();
            expect(component.isSyncingCompetencies()).toBeFalsy();
        });

        it('should create all competencies when none match existing ones', async () => {
            const responseNoMatches: ChecklistAnalysisResponse = {
                inferredCompetencies: [
                    {
                        competencyTitle: 'Recursion',
                        taxonomyLevel: 'ANALYZE',
                        confidence: 0.7,
                        whyThisMatches: 'Recursive patterns',
                        rank: 1,
                    },
                ],
                difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true },
                qualityIssues: [],
            };
            component.analysisResult.set(responseNoMatches);
            // No course competency matches 'Recursion'
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mockCourseCompetency] })) as any);
            const createdCompetency = Object.assign(new Competency(), { id: 99, title: 'Recursion', taxonomy: CompetencyTaxonomy.ANALYZE });
            vi.spyOn(competencyService, 'createFromHyperionChecklist').mockReturnValue(of(new HttpResponse({ body: createdCompetency })) as any);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.applyCompetencies();

            await new Promise<void>((resolve) => setTimeout(resolve));

            expect(competencyService.createFromHyperionChecklist).toHaveBeenCalledWith(expect.objectContaining({ title: 'Recursion' }), courseId);
            expect(emitSpy).toHaveBeenCalled();
            expect(component.isSyncingCompetencies()).toBeFalsy();
        });

        it('should assign LOW relevance weight to low-confidence non-primary competencies', async () => {
            const lowConfidenceResponse: ChecklistAnalysisResponse = {
                inferredCompetencies: [
                    {
                        competencyTitle: 'Loops',
                        taxonomyLevel: 'APPLY',
                        confidence: 0.5,
                        whyThisMatches: 'Minor usage',
                        rank: 1,
                        matchedCourseCompetencyId: 1,
                        isLikelyPrimary: false,
                    },
                ],
                difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true },
                qualityIssues: [],
            };
            component.analysisResult.set(lowConfidenceResponse);
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mockCourseCompetency] })) as any);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.applyCompetencies();

            await new Promise<void>((resolve) => setTimeout(resolve));

            expect(emitSpy).toHaveBeenCalled();
            const emittedLinks = emitSpy.mock.calls[0][0] as CompetencyExerciseLink[];
            const loopsLink = emittedLinks.find((l) => l.competency?.title === 'Loops');
            expect(loopsLink?.weight).toBe(LOW_COMPETENCY_LINK_WEIGHT);
        });

        it('should show warning when all competencies are already linked', () => {
            const existingLink = new CompetencyExerciseLink(mockCourseCompetency, component.exercise(), 1);
            fixture.componentRef.setInput('exercise', Object.assign(new ProgrammingExercise(undefined, undefined), { id: 1, competencyLinks: [existingLink] }));

            const allMatchedResponse: ChecklistAnalysisResponse = {
                inferredCompetencies: [
                    {
                        competencyTitle: 'Loops',
                        taxonomyLevel: 'APPLY',
                        confidence: 0.9,
                        rank: 1,
                        matchedCourseCompetencyId: 1,
                    },
                ],
                difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true },
                qualityIssues: [],
            };
            component.analysisResult.set(allMatchedResponse);
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mockCourseCompetency] })) as any);
            const warningSpy = vi.spyOn(alertService, 'warning');

            component.applyCompetencies();

            expect(warningSpy).toHaveBeenCalled();
            expect(component.isSyncingCompetencies()).toBeFalsy();
        });

        it('should handle error when loading course competencies fails', () => {
            component.analysisResult.set(mockResponseWithCompetencies);
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(throwError(() => new Error('Failed')) as any);
            const errorSpy = vi.spyOn(alertService, 'error');

            component.applyCompetencies();

            expect(errorSpy).toHaveBeenCalled();
            expect(component.isSyncingCompetencies()).toBeFalsy();
        });

        it('should not run when already syncing', () => {
            component.isSyncingCompetencies.set(true);
            const getAllSpy = vi.spyOn(competencyService, 'getAllForCourse');

            component.applyCompetencies();

            expect(getAllSpy).not.toHaveBeenCalled();
        });

        it('should correctly identify linked competencies', () => {
            const loopComp = Object.assign(new Competency(), { id: 1, title: 'Loops' });
            const link = new CompetencyExerciseLink(loopComp, component.exercise(), 1);
            fixture.componentRef.setInput('competencyLinks', [link]);

            expect(component.isCompetencyLinked({ competencyTitle: 'Loops' })).toBeTruthy();
            expect(component.isCompetencyLinked({ competencyTitle: 'Recursion' })).toBeFalsy();
        });
    });

    describe('Local Task/Test Counting', () => {
        it('should count tasks and tests from problem statement with [task] markers', () => {
            fixture.componentRef.setInput(
                'problemStatement',
                '1. [task][Implement BubbleSort](testBubbleSort,testBubbleSortReverse) \n 2. [task][Implement MergeSort](testMergeSort)',
            );
            fixture.detectChanges();

            const counts = component.localTaskTestCounts();
            expect(counts.tasks).toBe(2);
            expect(counts.tests).toBe(3);
        });

        it('should return zero counts for problem statements without tasks', () => {
            fixture.componentRef.setInput('problemStatement', 'A simple problem statement with no tasks.');
            fixture.detectChanges();

            const counts = component.localTaskTestCounts();
            expect(counts.tasks).toBe(0);
            expect(counts.tests).toBe(0);
        });

        it('should count unique tests across tasks', () => {
            fixture.componentRef.setInput('problemStatement', '[task][Task A](test1,test2) \n [task][Task B](test2,test3) \n [task][Task C](test1)');
            fixture.detectChanges();

            const counts = component.localTaskTestCounts();
            expect(counts.tasks).toBe(3);
            expect(counts.tests).toBe(3); // test1, test2, test3 are unique
        });

        it('should update counts when problem statement changes via applyAction', () => {
            fixture.componentRef.setInput('problemStatement', '[task][Task A](test1)');
            fixture.detectChanges();

            expect(component.localTaskTestCounts().tasks).toBe(1);
            expect(component.localTaskTestCounts().tests).toBe(1);

            // Simulate applyAction success which updates latestProblemStatement
            const updatedPS = '[task][Task A](test1) \n [task][Task B](test2,test3)';
            const mockActionResponse = { updatedProblemStatement: updatedPS, applied: true };
            component.analysisResult.set(mockResponse);
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);

            component.adaptDifficulty('HARD');

            // Counts should reflect the updated problem statement
            expect(component.localTaskTestCounts().tasks).toBe(2);
            expect(component.localTaskTestCounts().tests).toBe(3);
        });
    });

    describe('Stale Section Tracking', () => {
        const mockActionResponse: ChecklistActionResponse = {
            updatedProblemStatement: 'Updated problem statement',
            applied: true,
            summary: 'Applied',
        };

        it('should mark competencies and difficulty as stale after fixing a quality issue', () => {
            component.analysisResult.set(
                Object.assign({}, mockResponse, {
                    qualityIssues: [{ description: 'Issue', category: 'CLARITY', severity: 'LOW' }],
                }),
            );
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);

            component.fixQualityIssue({ description: 'Issue', category: 'CLARITY', severity: 'LOW' }, 0);

            expect(component.isSectionStale('competencies')).toBeTruthy();
            expect(component.isSectionStale('difficulty')).toBeTruthy();
            expect(component.isSectionStale('quality')).toBeFalsy();
        });

        it('should mark quality and competencies as stale after adapting difficulty', () => {
            component.analysisResult.set(mockResponse);
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);

            component.adaptDifficulty('HARD');

            expect(component.isSectionStale('quality')).toBeTruthy();
            expect(component.isSectionStale('competencies')).toBeTruthy();
            expect(component.isSectionStale('difficulty')).toBeFalsy();
        });

        it('should not call analyzeChecklist after a successful action', () => {
            component.analysisResult.set(mockResponse);
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            const analyzeSpy = vi.spyOn(apiService, 'analyzeChecklist');

            component.adaptDifficulty('HARD');

            expect(analyzeSpy).not.toHaveBeenCalled();
        });

        it('should clear all stale sections when full analyze is called', () => {
            component.staleSections.set(new Set(['quality', 'competencies', 'difficulty']));
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);

            component.analyze();

            expect(component.staleSections().size).toBe(0);
        });

        it('should clear linked and created competency titles when full analyze completes', () => {
            fixture.componentRef.setInput('showCompetencies', false);
            const saved = new CompetencyExerciseLink({ id: 1, title: 'Loops' } as Competency, component.exercise(), HIGH_COMPETENCY_LINK_WEIGHT);
            fixture.componentRef.setInput('competencyLinks', [saved]);
            component.linkedCompetencyTitles.set(new Set(['loops']));
            component.createdCompetencyTitles.set(new Set(['recursion']));
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.analyze();

            expect(component.linkedCompetencyTitles().size).toBe(0);
            expect(component.createdCompetencyTitles().size).toBe(0);
            expect(emitSpy).not.toHaveBeenCalled();
            expect(component.competencyLinks()).toEqual([saved]);
        });

        it('should accumulate stale sections across multiple actions', () => {
            component.analysisResult.set(
                Object.assign({}, mockResponse, {
                    qualityIssues: [{ description: 'Issue', category: 'CLARITY', severity: 'LOW' }],
                }),
            );
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);

            // First: fix quality → competencies + difficulty stale
            component.fixQualityIssue({ description: 'Issue', category: 'CLARITY', severity: 'LOW' }, 0);

            expect(component.isSectionStale('competencies')).toBeTruthy();
            expect(component.isSectionStale('difficulty')).toBeTruthy();

            // Reset applying state for next action
            component.isApplyingAction.set(false);
            component.analysisResult.set(mockResponse);

            // Second: adapt difficulty → quality + competencies stale (quality was not stale, now it is)
            component.adaptDifficulty('HARD');

            expect(component.isSectionStale('quality')).toBeTruthy();
            expect(component.isSectionStale('competencies')).toBeTruthy();
            expect(component.isSectionStale('difficulty')).toBeTruthy();
        });
    });

    describe('Per-Section Re-analyze', () => {
        const fullResponse: ChecklistAnalysisResponse = {
            qualityIssues: [{ description: 'New issue', category: 'COHERENCE', severity: 'HIGH' }],
            inferredCompetencies: [{ competencyTitle: 'New Comp', taxonomyLevel: 'UNDERSTAND', rank: 1 }],
            difficultyAssessment: { suggested: 'HARD', reasoning: 'Updated', matchesDeclared: false, taskCount: 3, testCount: 6 },
        };

        it('should update only the quality section when reanalyzing quality', () => {
            component.analysisResult.set(mockResponse);
            component.staleSections.set(new Set(['quality']));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            component.reanalyzeSection('quality');

            // Quality updated from fullResponse
            expect(component.analysisResult()?.qualityIssues).toEqual(fullResponse.qualityIssues);
            // Competencies and difficulty remain from mockResponse
            expect(component.analysisResult()?.inferredCompetencies).toEqual(mockResponse.inferredCompetencies);
            expect(component.analysisResult()?.difficultyAssessment).toEqual(mockResponse.difficultyAssessment);
            // Stale cleared for quality
            expect(component.isSectionStale('quality')).toBeFalsy();
            expect(component.sectionLoading().size).toBe(0);
        });

        it('should update only the competencies section when reanalyzing competencies', () => {
            component.analysisResult.set(mockResponse);
            component.staleSections.set(new Set(['competencies']));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            component.reanalyzeSection('competencies');

            expect(component.analysisResult()?.inferredCompetencies).toEqual(fullResponse.inferredCompetencies);
            expect(component.analysisResult()?.qualityIssues).toEqual(mockResponse.qualityIssues);
            expect(component.isSectionStale('competencies')).toBeFalsy();
        });

        it('should clear linked and created competency titles when competencies section is reanalyzed', () => {
            component.analysisResult.set(mockResponse);
            component.linkedCompetencyTitles.set(new Set(['loops']));
            component.createdCompetencyTitles.set(new Set(['recursion']));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.reanalyzeSection('competencies');

            expect(component.linkedCompetencyTitles().size).toBe(0);
            expect(component.createdCompetencyTitles().size).toBe(0);
            expect(emitSpy).not.toHaveBeenCalled();
        });

        it('should NOT emit competencyLinksChange when non-competencies section is reanalyzed', () => {
            component.analysisResult.set(mockResponse);
            component.linkedCompetencyTitles.set(new Set(['loops']));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.reanalyzeSection('quality');

            expect(emitSpy).not.toHaveBeenCalled();
        });

        it('should update only the difficulty section when reanalyzing difficulty', () => {
            component.analysisResult.set(mockResponse);
            component.staleSections.set(new Set(['difficulty']));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            component.reanalyzeSection('difficulty');

            expect(component.analysisResult()?.difficultyAssessment).toEqual(fullResponse.difficultyAssessment);
            expect(component.analysisResult()?.qualityIssues).toEqual(mockResponse.qualityIssues);
            expect(component.isSectionStale('difficulty')).toBeFalsy();
        });

        it('should handle re-analyze error gracefully', () => {
            component.analysisResult.set(mockResponse);
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(throwError(() => new Error('Failed')) as any);
            const errorSpy = vi.spyOn(alertService, 'error');

            component.reanalyzeSection('quality');

            expect(errorSpy).toHaveBeenCalled();
            expect(component.sectionLoading().size).toBe(0);
            // Original result preserved
            expect(component.analysisResult()).toEqual(mockResponse);
        });

        it('should not start re-analyze when the same section is already loading', () => {
            component.sectionLoading.set(new Set<ChecklistSectionType>(['quality']));
            const analyzeSpy = vi.spyOn(apiService, 'analyzeChecklistSection');

            component.reanalyzeSection('quality');

            expect(analyzeSpy).not.toHaveBeenCalled();
        });

        it('should allow parallel re-analyze of different sections', () => {
            component.analysisResult.set(mockResponse);
            component.sectionLoading.set(new Set<ChecklistSectionType>(['quality']));
            const analyzeSpy = vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            component.reanalyzeSection('difficulty');

            expect(analyzeSpy).toHaveBeenCalledWith(courseId, 'DIFFICULTY', expect.objectContaining({ problemStatementMarkdown: 'Problem statement' }));
        });

        it('should set sectionLoading while re-analyzing', () => {
            component.analysisResult.set(mockResponse);
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            expect(component.sectionLoading().size).toBe(0);
            component.reanalyzeSection('quality');
            // After completion, loading is cleared
            expect(component.sectionLoading().size).toBe(0);
        });

        it('should call analyzeChecklistSection with correct section parameter', () => {
            component.analysisResult.set(mockResponse);
            const sectionSpy = vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(fullResponse) as any);

            component.reanalyzeSection('quality');

            expect(sectionSpy).toHaveBeenCalledWith(courseId, 'QUALITY', expect.objectContaining({ problemStatementMarkdown: 'Problem statement' }));
        });
    });

    describe('Discard & Multi-Select', () => {
        const issue1: QualityIssue = { description: 'Issue 1', category: 'CLARITY', severity: 'LOW' };
        const issue2: QualityIssue = { description: 'Issue 2', category: 'COMPLETENESS', severity: 'MEDIUM' };
        const issue3: QualityIssue = { description: 'Issue 3', category: 'COHERENCE', severity: 'HIGH' };

        beforeEach(() => {
            component.analysisResult.set(Object.assign({}, mockResponse, { qualityIssues: [issue1, issue2, issue3] }));
        });

        it('should discard a single quality issue and show success alert', () => {
            const successSpy = vi.spyOn(alertService, 'success');

            component.discardQualityIssue(1);

            expect(component.analysisResult()?.qualityIssues).toHaveLength(2);
            expect(component.analysisResult()?.qualityIssues?.[0]).toEqual(issue1);
            expect(component.analysisResult()?.qualityIssues?.[1]).toEqual(issue3);
            expect(successSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.quality.discarded');
        });

        it('should reindex selected indices after discarding an issue', () => {
            component.selectedIssueIndices.set(new Set([0, 2]));

            component.discardQualityIssue(1);

            // Index 0 stays, index 2 becomes 1 (shifted down)
            expect(component.selectedIssueIndices()).toEqual(new Set([0, 1]));
        });

        it('should remove discarded index from selection', () => {
            component.selectedIssueIndices.set(new Set([0, 1, 2]));

            component.discardQualityIssue(1);

            // Index 1 removed, index 2 shifted to 1
            expect(component.selectedIssueIndices()).toEqual(new Set([0, 1]));
        });

        it('should toggle issue selection on and off', () => {
            expect(component.isIssueSelected(0)).toBeFalsy();

            component.toggleIssueSelection(0);
            expect(component.isIssueSelected(0)).toBeTruthy();

            component.toggleIssueSelection(0);
            expect(component.isIssueSelected(0)).toBeFalsy();
        });

        it('should select all issues', () => {
            component.selectAllIssues();

            expect(component.selectedIssueIndices()).toEqual(new Set([0, 1, 2]));
            expect(component.allIssuesSelected()).toBeTruthy();
        });

        it('should deselect all issues', () => {
            component.selectAllIssues();
            component.deselectAllIssues();

            expect(component.selectedIssueIndices().size).toBe(0);
            expect(component.allIssuesSelected()).toBeFalsy();
        });

        it('should return false for allIssuesSelected when no issues exist', () => {
            component.analysisResult.set(Object.assign({}, mockResponse, { qualityIssues: [] }));
            expect(component.allIssuesSelected()).toBeFalsy();
        });

        it('should discard all selected issues and clear selection', () => {
            const successSpy = vi.spyOn(alertService, 'success');
            component.selectedIssueIndices.set(new Set([0, 2]));

            component.discardSelectedIssues();

            expect(component.analysisResult()?.qualityIssues).toHaveLength(1);
            expect(component.analysisResult()?.qualityIssues?.[0]).toEqual(issue2);
            expect(component.selectedIssueIndices().size).toBe(0);
            expect(successSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.quality.discardedMultiple');
        });

        it('should not discard when no issues are selected', () => {
            const successSpy = vi.spyOn(alertService, 'success');

            component.discardSelectedIssues();

            expect(component.analysisResult()?.qualityIssues).toHaveLength(3);
            expect(successSpy).not.toHaveBeenCalled();
        });

        it('should fix selected issues via AI and remove them optimistically', () => {
            const mockActionResponse: ChecklistActionResponse = {
                updatedProblemStatement: 'Updated',
                applied: true,
                summary: 'Fixed selected',
            };
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            const emitSpy = vi.spyOn(component.problemStatementDiffRequest, 'emit');
            component.selectedIssueIndices.set(new Set([0, 2]));

            component.fixSelectedIssues();

            expect(actionSpy).toHaveBeenCalledWith(
                courseId,
                expect.objectContaining({
                    actionType: 'FIX_ALL_QUALITY_ISSUES',
                }),
            );
            expect(emitSpy).toHaveBeenCalledWith('Updated');
            // Only issue2 (index 1) should remain
            expect(component.analysisResult()?.qualityIssues).toHaveLength(1);
            expect(component.analysisResult()?.qualityIssues?.[0]).toEqual(issue2);
            expect(component.selectedIssueIndices().size).toBe(0);
        });

        it('should not fix selected when selection is empty', () => {
            const actionSpy = vi.spyOn(apiService, 'applyChecklistAction');

            component.fixSelectedIssues();

            expect(actionSpy).not.toHaveBeenCalled();
        });

        it('should clear selected indices when fixAllQualityIssues is called', () => {
            const mockActionResponse: ChecklistActionResponse = { updatedProblemStatement: 'Updated', applied: true };
            vi.spyOn(apiService, 'applyChecklistAction').mockReturnValue(of(mockActionResponse) as any);
            component.selectedIssueIndices.set(new Set([0, 1]));

            component.fixAllQualityIssues();

            expect(component.selectedIssueIndices().size).toBe(0);
        });
    });

    describe('effectiveDelta', () => {
        it('should return MATCH when suggested equals declared difficulty', () => {
            component.analysisResult.set(Object.assign({}, mockResponse, { difficultyAssessment: { suggested: 'EASY' } }));
            // exercise.difficulty is EASY (set in beforeEach)
            expect(component.effectiveDelta()).toBe('MATCH');
        });

        it('should return HIGHER when suggested is above declared difficulty', () => {
            component.analysisResult.set(Object.assign({}, mockResponse, { difficultyAssessment: { suggested: 'HARD' } }));
            // exercise.difficulty is EASY
            expect(component.effectiveDelta()).toBe('HIGHER');
        });

        it('should return LOWER when suggested is below declared difficulty', () => {
            const hardExercise = new ProgrammingExercise(undefined, undefined);
            hardExercise.id = 123;
            hardExercise.difficulty = DifficultyLevel.HARD;
            fixture.componentRef.setInput('exercise', hardExercise);
            fixture.detectChanges(); // flush the localDeclaredDifficulty effect
            component.analysisResult.set(Object.assign({}, mockResponse, { difficultyAssessment: { suggested: 'EASY' } }));
            expect(component.effectiveDelta()).toBe('LOWER');
        });

        it('should return UNKNOWN when no analysis result exists', () => {
            expect(component.effectiveDelta()).toBe('UNKNOWN');
        });

        it('should update reactively when exercise difficulty changes', () => {
            component.analysisResult.set(Object.assign({}, mockResponse, { difficultyAssessment: { suggested: 'MEDIUM' } }));
            // exercise.difficulty is EASY → suggested MEDIUM is HIGHER
            expect(component.effectiveDelta()).toBe('HIGHER');

            const mediumExercise = new ProgrammingExercise(undefined, undefined);
            mediumExercise.id = 123;
            mediumExercise.difficulty = DifficultyLevel.MEDIUM;
            fixture.componentRef.setInput('exercise', mediumExercise);
            fixture.detectChanges(); // flush the localDeclaredDifficulty effect
            // Now declared = MEDIUM = suggested → MATCH
            expect(component.effectiveDelta()).toBe('MATCH');
        });
    });

    describe('Problem Statement Change Invalidation', () => {
        it('should mark all sections stale when problem statement changes externally', () => {
            component.analysisResult.set(mockResponse);
            fixture.detectChanges();

            fixture.componentRef.setInput('problemStatement', 'Changed problem statement');
            fixture.detectChanges();

            expect(component.isSectionStale('quality')).toBeTruthy();
            expect(component.isSectionStale('competencies')).toBeTruthy();
            expect(component.isSectionStale('difficulty')).toBeTruthy();
        });

        it('should not mark sections stale when no analysis result exists', () => {
            // analysisResult is undefined by default
            expect(component.analysisResult()).toBeUndefined();

            fixture.componentRef.setInput('problemStatement', 'Changed problem statement');
            fixture.detectChanges();

            expect(component.staleSections().size).toBe(0);
        });

        it('should not mark sections stale when problem statement stays the same', () => {
            component.analysisResult.set(mockResponse);
            fixture.detectChanges();

            fixture.componentRef.setInput('problemStatement', 'Problem statement');
            fixture.detectChanges();

            expect(component.staleSections().size).toBe(0);
        });
    });

    describe('Competency Multi-Select', () => {
        const mockResponseWithMultipleCompetencies: ChecklistAnalysisResponse = {
            inferredCompetencies: [
                { competencyTitle: 'Loops', taxonomyLevel: 'APPLY', confidence: 0.9, whyThisMatches: 'Uses loops', rank: 1, matchedCourseCompetencyId: 1 },
                { competencyTitle: 'Recursion', taxonomyLevel: 'ANALYZE', confidence: 0.7, whyThisMatches: 'Recursive patterns', rank: 2 },
                { competencyTitle: 'Sorting', taxonomyLevel: 'UNDERSTAND', confidence: 0.5, whyThisMatches: 'Sorting algorithms', rank: 3 },
            ],
            difficultyAssessment: { suggested: 'EASY', reasoning: 'Reason', matchesDeclared: true, taskCount: 5, testCount: 10 },
            qualityIssues: [],
        };

        beforeEach(() => {
            component.analysisResult.set(mockResponseWithMultipleCompetencies);
        });

        it('should toggle competency selection on and off', () => {
            expect(component.isCompetencySelected(0)).toBeFalsy();

            component.toggleCompetencySelection(0);
            expect(component.isCompetencySelected(0)).toBeTruthy();

            component.toggleCompetencySelection(0);
            expect(component.isCompetencySelected(0)).toBeFalsy();
        });

        it('should select all competencies', () => {
            component.selectAllCompetencies();

            expect(component.selectedCompetencyIndices()).toEqual(new Set([0, 1, 2]));
            expect(component.allCompetenciesSelected()).toBeTruthy();
        });

        it('should deselect all competencies', () => {
            component.selectAllCompetencies();
            component.deselectAllCompetencies();

            expect(component.selectedCompetencyIndices().size).toBe(0);
            expect(component.allCompetenciesSelected()).toBeFalsy();
        });

        it('should return false for allCompetenciesSelected when no competencies exist', () => {
            component.analysisResult.set(Object.assign({}, mockResponse, { inferredCompetencies: [] }));
            expect(component.allCompetenciesSelected()).toBeFalsy();
        });

        it('should discard a single competency and show success alert', () => {
            const successSpy = vi.spyOn(alertService, 'success');

            component.discardCompetency(1);

            expect(component.analysisResult()?.inferredCompetencies).toHaveLength(2);
            expect(component.analysisResult()?.inferredCompetencies?.[0].competencyTitle).toBe('Loops');
            expect(component.analysisResult()?.inferredCompetencies?.[1].competencyTitle).toBe('Sorting');
            expect(successSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.competencies.discarded');
        });

        it('should reindex selected indices after discarding a competency', () => {
            component.selectedCompetencyIndices.set(new Set([0, 2]));

            component.discardCompetency(1);

            // Index 0 stays, index 2 becomes 1 (shifted down)
            expect(component.selectedCompetencyIndices()).toEqual(new Set([0, 1]));
        });

        it('should remove discarded index from selection', () => {
            component.selectedCompetencyIndices.set(new Set([0, 1, 2]));

            component.discardCompetency(1);

            // Index 1 removed, index 2 shifted to 1
            expect(component.selectedCompetencyIndices()).toEqual(new Set([0, 1]));
        });

        it('should reindex expanded competencies after discarding a competency', () => {
            component.expandedCompetencies.set(new Set([0, 2]));

            component.discardCompetency(1);

            // Index 0 stays, index 2 becomes 1 (shifted down)
            expect(component.expandedCompetencies()).toEqual(new Set([0, 1]));
        });

        it('should reindex expanded competencies when discarding selected (non-discarded surviving items stay expanded)', () => {
            // Select indices 0 and 2 for discard; index 1 is expanded but not discarded
            component.selectedCompetencyIndices.set(new Set([0, 2]));
            component.expandedCompetencies.set(new Set([0, 1]));

            component.discardSelectedCompetencies();

            // Index 0 and 2 are removed; original index 1 shifts to index 0 and stays expanded
            expect(component.expandedCompetencies()).toEqual(new Set([0]));
        });

        it('should discard all selected competencies and clear selection', () => {
            const successSpy = vi.spyOn(alertService, 'success');
            component.selectedCompetencyIndices.set(new Set([0, 2]));

            component.discardSelectedCompetencies();

            expect(component.analysisResult()?.inferredCompetencies).toHaveLength(1);
            expect(component.analysisResult()?.inferredCompetencies?.[0].competencyTitle).toBe('Recursion');
            expect(component.selectedCompetencyIndices().size).toBe(0);
            expect(successSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.instructorChecklist.competencies.discardedMultiple');
        });

        it('should not discard when no competencies are selected', () => {
            const successSpy = vi.spyOn(alertService, 'success');

            component.discardSelectedCompetencies();

            expect(component.analysisResult()?.inferredCompetencies).toHaveLength(3);
            expect(successSpy).not.toHaveBeenCalled();
        });

        it('should unlink a linked competency when it is discarded individually', () => {
            // Set up: Loops (index 0) is already linked via matchedCourseCompetencyId=1
            const loopsLink = new CompetencyExerciseLink(
                Object.assign(new Competency(), { id: 1, title: 'Loops' }),
                fixture.componentRef.instance.exercise(),
                HIGH_COMPETENCY_LINK_WEIGHT,
            );
            fixture.componentRef.setInput('competencyLinks', [loopsLink]);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.discardCompetency(0);

            expect(emitSpy).toHaveBeenCalledWith([]);
        });

        it('should not emit competencyLinksChange when discarding an unlinked competency', () => {
            // Recursion (index 1) has no matchedCourseCompetencyId and no matching link
            fixture.componentRef.setInput('competencyLinks', []);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            component.discardCompetency(1);

            expect(emitSpy).not.toHaveBeenCalled();
        });

        it('should unlink linked competencies when discarding multiple selected', () => {
            // Loops (index 0) is linked via id, Sorting (index 2) is linked via title
            const loopsLink = new CompetencyExerciseLink(
                Object.assign(new Competency(), { id: 1, title: 'Loops' }),
                fixture.componentRef.instance.exercise(),
                HIGH_COMPETENCY_LINK_WEIGHT,
            );
            const sortingLink = new CompetencyExerciseLink(
                Object.assign(new Competency(), { id: 5, title: 'Sorting' }),
                fixture.componentRef.instance.exercise(),
                LOW_COMPETENCY_LINK_WEIGHT,
            );
            const recursionLink = new CompetencyExerciseLink(
                Object.assign(new Competency(), { id: 9, title: 'Recursion' }),
                fixture.componentRef.instance.exercise(),
                MEDIUM_COMPETENCY_LINK_WEIGHT,
            );
            fixture.componentRef.setInput('competencyLinks', [loopsLink, sortingLink, recursionLink]);
            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            // Discard Loops (0) and Sorting (2), keep Recursion (1)
            component.selectedCompetencyIndices.set(new Set([0, 2]));
            component.discardSelectedCompetencies();

            expect(emitSpy).toHaveBeenCalledOnce();
            const emittedLinks = emitSpy.mock.calls[0][0] as CompetencyExerciseLink[];
            expect(emittedLinks).toHaveLength(1);
            expect(emittedLinks[0].competency?.title).toBe('Recursion');
        });

        it('should update linkedCompetencyTitles when a linked competency is discarded', () => {
            fixture.componentRef.setInput('competencyLinks', [
                new CompetencyExerciseLink(Object.assign(new Competency(), { id: 1, title: 'Loops' }), fixture.componentRef.instance.exercise(), HIGH_COMPETENCY_LINK_WEIGHT),
            ]);
            component.linkedCompetencyTitles.set(new Set(['loops']));

            component.discardCompetency(0);

            expect(component.linkedCompetencyTitles().has('loops')).toBeFalsy();
        });

        it('should apply only selected competencies', async () => {
            const mockCourseCompetency: CourseCompetency = Object.assign(new Competency(), {
                id: 1,
                title: 'Loops',
                taxonomy: CompetencyTaxonomy.APPLY,
            });
            vi.spyOn(competencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mockCourseCompetency] })) as any);

            const createSpy = vi.spyOn(competencyService, 'createFromHyperionChecklist').mockImplementation((comp: Competency) => {
                return of(new HttpResponse({ body: Object.assign(new Competency(), { ...comp, id: 99 }) })) as any;
            });

            const emitSpy = vi.spyOn(component.competencyLinksChange, 'emit');

            // Select only Loops (index 0) and Sorting (index 2), skip Recursion (index 1)
            component.selectedCompetencyIndices.set(new Set([0, 2]));
            component.applySelectedCompetencies();

            await new Promise<void>((resolve) => setTimeout(resolve));

            expect(competencyService.getAllForCourse).toHaveBeenCalledWith(courseId);

            // Verify create was called exactly once, for Sorting only (Loops matched an existing course competency)
            expect(createSpy).toHaveBeenCalledOnce();
            const createdPayload = createSpy.mock.calls[0][0] as Competency;
            expect(createdPayload.title).toBe('Sorting');
            expect(createdPayload.taxonomy).toBe(CompetencyTaxonomy.UNDERSTAND);
            // Recursion was not selected, so no create call for it
            const allCreatedTitles = createSpy.mock.calls.map((call: [Competency, number]) => call[0].title);
            expect(allCreatedTitles).not.toContain('Recursion');

            expect(emitSpy).toHaveBeenCalled();
            const emittedLinks = emitSpy.mock.calls[0][0] as CompetencyExerciseLink[];
            const titles = emittedLinks.map((l) => l.competency?.title).sort();
            expect(titles).toEqual(['Loops', 'Sorting']);
            // Recursion should NOT be in the emitted links
            expect(titles).not.toContain('Recursion');
        });

        it('should not apply when no competencies are selected', () => {
            const getAllSpy = vi.spyOn(competencyService, 'getAllForCourse');

            component.applySelectedCompetencies();

            expect(getAllSpy).not.toHaveBeenCalled();
        });

        it('should clear competency selection when full analyze is called', () => {
            component.selectedCompetencyIndices.set(new Set([0, 1]));
            vi.spyOn(apiService, 'analyzeChecklist').mockReturnValue(of(mockResponse) as any);

            component.analyze();

            expect(component.selectedCompetencyIndices().size).toBe(0);
        });

        it('should clear competency selection when competencies section is reanalyzed', () => {
            component.selectedCompetencyIndices.set(new Set([0, 1]));
            vi.spyOn(apiService, 'analyzeChecklistSection').mockReturnValue(of(mockResponseWithMultipleCompetencies) as any);

            component.reanalyzeSection('competencies');

            expect(component.selectedCompetencyIndices().size).toBe(0);
        });
    });
});
