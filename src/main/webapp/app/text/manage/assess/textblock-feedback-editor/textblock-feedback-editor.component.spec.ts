import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { TextBlockFeedbackEditorComponent } from 'app/text/manage/assess/textblock-feedback-editor/text-block-feedback-editor.component';
import { Feedback, FeedbackCorrectionErrorType, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { TextBlock, TextBlockType } from 'app/text/shared/entities/text-block.model';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { MockProvider } from 'ng-mocks';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { ChangeDetectorRef, signal } from '@angular/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TextAssessmentEventType } from 'app/text/shared/entities/text-assesment-event.model';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { provideHttpClient } from '@angular/common/http';
import { AssessmentCorrectionRoundBadgeComponent } from 'app/assessment/manage/unreferenced-feedback-detail/assessment-correction-round-badge/assessment-correction-round-badge.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MenuHarness } from '@angular/aria/menu/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';

/**
 * Test suite for TextBlockFeedbackEditorComponent.
 * Tests component creation, feedback editing, delete button behavior,
 * keyboard events, grading instruction links, and assessment event tracking.
 */
describe('TextBlockFeedbackEditorComponent', () => {
    let component: TextBlockFeedbackEditorComponent;
    let fixture: ComponentFixture<TextBlockFeedbackEditorComponent>;
    let compiled: any;

    const textBlock = { id: '1' } as TextBlock;

    /**
     * Re-applies the current (mutated) feedback to the signal input under a fresh object identity and runs
     * change detection. Mutating the object held by a signal input in place does not notify the signal in
     * Angular's zoneless reactivity model, so dependent template branches (e.g. the dismiss/confirm @if) would
     * otherwise not re-render. Cloning preserves the mutated state while changing the reference.
     */
    function reapplyFeedback(): void {
        const feedback = component.feedback();
        const clone: Feedback = Object.assign(Object.create(Object.getPrototypeOf(feedback)), feedback);
        fixture.componentRef.setInput('feedback', clone);
        fixture.changeDetectorRef.detectChanges();
    }

    function pressEscapeInFeedback(): void {
        const textarea = compiled.querySelector('textarea.unified-feedback-detail-input') as HTMLTextAreaElement;
        textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    }

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FaIconComponent, TextBlockFeedbackEditorComponent, AssessmentCorrectionRoundBadgeComponent],
            providers: [
                MockProvider(ChangeDetectorRef),
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                LocalStorageService,
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ id: 123 }) },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideTranslateService(),
            ],
        }).compileComponents();
    });

    beforeEach(() => {
        fixture = TestBed.createComponent(TextBlockFeedbackEditorComponent);
        component = fixture.componentInstance;
        const feedback = Feedback.forText(textBlock);
        fixture.componentRef.setInput('textBlock', textBlock);
        fixture.componentRef.setInput('feedback', feedback);
        compiled = fixture.debugElement.nativeElement;
        fixture.detectChanges();
    });

    it('keeps title editing connected to the text-block feedback', async () => {
        const changes = vi.fn();
        component.feedbackChange.subscribe(changes);
        await fixture.whenStable();
        const title = compiled.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;

        title.value = 'Tutor title';
        title.dispatchEvent(new Event('input'));
        await fixture.whenStable();

        expect(component.feedback().text).toBe('Tutor title');
        expect(changes).toHaveBeenCalledWith(component.feedback());
        expect(compiled.querySelector('jhi-points-input')).not.toBeNull();
    });

    it('keeps a title without a description a title after saving and reloading', async () => {
        await fixture.whenStable();
        const title = compiled.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;

        title.value = 'Tutor title';
        title.dispatchEvent(new Event('input'));
        await fixture.whenStable();

        const reloaded = Feedback.fromServerResponse(JSON.parse(JSON.stringify(component.feedback())));
        expect(reloaded.detailText).toBe('');
        expect(Feedback.isTextTitle(reloaded)).toBe(true);
    });

    it('should create', () => {
        expect(component).toBeTruthy();

        const textarea = compiled.querySelector('textarea');
        expect(textarea).toBeTruthy();

        const input = compiled.querySelector('input');
        expect(input).toBeTruthy();
    });

    it('offers the two-step delete action for both empty and populated assessment feedback', () => {
        for (const [credits, detailText] of [
            [0, ''],
            [1, ''],
            [1, 'Tutor comment'],
            [0, 'Tutor comment'],
        ] as const) {
            component.feedback().credits = credits;
            component.feedback().detailText = detailText;
            reapplyFeedback();
            expect(compiled.querySelector('[data-testid="delete-feedback"] button')).not.toBeNull();
        }
    });

    it('should call escKeyup when keyEvent', () => {
        component.feedback().credits = 0;
        component.feedback().detailText = '';
        vi.spyOn(component, 'escKeyup');
        const event = new KeyboardEvent('keydown', {
            key: 'Esc',
            bubbles: true,
        });
        const textarea = fixture.nativeElement.querySelector('textarea');
        textarea.dispatchEvent(event);
        fixture.changeDetectorRef.detectChanges();
        expect(component.escKeyup).toHaveBeenCalledOnce();
    });

    it('removes a new, empty feedback when Escape is pressed', () => {
        const close = vi.fn();
        component.onClose.subscribe(close);

        pressEscapeInFeedback();

        expect(close).toHaveBeenCalledOnce();
    });

    it('only arms the delete confirmation when Escape is pressed on a feedback with content', () => {
        component.feedback().detailText = 'Tutor comment';
        reapplyFeedback();
        const close = vi.fn();
        component.onClose.subscribe(close);

        pressEscapeInFeedback();
        fixture.detectChanges();

        expect(close).not.toHaveBeenCalled();
        const deleteButton = compiled.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement;
        expect(deleteButton.querySelector(`[data-icon="${faTimes.iconName}"]`)).not.toBeNull();
        deleteButton.click();
        expect(close).toHaveBeenCalledOnce();
    });

    it('keeps the feedback until the tutor clicks the delete control twice', () => {
        component.feedback().credits = 1;
        reapplyFeedback();
        const close = vi.fn();
        component.onClose.subscribe(close);
        (compiled.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement).click();
        expect(close).not.toHaveBeenCalled();
        fixture.detectChanges();
        (compiled.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement).click();
        expect(close).toHaveBeenCalledOnce();
    });

    it('should name the linked criterion when feedback is associated with grading instruction', () => {
        component.feedback().gradingInstruction = new GradingInstruction();
        fixture.changeDetectorRef.detectChanges();
        const linkIcon = compiled.querySelector('[data-testid="linked-criterion"]');
        expect(linkIcon).toBeTruthy();
    });

    it('should not name a criterion when feedback is not associated with grading instruction', () => {
        component.feedback().gradingInstruction = undefined;
        fixture.changeDetectorRef.detectChanges();
        const linkIcon = compiled.querySelector('[data-testid="linked-criterion"]');
        expect(linkIcon).toBeFalsy();
    });

    it('should send assessment event on dismiss button click', () => {
        component.feedback().type = FeedbackType.MANUAL;
        component.textBlock().type = TextBlockType.MANUAL;
        //@ts-ignore
        const sendAssessmentEvent = vi.spyOn<any, any>(component.textAssessmentAnalytics, 'sendAssessmentEvent');
        component.dismiss();
        fixture.changeDetectorRef.detectChanges();
        expect(sendAssessmentEvent).toHaveBeenCalledWith(TextAssessmentEventType.DELETE_FEEDBACK, FeedbackType.MANUAL, TextBlockType.MANUAL);
    });

    it('hands the score accuracy of the course to the points rounding of the feedback card', () => {
        fixture.componentRef.setInput('course', { accuracyOfScores: 2 });
        fixture.detectChanges();

        const card = fixture.debugElement.query(By.directive(UnifiedFeedbackComponent)).componentInstance as UnifiedFeedbackComponent;
        expect(card.scoreAccuracy()).toBe(2);
    });

    it('should set correctionStatus of the feedback to undefined when the score changes', () => {
        // given
        component.feedback().correctionStatus = FeedbackCorrectionErrorType.UNNECESSARY_FEEDBACK;

        // when
        component.onScoreChange();

        // then
        expect(component.feedback().correctionStatus).toBeUndefined();
    });

    it('should set correctionStatus of the feedback to undefined on connection of feedback with the grading instruction', () => {
        // given
        component.feedback().correctionStatus = FeedbackCorrectionErrorType.MISSING_GRADING_INSTRUCTION;
        //@ts-ignore
        vi.spyOn(component.structuredGradingCriterionService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockReturnValue(true);

        // when
        const mockEvent = { preventDefault: vi.fn(), dataTransfer: { getData: vi.fn().mockReturnValue('{"id":1,"credits":1}') } } as unknown as Event;
        component.connectFeedbackWithInstruction(mockEvent);

        // then
        expect(component.feedback().correctionStatus).toBeUndefined();
    });

    it('should send assessment event and rewrite the prefix on the first edit of an accepted suggestion', () => {
        const feedback = Feedback.forText(textBlock);
        feedback.text = 'FeedbackSuggestion:accepted:Test';
        fixture.componentRef.setInput('feedback', feedback);
        fixture.changeDetectorRef.detectChanges();
        //@ts-ignore
        const typeSpy = vi.spyOn(component.textAssessmentAnalytics, 'sendAssessmentEvent');

        component.didChange();

        expect(typeSpy).toHaveBeenCalledOnce();
        expect(component.feedback().text).toBe('FeedbackSuggestion:adapted:Test');
    });

    it('should not send another assessment event on later edits of an already-adapted suggestion', () => {
        const feedback = Feedback.forText(textBlock);
        feedback.text = 'FeedbackSuggestion:accepted:Test';
        fixture.componentRef.setInput('feedback', feedback);
        fixture.changeDetectorRef.detectChanges();
        //@ts-ignore
        const typeSpy = vi.spyOn(component.textAssessmentAnalytics, 'sendAssessmentEvent');

        component.didChange();
        component.didChange();

        expect(typeSpy).toHaveBeenCalledOnce();
    });

    it('should transition an accepted suggestion via connectFeedbackWithInstruction and send the assessment event once', () => {
        const feedback = Feedback.forText(textBlock);
        feedback.text = 'FeedbackSuggestion:accepted:Test';
        fixture.componentRef.setInput('feedback', feedback);
        fixture.changeDetectorRef.detectChanges();
        //@ts-ignore
        vi.spyOn(component.structuredGradingCriterionService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockReturnValue(true);
        //@ts-ignore
        const typeSpy = vi.spyOn(component.textAssessmentAnalytics, 'sendAssessmentEvent');
        const mockEvent = { preventDefault: vi.fn(), dataTransfer: { getData: vi.fn().mockReturnValue('{"id":1,"credits":1}') } } as unknown as Event;

        component.connectFeedbackWithInstruction(mockEvent);

        expect(typeSpy).toHaveBeenCalledOnce();
        expect(component.feedback().text).toBe('FeedbackSuggestion:adapted:Test');
    });

    it('should not send assessment event if feedback text is unchanged', () => {
        component.feedback().text = 'Unchanged text';
        //@ts-ignore
        const typeSpy = vi.spyOn(component.textAssessmentAnalytics, 'sendAssessmentEvent');
        component.didChange();
        expect(typeSpy).not.toHaveBeenCalled();
    });

    it('should render the grading instruction dropdown next to the feedback detail when criteria exist', () => {
        const criterion = { id: 1, title: 'Correctness', structuredGradingInstructions: [{ id: 2, credits: 1 } as GradingInstruction] } as GradingCriterion;
        fixture.componentRef.setInput('criteria', [criterion]);
        fixture.detectChanges();

        expect(compiled.querySelector('.unified-feedback-detail-row [data-testid="feedback-instruction-menu"]')).toBeTruthy();
    });

    it('should name each criterion group of the instruction menu, so equal instructions of different criteria stay distinguishable', async () => {
        const instruction = (id: number) => ({ id, credits: 1, instructionDescription: 'Correct' }) as GradingInstruction;
        fixture.componentRef.setInput('criteria', [
            { id: 1, title: 'Correctness', structuredGradingInstructions: [instruction(2)] } as GradingCriterion,
            { id: 3, structuredGradingInstructions: [instruction(4)] } as GradingCriterion,
        ]);
        fixture.detectChanges();

        (compiled.querySelector('[data-testid="feedback-instruction-menu"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        const menu = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MenuHarness);

        expect(await menu.getItems()).toHaveLength(2);
        const groups = Array.from(document.querySelectorAll('tumaet-ui-menu [data-testid="feedback-instruction-group"]'));
        expect(groups.map((group) => [group.getAttribute('role'), group.getAttribute('aria-label')])).toEqual([
            ['group', 'Correctness'],
            ['group', 'artemisApp.textAssessment.feedbackEditor.noTitle'],
        ]);
        expect(groups.map((group) => group.querySelectorAll('[tumAetUiMenuItem]').length)).toEqual([1, 1]);
    });

    it('should not wrap the instructions of a single criterion in a named group', async () => {
        fixture.componentRef.setInput('criteria', [
            { id: 1, title: 'Correctness', structuredGradingInstructions: [{ id: 2, credits: 1 } as GradingInstruction] } as GradingCriterion,
        ]);
        fixture.detectChanges();

        (compiled.querySelector('[data-testid="feedback-instruction-menu"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        const menu = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MenuHarness);

        expect(await menu.getItems()).toHaveLength(1);
        expect(document.querySelectorAll('tumaet-ui-menu [role="group"]')).toHaveLength(0);
    });

    it('should update the assessment when a grading instruction is chosen from the menu', () => {
        const instruction = { id: 2, credits: 1 } as GradingInstruction;
        const changeSpy = vi.spyOn(component.feedbackChange, 'emit');

        component.updateAssessmentWithDropdown(instruction);

        expect(changeSpy).toHaveBeenCalledOnce();
        expect(component.feedback().gradingInstruction).toEqual(instruction);
        expect(component.feedback().credits).toBe(1);
        expect(component.feedback().correctionStatus).toBeUndefined();
    });

    it('should not link an instruction from the menu once its usage limit is reached', async () => {
        const exhausted = { id: 2, credits: 1, usageCount: 1, instructionDescription: 'Used up' } as GradingInstruction;
        const available = { id: 3, credits: 2, instructionDescription: 'Still free' } as GradingInstruction;
        // The assessment already applies the exhausted instruction once, elsewhere
        TestBed.inject(GradingInstructionSelectionService).register({
            appliedInstructionIds: signal<ReadonlySet<number>>(new Set([2])),
            appliedInstructionCounts: signal<ReadonlyMap<number, number>>(new Map([[2, 1]])),
            removableInstructionIds: signal<ReadonlySet<number>>(new Set()),
            applyInstruction: vi.fn(),
            unapplyOneInstruction: vi.fn(),
            unapplyInstruction: vi.fn(),
        });
        fixture.componentRef.setInput('criteria', [{ id: 1, title: 'Correctness', structuredGradingInstructions: [exhausted, available] } as GradingCriterion]);
        fixture.detectChanges();
        const changeSpy = vi.spyOn(component.feedbackChange, 'emit');

        (compiled.querySelector('[data-testid="feedback-instruction-menu"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MenuHarness);
        const [exhaustedItem, availableItem] = Array.from(document.querySelectorAll<HTMLElement>('tumaet-ui-menu [tumAetUiMenuItem]'));
        expect(exhaustedItem.getAttribute('aria-disabled')).toBe('true');
        expect(availableItem.getAttribute('aria-disabled')).not.toBe('true');

        exhaustedItem.click();
        component.updateAssessmentWithDropdown(exhausted);

        expect(component.feedback().gradingInstruction).toBeUndefined();
        expect(changeSpy).not.toHaveBeenCalled();

        // A feedback that already carries the instruction keeps it selectable, since relinking it adds no application
        component.feedback().gradingInstruction = exhausted;
        reapplyFeedback();
        component.updateAssessmentWithDropdown(exhausted);
        expect(changeSpy).toHaveBeenCalledOnce();
    });

    it('should colour a grading instruction by its credits', () => {
        expect(component.getInstrColour({ credits: 1 } as GradingInstruction)).toBe('var(--sgi-assessment-layout-positive-background)');
        expect(component.getInstrColour({ credits: 0 } as GradingInstruction)).toBe('var(--sgi-assessment-layout-zero-background)');
        expect(component.getInstrColour({ credits: -1 } as GradingInstruction)).toBe('var(--sgi-assessment-layout-negative-background)');
        // an instruction without a usable credit value keeps the default colour
        expect(component.getInstrColour({ credits: undefined } as unknown as GradingInstruction)).toBeUndefined();
    });
});
