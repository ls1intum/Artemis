import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

// Mock y-monaco to avoid needing the full Monaco API in tests. The component transitively imports the
// editable-instruction editor, which pulls in y-monaco's deep `monaco-editor/esm/...` import; that subpath
// escapes the `monaco-editor` alias in vitest.config and breaks dependency resolution. Stubbing the module
// here (mirrors programming-exercise-editable-instruction.component.spec.ts) avoids the import entirely.
vi.mock('y-monaco', () => ({
    // Use a real `function` (not an arrow) so the production code can invoke it with `new`.
    MonacoBinding: vi.fn(function (this: any) {
        this.destroy = vi.fn();
    }),
}));

import { MockComponent } from 'ng-mocks';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { setInputs } from 'app/foundation/util/set-inputs.util';
import { FileService } from 'app/foundation/service/file.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { Subject, Subscription, of, throwError } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { DiffReviewBannerComponent } from 'app/programming/shared/diff-review-banner/diff-review-banner.component';
import { ProgrammingExerciseProblemComponent } from 'app/programming/manage/update/update-components/problem/programming-exercise-problem.component';
import { ProgrammingExerciseEditableInstructionComponent } from 'app/programming/manage/instructions-editor/programming-exercise-editable-instruction.component';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { Course } from 'app/course/shared/entities/course.model';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { Competency, CompetencyExerciseLink, CompetencyLearningObjectLink } from 'app/atlas/shared/entities/competency.model';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { HyperionProblemStatementApi } from 'app/openapi/api/hyperion-problem-statement-api';
import { ProblemStatementGenerationResponse } from 'app/openapi/model/problem-statement-generation-response';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProblemStatementGenerationRequest } from 'app/openapi/model/problem-statement-generation-request';
import { ProblemStatementRefinementResponse } from 'app/openapi/model/problem-statement-refinement-response';
import { ChecklistPanelComponent } from 'app/hyperion/problem-statement/checklist-panel/checklist-panel.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { MODULE_FEATURE_HYPERION } from 'app/app.constants';
import { ProblemStatementAiOperationsHelper } from 'app/hyperion/problem-statement/problem-statement-ai-operations.helper';

/**
 * Typed view onto the private `currentAiOperationSubscription` field of the AI operations helper so the
 * spec can assert subscription teardown without a blanket `(component as any)` cast.
 */
type AiOpsInternalsOverrides = {
    currentAiOperationSubscription: Subscription | undefined;
};
type AiOpsInternals = Omit<ProblemStatementAiOperationsHelper, keyof AiOpsInternalsOverrides> & AiOpsInternalsOverrides;
const aiOpsInternals = (c: ProgrammingExerciseProblemComponent): AiOpsInternals => c.aiOps as unknown as AiOpsInternals;

/**
 * Typed accessor that overrides the `editableInstructions` viewChild signal with a stub for tests that
 * need a controllable editor instance. The viewChild is exposed as a callable signal, so the stub mirrors
 * that shape.
 */
type EditableInstructionsHolderOverrides = {
    editableInstructions: () => ProgrammingExerciseEditableInstructionComponent | undefined;
};
type EditableInstructionsHolder = Omit<ProgrammingExerciseProblemComponent, keyof EditableInstructionsHolderOverrides> & EditableInstructionsHolderOverrides;
const setEditableInstructions = (c: ProgrammingExerciseProblemComponent, stub: Partial<ProgrammingExerciseEditableInstructionComponent>): void => {
    (c as unknown as EditableInstructionsHolder).editableInstructions = () => stub as ProgrammingExerciseEditableInstructionComponent;
};

describe('ProgrammingExerciseProblemComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseProblemComponent>;
    let comp: ProgrammingExerciseProblemComponent;

    const route = {
        snapshot: { paramMap: convertToParamMap({ courseId: '1' }) },
        queryParams: of({}),
    } as ActivatedRoute;

    const mockHyperionApiService = {
        generateProblemStatement: vi.fn(),
        refineProblemStatementGlobally: vi.fn(),
        refineProblemStatementTargeted: vi.fn(),
        applyChecklistAction: vi.fn(),
    };

    const mockAlertService = {
        success: vi.fn(),
        info: vi.fn(),
        error: vi.fn(),
        warning: vi.fn(),
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: route },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: HyperionProblemStatementApi, useValue: mockHyperionApiService },
                { provide: AlertService, useValue: mockAlertService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(ProgrammingExerciseProblemComponent, {
                remove: { imports: [ProgrammingExerciseEditableInstructionComponent] },
                add: { imports: [MockComponent(ProgrammingExerciseEditableInstructionComponent)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ProgrammingExerciseProblemComponent);
        comp = fixture.componentInstance;

        fixture.componentRef.setInput('isEditFieldDisplayedRecord', {
            problemStatement: true,
            linkedCompetencies: true,
        });

        fixture.componentRef.setInput('programmingExercise', new ProgrammingExercise(undefined, undefined));
        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        fixture.componentRef.setInput('problemStatementLoaded', false);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.clearAllMocks();
    });

    it('binds the shared diff banner to the problem form state and callbacks', () => {
        fixture.componentRef.setInput('programmingExerciseCreationConfig', cloneWith(programmingExerciseCreationConfigMock, { templateParticipationResultLoaded: true }));
        fixture.componentRef.setInput('problemStatementLoaded', true);
        comp.showDiff.set(true);
        comp.allowSplitView.set(true);
        comp.addedLineCount.set(6);
        comp.removedLineCount.set(2);
        const revert = vi.spyOn(comp, 'revertAllChanges').mockImplementation(() => {});
        const done = vi.spyOn(comp, 'closeDiffView').mockImplementation(() => {});
        fixture.detectChanges();
        const banner = fixture.debugElement.query(By.directive(DiffReviewBannerComponent)).componentInstance as DiffReviewBannerComponent;
        expect(banner.actionsDisabled()).toBe(false);
        expect(banner.addedLineCount()).toBe(6);
        expect(banner.removedLineCount()).toBe(2);
        banner.allowSplitView.set(false);
        expect(comp.allowSplitView()).toBe(false);
        banner.revertRequested.emit();
        banner.doneRequested.emit();
        expect(revert).toHaveBeenCalledOnce();
        expect(done).toHaveBeenCalledOnce();
        comp.aiOps.isGeneratingOrRefining.set(true);
        fixture.detectChanges();
        expect(banner.actionsDisabled()).toBe(true);
    });

    it('should compare the problem statement with the template of the selected language', () => {
        const templates = { [ProgrammingLanguage.JAVA]: new Subject<string>(), [ProgrammingLanguage.PYTHON]: new Subject<string>() };
        vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockImplementation((language) => templates[language as keyof typeof templates]);
        const exercise = new ProgrammingExercise(undefined, undefined);
        // The update component writes the language and its template onto the same exercise object.
        const showTemplate = (language: ProgrammingLanguage, problemStatement: string) => {
            setInputs(fixture.componentRef, { programmingExercise: exercise, problemStatementLoaded: false });
            fixture.detectChanges();
            exercise.programmingLanguage = language;
            exercise.problemStatement = problemStatement;
            setInputs(fixture.componentRef, { problemStatementLoaded: true });
            fixture.detectChanges();
        };

        showTemplate(ProgrammingLanguage.JAVA, '# Java');
        showTemplate(ProgrammingLanguage.PYTHON, '# Python');
        templates[ProgrammingLanguage.PYTHON].next('# Python');
        // A late response for the previous language must not replace the template.
        templates[ProgrammingLanguage.JAVA].next('# Java');
        expect(comp.shouldShowGenerateButton()).toBe(true);

        comp.onInstructionChange('# Edited');
        expect(comp.shouldShowGenerateButton()).toBe(false);
    });

    it('should initialize and store exercise', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();

        const exercise = comp.programmingExercise();
        expect(exercise).toBeDefined();
    });

    it('should generate problem statement successfully', () => {
        const courseId = 42;
        const userPrompt = 'Create a Java exercise about binary search trees';
        const generatedText = '# Binary Search Trees\n\nImplement the required behavior.';

        const mockResponse: ProblemStatementGenerationResponse = {
            draftProblemStatement: generatedText,
        };

        const request: ProblemStatementGenerationRequest = {
            userPrompt: userPrompt,
        };

        // Set up the programming exercise with a course
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: courseId } as any;
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.generateProblemStatement.mockReturnValue(of(mockResponse));

        const applyGeneratedText = vi.fn(() => expect(comp.isGeneratingOrRefining()).toBe(true));
        setEditableInstructions(comp, { applyGeneratedText });
        const exerciseChangeSpy = vi.spyOn(comp.programmingExerciseChange, 'emit');
        comp.userPrompt.set(userPrompt);
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.generateProblemStatement).toHaveBeenCalledWith(courseId, request);
        expect(mockAlertService.success).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.generationSuccess');
        expect(applyGeneratedText).toHaveBeenCalledExactlyOnceWith(generatedText);
        expect(programmingExercise.problemStatement).toBe(generatedText);
        expect(comp.generationBrief()).toBe(userPrompt);
        expect(comp.userPrompt()).toBe('');
        expect(exerciseChangeSpy).toHaveBeenCalledWith(
            expect.objectContaining({ title: 'Binary Search Trees', packageName: 'de.tum.cit.aet.binarysearchtrees', problemStatement: generatedText }),
        );
        expect(exerciseChangeSpy.mock.calls[0][0]).not.toBe(programmingExercise);
    });

    it('should not generate when userPrompt is empty', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        comp.userPrompt.set('');
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.generateProblemStatement).not.toHaveBeenCalled();
    });

    it('should not generate when no course id', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        // No course set
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        comp.userPrompt.set('Test prompt');
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.generateProblemStatement).not.toHaveBeenCalled();
    });

    it('should handle generation error', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.generateProblemStatement.mockReturnValue(throwError(() => new Error('API error')));

        comp.userPrompt.set('Test prompt');
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.generationError');
        expect(comp.isGeneratingOrRefining()).toBe(false);
    });

    it('should handle empty generation response', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.generateProblemStatement.mockReturnValue(of({ draftProblemStatement: '' }));

        comp.userPrompt.set('Test prompt');
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.generationError');
    });

    it('should refine problem statement successfully', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original problem statement';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const mockResponse: ProblemStatementRefinementResponse = {
            refinedProblemStatement: 'Refined problem statement',
        };

        mockHyperionApiService.refineProblemStatementGlobally.mockReturnValue(of(mockResponse));

        comp.userPrompt.set('Improve clarity');
        comp.aiOps.refineProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.refineProblemStatementGlobally).toHaveBeenCalledWith(
            42,
            expect.objectContaining({ problemStatementText: 'Original problem statement', userPrompt: 'Improve clarity' }),
        );
        expect(comp.showDiff()).toBe(true);
        expect(mockAlertService.success).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.refinementSuccess');
        expect(comp.isGeneratingOrRefining()).toBe(false);
    });

    it('should revert refinement and close diff', () => {
        comp.showDiff.set(true);
        // Mock editableInstructions as a callable (signal/viewChild) returning the mock
        const mockEditableInstructions = {
            revertAll: vi.fn(),
            getCurrentContent: vi.fn().mockReturnValue('Reverted content'),
        };
        setEditableInstructions(comp, mockEditableInstructions);

        comp.revertAllChanges();

        expect(mockEditableInstructions.revertAll).toHaveBeenCalled();
        expect(comp.showDiff()).toBe(false);
    });

    it('should cancel generation and reset states', () => {
        comp.isGeneratingOrRefining.set(true);

        comp.cancelAiOperation();

        expect(comp.isGeneratingOrRefining()).toBe(false);
    });

    it('should store the statement that the editor reports and emit the exercise', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges();

        const emitSpy = vi.spyOn(comp.programmingExerciseChange, 'emit');

        comp.onInstructionChange('New problem statement');

        expect(emitSpy).toHaveBeenCalledWith(programmingExercise);
        expect(programmingExercise.problemStatement).toBe('New problem statement');
    });

    it('should handle competency links change', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const emitSpy = vi.spyOn(comp.programmingExerciseChange, 'emit');

        const mockLink = new CompetencyExerciseLink({ id: 1, title: 'Test' } as any, programmingExercise, 1);
        comp.onCompetencyLinksChange([mockLink]);

        expect(programmingExercise.competencyLinks).toHaveLength(1);
        expect(programmingExercise.competencyLinks![0]).toBeInstanceOf(CompetencyExerciseLink);
        expect(emitSpy).toHaveBeenCalled();
    });

    it('should run the competency links handler once per selection change (regression: infinite valueChange loop)', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges();

        const selection = fixture.debugElement.query(By.directive(CompetencySelectionComponent)).componentInstance as CompetencySelectionComponent;
        const competency = { id: 1, title: 'Test' } as Competency;
        selection.setCompetencyLinks([competency]);

        const handlerSpy = vi.spyOn(comp, 'onCompetencyLinksChange');
        const valueChangeSpy = vi.spyOn(selection.valueChange, 'emit');
        const refreshSpy = vi.spyOn(selection, 'refreshWithLinks');

        // a single user click on the High relevance option
        selection.setRelevance(new CompetencyLearningObjectLink(competency, 1), 1);

        expect(valueChangeSpy).toHaveBeenCalledOnce();
        expect(handlerSpy).toHaveBeenCalledOnce();
        expect(refreshSpy).toHaveBeenCalledOnce();
        expect(programmingExercise.competencyLinks).toHaveLength(1);
        expect(selection.selectedCompetencyLinks()?.[0].weight).toBe(1);
    });

    it('should handle handleProblemStatementAction for generate', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = ''; // Empty, should trigger generate
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const generateSpy = vi.spyOn(comp.aiOps, 'generateProblemStatement');

        comp.userPrompt.set('Test');
        comp.handleProblemStatementAction();

        expect(generateSpy).toHaveBeenCalled();
    });

    it('should handle handleProblemStatementAction for refine', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Existing problem statement'; // Non-empty, should trigger refine
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges(); // Trigger ngOnInit to set currentProblemStatement signal

        // Set templateLoaded so shouldShowGenerateButton returns false for non-template content
        comp.aiOps.templateLoaded.set(true);
        comp.aiOps.templateProblemStatement.set('Different template');

        const refineSpy = vi.spyOn(comp.aiOps, 'refineProblemStatement');

        comp.userPrompt.set('Improve this');
        comp.handleProblemStatementAction();

        expect(refineSpy).toHaveBeenCalled();
    });

    it('should return translated placeholder', () => {
        const translateService = TestBed.inject(TranslateService);
        translateService.instant = vi.fn().mockReturnValue('Translated placeholder');

        const result = comp.getTranslatedPlaceholder();

        expect(result).toBe('Translated placeholder');
        expect(translateService.instant).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.examplePlaceholder');
    });

    it('should accept refinement and apply changes', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.course = { id: 42 } as any;
        exercise.problemStatement = 'Original';
        fixture.componentRef.setInput('programmingExercise', exercise);

        // Mock editableInstructions to return refined content
        const mockEditable = { getCurrentContent: vi.fn().mockReturnValue('Refined content'), revertAll: vi.fn() };
        setEditableInstructions(comp, mockEditable);

        comp.showDiff.set(true);
        comp.closeDiffView();

        expect(comp.showDiff()).toBe(false);
        expect(exercise.problemStatement).toBe('Refined content');
    });

    it('should handle generate with existing non-empty problem statement', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.course = { id: 42 } as any;
        exercise.problemStatement = 'Existing statement';
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.detectChanges();

        // Set templateLoaded so shouldShowGenerateButton compares against template
        comp.aiOps.templateLoaded.set(true);
        comp.aiOps.templateProblemStatement.set('Different template');

        // shouldShowGenerateButton should be false for existing content that differs from template
        expect(comp.shouldShowGenerateButton()).toBe(false);
    });

    it('should handle inline refinement successfully', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original problem statement with content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const mockResponse: ProblemStatementRefinementResponse = {
            refinedProblemStatement: 'Refined problem statement',
        };

        mockHyperionApiService.refineProblemStatementTargeted.mockReturnValue(of(mockResponse));

        const event = {
            instruction: 'Improve this section',
            startLine: 1,
            endLine: 2,
            startColumn: 1,
            endColumn: 10,
        };

        comp.onInlineRefinement(event);

        expect(mockHyperionApiService.refineProblemStatementTargeted).toHaveBeenCalledWith(
            42,
            expect.objectContaining({
                problemStatementText: 'Original problem statement with content',
                instruction: 'Improve this section',
                startLine: 1,
                endLine: 2,
                startColumn: 1,
                endColumn: 10,
            }),
        );

        expect(comp.showDiff()).toBe(true);
        expect(mockAlertService.success).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.inlineRefinement.success');
    });

    it('should handle inline refinement error when no courseId', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.problemStatement = 'Some content';
        // No course set
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const event = {
            instruction: 'Improve this',
            startLine: 1,
            endLine: 2,
            startColumn: 1,
            endColumn: 10,
        };

        comp.onInlineRefinement(event);

        // Service returns silently with success: false when courseId is missing
        expect(mockHyperionApiService.refineProblemStatementTargeted).not.toHaveBeenCalled();
    });

    it('should handle inline refinement error when problem statement is empty', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = '   '; // Only whitespace
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const event = {
            instruction: 'Improve this',
            startLine: 1,
            endLine: 2,
            startColumn: 1,
            endColumn: 10,
        };

        comp.onInlineRefinement(event);

        // Component validates empty content before calling service
        expect(mockHyperionApiService.refineProblemStatementTargeted).not.toHaveBeenCalled();
    });

    it('should handle inline refinement API error', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.refineProblemStatementTargeted.mockReturnValue(throwError(() => new Error('API error')));

        const event = {
            instruction: 'Improve this',
            startLine: 1,
            endLine: 2,
            startColumn: 1,
            endColumn: 10,
        };

        comp.onInlineRefinement(event);

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.inlineRefinement.error');
        expect(comp.isGeneratingOrRefining()).toBe(false);
    });

    it('should handle inline refinement with empty response', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.refineProblemStatementTargeted.mockReturnValue(of({ refinedProblemStatement: '' }));

        const event = {
            instruction: 'Improve this',
            startLine: 1,
            endLine: 2,
            startColumn: 1,
            endColumn: 10,
        };

        comp.onInlineRefinement(event);

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.inlineRefinement.error');
    });

    it('should handle refinement with completely empty response', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const mockResponse: ProblemStatementRefinementResponse = { refinedProblemStatement: '' };

        mockHyperionApiService.refineProblemStatementGlobally.mockReturnValue(of(mockResponse));

        comp.userPrompt.set('Improve clarity');
        comp.aiOps.refineProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.refinementError');
    });

    it('should handle refinement error', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        mockHyperionApiService.refineProblemStatementGlobally.mockReturnValue(throwError(() => new Error('API error')));

        comp.userPrompt.set('Improve clarity');
        comp.aiOps.refineProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockAlertService.error).toHaveBeenCalledWith('artemisApp.programmingExercise.problemStatement.refinementError');
        expect(comp.isGeneratingOrRefining()).toBe(false);
    });

    it('should not refine when userPrompt is empty', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.course = { id: 42 } as any;
        programmingExercise.problemStatement = 'Original';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        comp.userPrompt.set('');
        comp.aiOps.refineProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.refineProblemStatementGlobally).not.toHaveBeenCalled();
    });

    it('should not refine when no courseId', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.problemStatement = 'Original';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        comp.userPrompt.set('Improve');
        comp.aiOps.refineProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.refineProblemStatementGlobally).not.toHaveBeenCalled();
    });

    it('should use exerciseGroup course id when course is not set', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.exerciseGroup = { exam: { course: { id: 99 } } } as any;
        fixture.componentRef.setInput('programmingExercise', programmingExercise);

        const mockResponse: ProblemStatementGenerationResponse = {
            draftProblemStatement: 'Generated statement',
        };

        mockHyperionApiService.generateProblemStatement.mockReturnValue(of(mockResponse));

        comp.userPrompt.set('Create exercise');
        comp.aiOps.generateProblemStatement(comp.programmingExercise(), comp.editableInstructions());

        expect(mockHyperionApiService.generateProblemStatement).toHaveBeenCalledWith(99, expect.any(Object));
    });

    it('should cancel active subscription on cancelAiOperation', () => {
        const mockSubscription = { unsubscribe: vi.fn() };
        aiOpsInternals(comp).currentAiOperationSubscription = mockSubscription as any;

        comp.cancelAiOperation();

        expect(mockSubscription.unsubscribe).toHaveBeenCalled();
        expect(aiOpsInternals(comp).currentAiOperationSubscription).toBeUndefined();
    });

    it('should unsubscribe on destroy', () => {
        const mockSubscription = { unsubscribe: vi.fn() };
        aiOpsInternals(comp).currentAiOperationSubscription = mockSubscription as any;

        comp.ngOnDestroy();

        expect(mockSubscription.unsubscribe).toHaveBeenCalled();
    });

    it('should show generate button when problem statement matches template', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.problemStatement = 'Template content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges();

        // Set the template to match the problem statement
        comp.aiOps.templateProblemStatement.set('Template content');
        comp.aiOps.templateLoaded.set(true);
        comp.aiOps.currentProblemStatement.set('Template content');

        expect(comp.shouldShowGenerateButton()).toBe(true);
    });

    it('should show refine button when problem statement differs from template', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.problemStatement = 'Custom content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges();

        comp.aiOps.templateProblemStatement.set('Template content');
        comp.aiOps.templateLoaded.set(true);
        comp.aiOps.currentProblemStatement.set('Custom content');

        expect(comp.shouldShowGenerateButton()).toBe(false);
    });

    it('should NOT show generate button when template loading fails and existing content is present', () => {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.problemStatement = 'Existing content';
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges();

        comp.aiOps.templateLoaded.set(false);
        comp.aiOps.currentProblemStatement.set('Existing content');

        expect(comp.shouldShowGenerateButton()).toBe(false);
    });

    it('should handle onInstructionChange', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        fixture.componentRef.setInput('programmingExercise', exercise);

        const programmingExerciseSpy = vi.spyOn(comp.programmingExerciseChange, 'emit');

        comp.onInstructionChange('Updated statement');

        expect(programmingExerciseSpy).toHaveBeenCalledOnce();
        expect(programmingExerciseSpy).toHaveBeenCalledWith(expect.objectContaining({ problemStatement: 'Updated statement' }));
        expect(exercise.problemStatement).toBe('Updated statement');
    });

    it('should delegate onChecklistActionDiffRequest to aiOps.applyChecklistActionDiff', () => {
        fixture.detectChanges();

        const applyChecklistSpy = vi.spyOn(comp.aiOps, 'applyChecklistActionDiff').mockImplementation(() => {});

        comp.onChecklistActionDiffRequest('Proposed content');

        expect(applyChecklistSpy).toHaveBeenCalledOnce();
        expect(applyChecklistSpy).toHaveBeenCalledWith('Proposed content', comp.editableInstructions());
    });

    describe('AI help', () => {
        const query = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLButtonElement | null;
        const byId = (id: string) => fixture.nativeElement.querySelector(`#${id}`) as HTMLButtonElement | null;
        const fold = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLElement | null;
        const editor = () =>
            fixture.debugElement.query(By.directive(MockComponent(ProgrammingExerciseEditableInstructionComponent)))
                .componentInstance as ProgrammingExerciseEditableInstructionComponent;
        const click = async (button: HTMLButtonElement | null) => {
            button!.click();
            await fixture.whenStable();
        };
        const render = async (
            statement = '',
            {
                hyperion = true,
                config = {},
                id,
                startsWithTemplate = false,
            }: { hyperion?: boolean; config?: Partial<ProgrammingExerciseCreationConfig>; id?: number; startsWithTemplate?: boolean } = {},
        ) => {
            vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation((feature) => hyperion && feature === MODULE_FEATURE_HYPERION);
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.id = id;
            exercise.course = { id: 42 } as Course;
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.problemStatement = statement;
            fixture.destroy();
            fixture = TestBed.createComponent(ProgrammingExerciseProblemComponent);
            comp = fixture.componentInstance;
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { problemStatement: true, linkedCompetencies: true });
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.componentRef.setInput(
                'programmingExerciseCreationConfig',
                cloneWith(programmingExerciseCreationConfigMock, { templateParticipationResultLoaded: true, ...config }),
            );
            fixture.componentRef.setInput('problemStatementLoaded', true);
            fixture.componentRef.setInput('startsWithTemplate', startsWithTemplate);
            document.body.appendChild(fixture.nativeElement);
            await fixture.whenStable();
            return exercise;
        };
        const startGeneration = async () => {
            const response = new Subject<ProblemStatementGenerationResponse>();
            mockHyperionApiService.generateProblemStatement.mockReturnValue(response);
            comp.userPrompt.set('A linked list');
            await fixture.whenStable();
            await click(query('problem-ai-submit'));
            return response;
        };

        it('shows the editor without AI fields until they are asked for', async () => {
            await render();
            expect(editor().aiActionsVisible()).toBe(false);
            expect(query('problem-ai-panel')).toBeNull();
            expect(byId('userPrompt')).toBeNull();
            expect(query('problem-ai-toggle')!.closest('.form-section-actions')).not.toBeNull();
            expect(query('problem-ai-toggle')!.getAttribute('aria-expanded')).toBe('false');
            await click(query('problem-ai-toggle'));
            expect(query('problem-ai-toggle')!.getAttribute('aria-expanded')).toBe('true');
            expect(byId('userPrompt')).not.toBeNull();
            expect(editor().aiActionsVisible()).toBe(true);
        });

        it('keeps the AI area open while a draft is written', async () => {
            await render();
            await click(query('problem-ai-toggle'));
            expect(byId('cancel-generation')).toBeNull();
            await startGeneration();
            expect(query('problem-ai-toggle')!.disabled).toBe(true);
            expect(byId('userPrompt')).not.toBeNull();
            await click(byId('cancel-generation'));
            expect(query('problem-ai-toggle')!.disabled).toBe(false);
            expect(query('problem-ai-panel')).not.toBeNull();
            expect(comp.userPrompt()).toBe('A linked list');
            expect(document.activeElement).toBe(byId('userPrompt'));
        });

        it.each([
            ['', 'draftPrompt', 'generateDraft'],
            ['Own text', 'refinePrompt', 'refine'],
        ])('asks for what the AI needs to know for the statement "%s"', async (statement, label, submit) => {
            await render(statement, { id: 1 });
            await click(query('problem-ai-toggle'));
            const prefix = 'artemisApp.programmingExercise.problemStatement.';
            expect(fixture.nativeElement.querySelector('label[for="userPrompt"]').textContent.trim()).toBe(prefix + label);
            expect(query('problem-ai-submit')!.textContent!.trim()).toBe(prefix + submit);
        });

        it('moves the focus to a suggestion that takes the place of the AI area', async () => {
            await render('Own text', { id: 1 });
            const response = new Subject<ProblemStatementRefinementResponse>();
            mockHyperionApiService.refineProblemStatementGlobally.mockReturnValue(response);
            await click(query('problem-ai-toggle'));
            comp.userPrompt.set('Shorter');
            await fixture.whenStable();
            query('problem-ai-submit')!.focus();
            await click(query('problem-ai-submit'));
            response.next({ refinedProblemStatement: 'Text' });
            response.complete();
            await fixture.whenStable();
            expect(document.activeElement).toBe(fixture.nativeElement.querySelector('jhi-diff-review-banner'));
        });

        it('leaves the focus where the user is working when a suggestion opens', async () => {
            await render('Own text', { id: 1 });
            const otherField = document.createElement('input');
            fixture.nativeElement.appendChild(otherField);
            otherField.focus();
            comp.showDiff.set(true);
            await fixture.whenStable();
            expect(fixture.nativeElement.querySelector('jhi-diff-review-banner')).not.toBeNull();
            expect(document.activeElement).toBe(otherField);
        });

        it.each([
            ['a new exercise is already the template', true, 0],
            ['an exercise that is imported from a file is compared with the template', false, 1],
        ])('loads no more templates than needed: the statement of %s', async (_case, startsWithTemplate, requests) => {
            const getTemplateFile = vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
            await render('# Template', { startsWithTemplate, config: { isImportFromFile: !startsWithTemplate } });
            expect(getTemplateFile).toHaveBeenCalledTimes(requests);
            expect(comp.shouldShowGenerateButton()).toBe(true);
            comp.onInstructionChange('Own text');
            expect(comp.shouldShowGenerateButton()).toBe(false);
        });

        it('sends the statement of the editor to the checklist after a suggestion was discarded', async () => {
            await render('Own text', { id: 1 });
            const applyAction = mockHyperionApiService.applyChecklistAction.mockReturnValue(of({ applied: true, updatedProblemStatement: 'Fixed text' }));
            const checklist = fixture.debugElement.query(By.directive(ChecklistPanelComponent)).componentInstance as ChecklistPanelComponent;
            const issue = { category: 'CLARITY', severity: 'HIGH', description: 'Unclear' } as const;
            checklist.fixQualityIssue(issue, 0);
            await fixture.whenStable();
            expect(comp.showDiff()).toBe(true);
            await click(query('revert-diff'));
            expect(comp.showDiff()).toBe(false);

            checklist.fixQualityIssue(issue, 0);
            expect(applyAction).toHaveBeenCalledTimes(2);
            expect(applyAction.mock.calls[1][1].problemStatementMarkdown).toBe('Own text');
        });

        it('closes an open suggestion when the template of another language is loaded', async () => {
            await render('# Java template', { startsWithTemplate: true });
            comp.showDiff.set(true);
            await fixture.whenStable();
            fixture.componentRef.setInput('problemStatementLoaded', false);
            await fixture.whenStable();
            fixture.componentRef.setInput('problemStatementLoaded', true);
            await fixture.whenStable();
            expect(comp.showDiff()).toBe(false);
        });

        it('opens the AI area for a request that is running', async () => {
            await render('Statement', { id: 1 });
            comp.isGeneratingOrRefining.set(true);
            await fixture.whenStable();
            expect(byId('cancel-generation')).not.toBeNull();
            expect(query('problem-ai-toggle')!.disabled).toBe(true);
        });

        it('keeps the typed prompt when the AI area is closed', async () => {
            await render();
            await click(query('problem-ai-toggle'));
            const prompt = byId('userPrompt') as unknown as HTMLTextAreaElement;
            prompt.value = 'A linked list';
            prompt.dispatchEvent(new Event('input'));
            await click(query('problem-ai-close'));
            expect(query('problem-ai-panel')).toBeNull();
            expect(document.activeElement).toBe(query('problem-ai-toggle'));
            await click(query('problem-ai-toggle'));
            expect((byId('userPrompt') as unknown as HTMLTextAreaElement).value).toBe('A linked list');
        });

        it('shows a suggestion instead of the AI area', async () => {
            await render('Statement', { id: 1 });
            await click(query('problem-ai-toggle'));
            comp.showDiff.set(true);
            await fixture.whenStable();
            expect(fixture.debugElement.query(By.directive(DiffReviewBannerComponent))).not.toBeNull();
            expect(query('problem-ai-panel')).toBeNull();
            await click(query('problem-ai-toggle'));
            expect(query('problem-ai-panel')).not.toBeNull();
        });

        it.each([
            ['', 'draftWithAi'],
            ['Own text', 'refineWithAi'],
        ])('names the button after what it does with the statement "%s"', async (statement, key) => {
            await render(statement, { id: 1 });
            expect(query('problem-ai-toggle')!.textContent).toContain(`artemisApp.programmingExercise.problemStatement.${key}`);
        });

        it('offers a draft for the template of every language, and a refinement once it is changed', async () => {
            const exercise = await render('# Java template', { startsWithTemplate: true });
            const label = () => query('problem-ai-toggle')!.textContent;
            expect(label()).toContain('draftWithAi');
            fixture.componentRef.setInput('problemStatementLoaded', false);
            await fixture.whenStable();
            exercise.programmingLanguage = ProgrammingLanguage.PYTHON;
            exercise.problemStatement = '# Python template';
            fixture.componentRef.setInput('problemStatementLoaded', true);
            await fixture.whenStable();
            expect(label()).toContain('draftWithAi');
            comp.onInstructionChange('# Python template with a task');
            await fixture.whenStable();
            expect(label()).toContain('refineWithAi');
        });

        it('offers no AI button without the module', async () => {
            await render('', { hyperion: false });
            expect(editor()).toBeDefined();
            expect(query('problem-ai-toggle')).toBeNull();
            expect(query('problem-ai-panel')).toBeNull();
            expect(fold('instructor-checklist-fold')).toBeNull();
        });

        it('offers no AI button for the preview of an imported exercise, which cannot be edited', async () => {
            await render('Statement', { config: { isImportFromExistingExercise: true } });
            expect(query('problem-ai-toggle')).toBeNull();
            expect(fold('instructor-checklist-fold')).not.toBeNull();
        });

        it('has the checklist in a closed fold below the editor', async () => {
            await render();
            const checklist = fold('instructor-checklist-fold')!;
            expect(checklist.querySelector('[aria-expanded]')!.getAttribute('aria-expanded')).toBe('false');
            expect(checklist.querySelector('[data-testid="analyze-button"]')).not.toBeNull();
            expect(checklist.textContent).toContain('artemisApp.programmingExercise.instructorChecklist.notAnalyzed');
            expect(byId('field_problemStatement')!.compareDocumentPosition(checklist)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
        });

        it('says how many competencies are linked, and has no fold for a course without competencies', async () => {
            await render();
            const competencies = () => fold('competencies-fold')!;
            const summary = () =>
                fixture.debugElement
                    .queryAll(By.directive(FormFoldComponent))
                    .find(({ nativeElement }) => nativeElement === competencies())!
                    .componentInstance.summary();
            expect(competencies().hidden).toBe(true);
            const picker = fixture.debugElement.query(By.directive(CompetencySelectionComponent)).componentInstance as CompetencySelectionComponent;
            const translate = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            const competency = { id: 1, title: 'Lists' } as Competency;
            picker.setCompetencyLinks([competency]);
            await fixture.whenStable();
            expect(competencies().hidden).toBe(false);
            picker.setRelevance(new CompetencyLearningObjectLink(competency, 1), 1);
            await fixture.whenStable();
            expect(summary()).toContain('artemisApp.exercise.form.folds.linked');
            expect(translate).toHaveBeenCalledWith('artemisApp.exercise.form.folds.linked', { count: 1 });
        });
    });
});
