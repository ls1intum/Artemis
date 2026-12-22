import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { UnifiedFeedbackComponent } from './unified-feedback.component';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import {
    FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_IDENTIFIER,
    Feedback,
    FeedbackType,
    NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER,
    STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER,
} from 'app/assessment/shared/entities/feedback.model';
import { By } from '@angular/platform-browser';
import { GradingInstructionLinkIconComponent } from 'app/shared-ui/grading-instruction-link-icon/grading-instruction-link-icon.component';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FeedbackSuggestionBadgeComponent } from 'app/exercise/feedback/feedback-suggestion-badge/feedback-suggestion-badge.component';
import { vi } from 'vitest';
import { faInfo } from '@fortawesome/free-solid-svg-icons/faInfo';
import { faMinus } from '@fortawesome/free-solid-svg-icons/faMinus';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTrashAlt } from '@fortawesome/free-solid-svg-icons/faTrashAlt';
import { typeIntoInputNumber } from 'test/helpers/input-number-test-helpers';

describe('UnifiedFeedbackComponent', () => {
    let component: UnifiedFeedbackComponent;
    let fixture: ComponentFixture<UnifiedFeedbackComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [UnifiedFeedbackComponent],
            providers: [provideTranslateService()],
        }).compileComponents();

        const translateService = TestBed.inject(TranslateService);
        translateService.setTranslation('en', {
            artemisApp: { assessment: { detail: { points: { one: '{{points}} Point', many: '{{points}} Points' } } } },
        });
        translateService.use('en');

        fixture = TestBed.createComponent(UnifiedFeedbackComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    });

    it('offers the shared instruction action only on editable assessment cards', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        TestBed.inject(GradingInstructionSelectionService).toggleArmedInstruction({ id: 1, credits: 0, gradingScale: '', instructionDescription: '', feedback: '' });
        fixture.detectChanges();
        const applied = vi.fn();
        component.applyInstruction.subscribe(applied);
        (fixture.nativeElement.querySelector('.assessment-apply-instruction') as HTMLButtonElement).click();
        expect(applied).toHaveBeenCalledOnce();
        fixture.componentRef.setInput('readOnly', true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.assessment-apply-instruction')).toBeNull();
    });

    it('requires two clicks to delete an assessment card', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.detectChanges();
        const deleted = vi.fn();
        component.onDelete.subscribe(deleted);
        const button = fixture.nativeElement.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement;
        expect(button.querySelector(`[data-icon="${faTrashAlt.iconName}"]`)).not.toBeNull();
        button.click();
        fixture.detectChanges();
        expect(deleted).not.toHaveBeenCalled();
        expect(button.querySelector(`[data-icon="${faTimes.iconName}"]`)).not.toBeNull();
        expect(button.getAttribute('aria-label')).toBe(component.dismissConfirmTooltip());
        button.click();
        expect(deleted).toHaveBeenCalledOnce();
    });

    it('marks a missing comment in the assessment textarea and labels it', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { type: FeedbackType.MANUAL_UNREFERENCED } as Feedback);
        component.feedbackCredits.set(1);
        fixture.detectChanges();
        const detail = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        expect(component.isDetailMissing()).toBe(true);
        expect(detail.getAttribute('aria-invalid')).toBe('true');
        expect(detail.classList).toContain('unified-feedback-detail-input-missing');
        expect(detail.labels?.[0]?.textContent).toContain('artemisApp.assessment.detail.feedback');
        expect(fixture.nativeElement.querySelector('.unified-feedback').classList).toContain('unified-feedback--success');
        component.feedbackCredits.set(-1);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback').classList).toContain('unified-feedback--danger');
    });

    it('uses horizontal step buttons for the points of an assessment card', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        await settle();
        expect(fixture.nativeElement.querySelector('.tumaet-ui-input-number-horizontal')).not.toBeNull();
    });

    it('keeps title and comment editing in the shared assessment layout', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { type: FeedbackType.MANUAL_UNREFERENCED } as Feedback);
        fixture.componentRef.setInput('feedbackTitle', 'Original title');
        fixture.componentRef.setInput('feedbackDetail', 'Original comment');
        const titles: (string | undefined)[] = [];
        const comments: (string | undefined)[] = [];
        component.feedbackTitle.subscribe((title) => titles.push(title));
        component.feedbackDetail.subscribe((comment) => comments.push(comment));
        fixture.detectChanges();
        await fixture.whenStable();

        const title = fixture.nativeElement.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;
        const detail = fixture.nativeElement.querySelector('.unified-feedback-detail-input') as HTMLTextAreaElement;
        expect(title.labels?.[0]?.textContent).toContain('artemisApp.assessment.detail.title');
        title.value = 'Edited title';
        title.dispatchEvent(new Event('input'));
        detail.value = 'Edited comment';
        detail.dispatchEvent(new Event('input'));
        await fixture.whenStable();

        expect(titles).toContain('Edited title');
        expect(comments).toContain('Edited comment');
        expect(fixture.nativeElement.querySelector('jhi-points-input')).not.toBeNull();
    });

    it('shows linked criteria and forwards unlinking without losing the stored title', async () => {
        const feedback = {
            text: 'Stored title',
            credits: 2,
            gradingInstruction: { id: 1, credits: 2, gradingScale: 'Good documentation', instructionDescription: 'When documentation is complete', feedback: 'Document the code' },
        } as Feedback;
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', feedback);
        fixture.componentRef.setInput('feedbackTitle', feedback.text);
        fixture.componentRef.setInput('feedbackCredits', 2);
        const unlinked = vi.fn();
        component.instructionUnlinked.subscribe(unlinked);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(fixture.nativeElement.querySelector('.unified-feedback-title-input')).toBeNull();
        // The instruction description is markdown, which renders asynchronously.
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.textContent).toContain('When documentation is complete');
        });
        expect(fixture.nativeElement.textContent).toContain('Document the code');
        expect(fixture.nativeElement.querySelector('.unified-feedback-points').textContent.trim()).toBe('+2');
        fixture.debugElement.query(By.directive(GradingInstructionLinkIconComponent)).componentInstance.removeLink();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(unlinked).toHaveBeenCalledOnce();
        expect(feedback.text).toBe('Stored title');
        expect(fixture.nativeElement.querySelector('.unified-feedback-title-input').value).toBe('Stored title');
        expect(fixture.nativeElement.querySelector('jhi-points-input')).not.toBeNull();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should have default values', () => {
        expect(component.feedbackContent()).toBe('');
        expect(component.points()).toBe(0);
        expect(component.type()).toBeUndefined();
        expect(component.title()).toBeUndefined();
        expect(component.reference()).toBeUndefined();
    });

    it('should have editable-mode defaults', () => {
        expect(component.editable()).toBe(false);
        expect(component.readOnly()).toBe(false);
        expect(component.feedbackTitle()).toBeUndefined();
        expect(component.feedbackDetail()).toBeUndefined();
        expect(component.feedbackCredits()).toBe(0);
    });

    it('should infer needs_revision type by default when points = 0', () => {
        expect(component.inferredType()).toBe('needs_revision');
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
        expect(component.inferredAlertClass()).toBe('unified-feedback--info');
    });

    it('should return correct alert class for default needs_revision type', () => {
        expect(component.inferredAlertClass()).toBe('unified-feedback--info');
    });

    it('should infer correct type when points > 0', () => {
        fixture.componentRef.setInput('points', 5);
        fixture.detectChanges();
        expect(component.inferredType()).toBe('correct');
        expect(component.inferredAlertClass()).toBe('unified-feedback--success');
    });

    it('should infer non_compliant type when points < 0', () => {
        fixture.componentRef.setInput('points', -1);
        fixture.detectChanges();
        expect(component.inferredType()).toBe('non_compliant');
        expect(component.inferredAlertClass()).toBe('unified-feedback--danger');
    });

    it('should prefer explicit type over inferred from points', () => {
        fixture.componentRef.setInput('points', 0);
        fixture.componentRef.setInput('type', 'correct');
        fixture.detectChanges();
        expect(component.inferredType()).toBe('correct');
        expect(component.inferredAlertClass()).toBe('unified-feedback--success');
    });

    it('should use explicit title when provided', () => {
        fixture.componentRef.setInput('title', 'Explicit Title');
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('Explicit Title');
    });

    it('should use feedback.text as title only when detailText also exists', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', { text: 'Title', detailText: 'Description' } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('Title');
    });

    it('should fall back to default title when feedback.text is plain text without detailText', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', { text: 'Feedback Text' } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
    });

    it('should infer title from assessmentsNames when feedback has referenceId and mapping exists', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('points', 0);
        fixture.componentRef.setInput('feedback', { referenceId: 42 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 42: { type: 'Model', name: 'Class Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('Model: Class Diagram');
    });

    it('should fall back to default title when no feedback text or mapping', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', {} as any);
        fixture.componentRef.setInput('assessmentsNames', undefined as any);
        fixture.componentRef.setInput('points', 0);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
        fixture.componentRef.setInput('points', 2);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.positive');
    });

    it('should use explicit reference when provided', () => {
        fixture.componentRef.setInput('reference', 'Explicit Ref');
        fixture.detectChanges();
        expect(component.inferredReference()).toBe('Explicit Ref');
    });

    it('should repeat the reference as a tooltip unless the consumer turns it off and it fits', () => {
        fixture.componentRef.setInput('reference', 'Lines 7-11');
        fixture.detectChanges();
        const chip = () => fixture.debugElement.query(By.css('.unified-feedback-reference-text')).injector.get(TumAetUiTooltipDirective);
        expect(chip().content()).toBe('Lines 7-11');

        fixture.componentRef.setInput('referenceTooltip', false);
        fixture.detectChanges();
        expect(chip().content()).toBe('');

        // A narrow card cuts the reference off, so the tooltip repeats it after all
        component.referenceTruncated.set(true);
        fixture.detectChanges();
        expect(chip().content()).toBe('Lines 7-11');
    });

    it('should repeat a read-only title as a tooltip only once it is cut off', () => {
        fixture.componentRef.setInput('title', 'Loop never ends');
        fixture.detectChanges();
        const title = () => fixture.debugElement.query(By.css('.unified-feedback-title')).injector.get(TumAetUiTooltipDirective);
        expect(title().content()).toBe('');

        component.titleTruncated.set(true);
        fixture.detectChanges();
        expect(title().content()).toBe('Loop never ends');
    });

    it('should infer reference from assessmentsNames mapping', () => {
        fixture.componentRef.setInput('reference', undefined);
        fixture.componentRef.setInput('feedback', { referenceId: 7 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 7: { type: 'Model', name: 'ER Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredReference()).toBe('Model ER Diagram');
    });

    it('should infer reference from feedback.reference when mapping missing', () => {
        fixture.componentRef.setInput('reference', undefined);
        fixture.componentRef.setInput('assessmentsNames', undefined as any);
        fixture.componentRef.setInput('feedback', { reference: 'line 12' } as any);
        fixture.detectChanges();
        expect(component.inferredReference()).toBe('line 12');
    });

    it('should render reference section only when showReference and inferredReference are truthy', () => {
        fixture.componentRef.setInput('reference', 'Shown Ref');
        fixture.componentRef.setInput('showReference', true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback-reference-text')?.textContent).toContain('Shown Ref');

        fixture.componentRef.setInput('showReference', false);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback-reference-text')).toBeNull();
    });

    it('should render points and feedback content', () => {
        fixture.componentRef.setInput('points', 3);
        fixture.componentRef.setInput('feedbackContent', '<p>Hello</p>');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback-points')?.textContent).toContain('3');
        expect(fixture.nativeElement.querySelector('.unified-feedback-text')?.innerHTML).toContain('<p>Hello</p>');
    });

    it('should render the read-only points pill as a signed number without a "Point(s)" word, colored by sign', () => {
        fixture.componentRef.setInput('points', 3);
        fixture.detectChanges();
        let pill = fixture.nativeElement.querySelector('.unified-feedback-points') as HTMLElement;
        expect(pill.textContent?.trim()).toBe('+3');
        expect(pill.classList).toContain('unified-feedback-points--positive');

        fixture.componentRef.setInput('points', -2);
        fixture.detectChanges();
        pill = fixture.nativeElement.querySelector('.unified-feedback-points') as HTMLElement;
        expect(pill.textContent?.trim()).toBe('-2');
        expect(pill.classList).toContain('unified-feedback-points--negative');

        fixture.componentRef.setInput('points', 0);
        fixture.detectChanges();
        pill = fixture.nativeElement.querySelector('.unified-feedback-points') as HTMLElement;
        expect(pill.textContent?.trim()).toBe('0');
        expect(pill.classList).toContain('unified-feedback-points--neutral');
    });

    it('should render a subsequent-feedback indicator next to the read-only points pill when the feedback is subsequent', () => {
        fixture.componentRef.setInput('points', -1);
        fixture.componentRef.setInput('feedback', { isSubsequent: true } as Feedback);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback-subsequent-icon')).toBeTruthy();

        fixture.componentRef.setInput('feedback', { isSubsequent: false } as Feedback);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.unified-feedback-subsequent-icon')).toBeNull();
    });

    it('should wrap the type icon in a circular icon badge', () => {
        fixture.detectChanges();
        const badge = fixture.nativeElement.querySelector('.unified-feedback-icon-badge');
        expect(badge).toBeTruthy();
        expect(badge.querySelector('fa-icon')).toBeTruthy();
    });

    it('should strip the accepted-suggestion prefix from the Athena suggestion title', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', { text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check` } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('Missing null check');
    });

    it('should show the default title for a suggestion whose title the assessor cleared', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', { text: FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER, detailText: 'Good start.' } as Feedback);
        fixture.componentRef.setInput('points', 2.5);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.positive');
    });

    it.each([true, false])('preserves the stored suggestion title and hides it only in assessment layout (%s)', (assessmentLayout) => {
        const feedback = { text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Old title`, gradingInstruction: { feedback: 'Criterion comment' } } as Feedback;
        fixture.componentRef.setInput('assessmentLayout', assessmentLayout);
        fixture.componentRef.setInput('feedback', feedback);
        fixture.detectChanges();

        expect(component.inferredTitle()).toBe(assessmentLayout ? '' : 'Old title');
        expect(fixture.nativeElement.querySelector('.unified-feedback-title')?.textContent ?? '').toBe(assessmentLayout ? '' : 'Old title');
        expect(feedback.text).toBe(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Old title`);
    });

    it('should strip the internal identifier from a non-graded feedback suggestion title', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', {
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Consider extracting a helper method`,
            detailText: 'It would improve readability.',
        } as Feedback);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('Consider extracting a helper method');
    });

    it('should strip the internal identifier from a static code analysis feedback title', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('feedback', {
            type: FeedbackType.AUTOMATIC,
            text: `${STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER}BAD_PRACTICE`,
            detailText: 'Avoid this pattern.',
        } as Feedback);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('BAD_PRACTICE');
    });

    it('should fall back to default title when mapping is present but id missing', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('points', 0);
        fixture.componentRef.setInput('feedback', { referenceId: 999 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 42: { type: 'Model', name: 'Class Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
    });

    it('should fall back to default title for modeling feedback with text but no detailText, even when assessmentsNames maps the referenceId', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('points', 0);
        fixture.componentRef.setInput('feedback', { text: 'Instructor comment', referenceId: 42 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 42: { type: 'Model', name: 'Class Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
    });

    it('should fall back to default title for modeling feedback with text but no detailText, even when referenceId not in assessmentsNames mapping', () => {
        fixture.componentRef.setInput('title', undefined);
        fixture.componentRef.setInput('points', 0);
        fixture.componentRef.setInput('feedback', { text: 'Instructor comment', referenceId: 999 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 42: { type: 'Model', name: 'Class Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredTitle()).toBe('artemisApp.feedback.type.feedback');
    });

    it('should return undefined inferredReference when no mapping and no feedback.reference', () => {
        fixture.componentRef.setInput('reference', undefined);
        fixture.componentRef.setInput('showReference', true);
        fixture.componentRef.setInput('feedback', { referenceId: 5 } as any);
        fixture.componentRef.setInput('assessmentsNames', { 42: { type: 'Model', name: 'Class Diagram' } } as any);
        fixture.detectChanges();
        expect(component.inferredReference()).toBeUndefined();
        expect(fixture.nativeElement.querySelector('.unified-feedback-reference-text')).toBeNull();
    });

    it('should expose unified-feedback--info for needs_revision', () => {
        fixture.componentRef.setInput('type', 'needs_revision');
        fixture.detectChanges();
        expect(component.inferredType()).toBe('needs_revision');
        expect(component.inferredAlertClass()).toBe('unified-feedback--info');
        const root = fixture.nativeElement.querySelector('.unified-feedback');
        expect(root.classList.contains('unified-feedback--info')).toBeTruthy();
    });

    it('should expose the faInfo icon for needs_revision (0 points), matching the Apollon legend', () => {
        fixture.componentRef.setInput('type', 'needs_revision');
        fixture.detectChanges();
        expect(component.inferredIcon()).toBe(faInfo);
    });

    it('should expose unified-feedback--neutral for not_attempted', () => {
        fixture.componentRef.setInput('type', 'not_attempted');
        fixture.detectChanges();
        expect(component.inferredType()).toBe('not_attempted');
        expect(component.inferredAlertClass()).toBe('unified-feedback--neutral');
    });

    it('should expose the faMinus icon for not_attempted', () => {
        fixture.componentRef.setInput('type', 'not_attempted');
        fixture.detectChanges();
        expect(component.inferredIcon()).toBe(faMinus);
    });

    it('should expose unified-feedback--danger for non_compliant', () => {
        fixture.componentRef.setInput('type', 'non_compliant');
        fixture.detectChanges();
        expect(component.inferredType()).toBe('non_compliant');
        expect(component.inferredAlertClass()).toBe('unified-feedback--danger');
    });

    it('should infer type from feedbackCredits when editable, ignoring the points input', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('points', 5); // must be ignored in editable mode
        component.feedbackCredits.set(-2);
        fixture.detectChanges();
        expect(component.inferredType()).toBe('non_compliant');
        expect(component.inferredAlertClass()).toBe('unified-feedback--danger');

        component.feedbackCredits.set(3);
        fixture.detectChanges();
        expect(component.inferredType()).toBe('correct');
        expect(component.inferredAlertClass()).toBe('unified-feedback--success');
    });

    it.each([
        [1, 0.4, /^\+0[.,]4$/],
        [4, 0.0004, /^\+0[.,]0004$/],
        [5, 0.00004, /^\+0[.,]00004$/],
        [1, 0.00004, /^\+0[.,]00004$/],
        [1, 0.3, /^\+0[.,]3$/],
        [1, 0.1234567, /^\+0[.,]1234567$/],
        [1, 1e-7, /^\+0[.,]0000001$/],
        [1, 0.1, /^\+0[.,]1$/],
    ])('shows the credits that the course keeps in the assessment pill (accuracy %s)', (scoreAccuracy, points, expected) => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('scoreAccuracy', scoreAccuracy);
        fixture.componentRef.setInput('points', points);
        fixture.detectChanges();
        expect(component.pointsLabel()).toMatch(expected);
    });

    /** An editable card that shows an accepted suggestion, as the assessment page renders it. */
    async function renderAcceptedSuggestion(): Promise<void> {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        const acceptedTitle = `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`;
        fixture.componentRef.setInput('feedback', { type: FeedbackType.MANUAL_UNREFERENCED, text: acceptedTitle } as Feedback);
        fixture.componentRef.setInput('feedbackTitle', acceptedTitle);
        await settle();
    }

    function suggestionBadgeText(): string | undefined {
        return fixture.debugElement.query(By.directive(FeedbackSuggestionBadgeComponent))?.componentInstance.feedbackText();
    }

    it('should show the title without the suggestion prefix and mark an accepted suggestion as adapted on title edit', async () => {
        await renderAcceptedSuggestion();
        const title = fixture.nativeElement.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;
        expect(title.value).toBe('Missing null check');

        title.value = 'Null check is missing';
        title.dispatchEvent(new Event('input'));
        await settle();

        expect(component.feedbackTitle()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Null check is missing`);
        expect(title.value).toBe('Null check is missing');
        expect(suggestionBadgeText()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Null check is missing`);
    });

    it('should leave a cleared suggestion title empty and show the default for its points as placeholder', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`);
        component.feedbackCredits.set(0);
        fixture.detectChanges();

        component.onTitleInput('');
        component.onCreditsChange(2.5);

        expect(component.feedbackTitle()).toBe(FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER);
        expect(component.defaultTitlePlaceholder()).toBe('artemisApp.feedback.type.positive');
    });

    it('should leave the empty title of a regular feedback empty once it gets a description', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(undefined);
        component.feedbackCredits.set(0);
        fixture.detectChanges();

        component.onDetailChange('The loop never terminates.');
        expect(component.feedbackTitle()).toBeUndefined();
    });

    it('should mark an accepted suggestion as adapted when only the description is edited', async () => {
        await renderAcceptedSuggestion();
        const detail = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;

        detail.value = 'More context about the issue';
        detail.dispatchEvent(new Event('input'));
        await settle();

        expect(component.feedbackDetail()).toBe('More context about the issue');
        expect(component.feedbackTitle()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
        expect(suggestionBadgeText()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
    });

    it('should mark an accepted suggestion as adapted when only the score is edited', async () => {
        await renderAcceptedSuggestion();

        typeIntoInputNumber(creditsInputElement(), '2');
        await settle();

        expect(component.feedbackCredits()).toBe(2);
        expect(creditsInputElement().value).toBe('2');
        expect(component.feedbackTitle()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
        expect(suggestionBadgeText()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
    });

    it.each([
        [`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`, `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`],
        ['Missing null check', 'Missing null check'],
    ])('should tell the host about a removed grading instruction and turn the title %s into %s', (title, expectedTitle) => {
        const feedback = { credits: 2, text: title, gradingInstruction: { id: 3, feedback: 'Fixed rubric text', credits: 2 } } as any;
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', feedback);
        component.feedbackTitle.set(title);
        fixture.detectChanges();
        const unlinked = vi.fn();
        component.instructionUnlinked.subscribe(unlinked);

        fixture.debugElement.query(By.directive(GradingInstructionLinkIconComponent)).componentInstance.removeLink();

        expect(feedback.gradingInstruction).toBeUndefined();
        expect(component.feedbackTitle()).toBe(expectedTitle);
        expect(unlinked).toHaveBeenCalledOnce();
    });

    it('should not touch a non-suggestion title when editing', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set('Encapsulation broken');
        fixture.detectChanges();

        component.onCreditsChange(2);
        component.onDetailChange('Some detail');
        component.onTitleInput('Encapsulation is broken');

        expect(component.feedbackTitle()).toBe('Encapsulation is broken');
    });

    /**
     * A model value reaches the inner input of the points input after two microtasks, one for the `ngModel` of the
     * template and one for the `ngModel` inside the points input, so every render settles twice.
     */
    async function settle(): Promise<void> {
        for (let round = 0; round < 2; round++) {
            fixture.detectChanges();
            await fixture.whenStable();
        }
        fixture.detectChanges();
    }

    function creditsInputElement(): HTMLInputElement {
        return fixture.nativeElement.querySelector('[data-testid="unified-feedback-points-input"] input') as HTMLInputElement;
    }

    function pressArrow(key: 'ArrowUp' | 'ArrowDown'): void {
        creditsInputElement().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    }

    function leaveCreditsInput(): void {
        creditsInputElement().dispatchEvent(new Event('focusout', { bubbles: true }));
    }

    it('should step the credits up and down by half a point with the arrow keys', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(1);
        await settle();

        pressArrow('ArrowUp');
        expect(component.feedbackCredits()).toBe(1.5);

        pressArrow('ArrowDown');
        expect(component.feedbackCredits()).toBe(1);
    });

    it.each([
        ['200', 100],
        ['-200', -100],
        ['100.5', 100],
    ])('should bring typed credits of %s into the bounds when the field is left', async (typed, expected) => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), typed);
        await settle();

        expect(component.feedbackCredits()).toBe(expected);
        expect(creditsInputElement().value).toBe(String(expected));
    });

    it('should bring typed credits into the bounds when Enter is pressed', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '200', { leave: false });
        creditsInputElement().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));

        expect(component.feedbackCredits()).toBe(100);
    });

    it('should stop stepping the credits at the bounds', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(100);
        await settle();

        pressArrow('ArrowUp');
        expect(component.feedbackCredits()).toBe(100);

        component.feedbackCredits.set(-100);
        await settle();
        pressArrow('ArrowDown');
        expect(component.feedbackCredits()).toBe(-100);
    });

    it('should step an off-grid typed value to the next half point in the direction of travel without leaving the field', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '1.3', { leave: false });
        pressArrow('ArrowUp');
        expect(component.feedbackCredits()).toBe(1.5);

        typeIntoInputNumber(creditsInputElement(), '1.3', { leave: false });
        pressArrow('ArrowDown');
        expect(component.feedbackCredits()).toBe(1);

        typeIntoInputNumber(creditsInputElement(), '-1.3', { leave: false });
        pressArrow('ArrowUp');
        expect(component.feedbackCredits()).toBe(-1);
        typeIntoInputNumber(creditsInputElement(), '-1.3', { leave: false });
        pressArrow('ArrowDown');
        expect(component.feedbackCredits()).toBe(-1.5);
    });

    it('should step the credits below zero because negative credits are valid', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        await settle();

        pressArrow('ArrowDown');
        expect(component.feedbackCredits()).toBe(-0.5);
    });

    it('should keep a typed value that is off the half-point step instead of snapping it', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '0.4', { leave: false });
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(0.4);
        expect(creditsInputElement().value).toBe('0.4');

        typeIntoInputNumber(creditsInputElement(), '0.2');
        await settle();
        expect(component.feedbackCredits()).toBe(0.2);

        typeIntoInputNumber(creditsInputElement(), '-0.3');
        await settle();
        expect(component.feedbackCredits()).toBe(-0.3);
        expect(creditsInputElement().value).toBe('-0.3');
    });

    it.each([
        [1, '0.26', 0.3],
        [1, '0.24', 0.2],
        [1, '0.4', 0.4],
        [1, '-0.4', -0.4],
        [1, '-0.25', -0.3],
        [1, '-0.04', 0],
        [3, '0.1236', 0.124],
        [4, '0.12346', 0.1235],
        [5, '0.123456', 0.12346],
        [5, '-0.123455', -0.12346],
        [2, '0.26', 0.26],
        [2, '0.264', 0.26],
        [0, '2.6', 3],
        [undefined, '0.26', 0.26],
        [undefined, '0.42', 0.42],
        [undefined, '0.5', 0.5],
        [undefined, '0.12345', 0.12345],
    ])('should round typed credits to the score accuracy %s of the course: %s becomes %s', async (accuracy, typed, expected) => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', accuracy);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), typed, { leave: false });
        // Not rounded while typing: this would fight the caret.
        expect(component.feedbackCredits()).toBe(Number(typed));
        // The model reaches the field while the user types, so a rounding back to the previous model value must still be written to it.
        await settle();

        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(expected);
        expect(creditsInputElement().value).toBe(String(expected));
    });

    it('should step in whole points when the course rounds to whole points', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 0);
        component.feedbackCredits.set(1);
        await settle();

        pressArrow('ArrowDown');
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(0);
        expect(creditsInputElement().value).toBe('0');

        pressArrow('ArrowDown');
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(-1);

        pressArrow('ArrowUp');
        pressArrow('ArrowUp');
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(1);
        expect(Object.is(component.feedbackCredits(), -0)).toBe(false);
    });

    it('should show the rounded value again when rounding lands on the value the model already held', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(1.5);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '1.54', { leave: false });
        await settle();
        expect(component.feedbackCredits()).toBe(1.54);

        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(1.5);
        expect(creditsInputElement().value).toBe('1.5');
    });

    it('should round typed credits when Enter is pressed', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(0);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '0.26', { leave: false });
        creditsInputElement().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));

        expect(component.feedbackCredits()).toBe(0.3);
    });

    it('should keep a stored credit with more decimal places than the course keeps when the field is left without a change', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(0.00004);
        await settle();

        leaveCreditsInput();
        creditsInputElement().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
        await settle();

        expect(component.feedbackCredits()).toBe(0.00004);
    });

    it('should show a stored credit with more decimal places than the course keeps in full', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(0.12346);
        await settle();

        expect(creditsInputElement().value).toBe('0.12346');
    });

    it('should round again after a later edit of a stored credit', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('scoreAccuracy', 1);
        component.feedbackCredits.set(0.00004);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '0.26', { leave: false });
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(0.3);

        // the commit consumed the edit, so a second visit of the field leaves the value alone
        component.feedbackCredits.set(0.26);
        leaveCreditsInput();
        await settle();
        expect(component.feedbackCredits()).toBe(0.26);
    });

    it('should not step the credits when read-only or linked to a grading instruction', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('readOnly', true);
        component.feedbackCredits.set(1);
        await settle();

        expect(creditsInputElement().disabled).toBe(true);

        fixture.componentRef.setInput('readOnly', false);
        fixture.componentRef.setInput('feedback', { credits: 1, gradingInstruction: { feedback: 'Fixed rubric text', credits: 1 } } as any);
        await settle();

        // A linked instruction fixes the points, so the card shows them instead of the points input.
        expect(creditsInputElement()).toBeNull();
        expect(fixture.nativeElement.querySelector('.unified-feedback-points').textContent.trim()).toBe('+1');
    });

    it('should stay adapted once already adapted, even if a later edit happens to match the original wording', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
        fixture.detectChanges();

        component.onTitleInput('Missing null check');

        expect(component.feedbackTitle()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
    });

    it('should feed the live feedbackTitle into the suggestion badge, reflecting the adapted state within the same session (regression test for the pre-fix object-identity staleness bug)', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check` } as any);
        component.feedbackTitle.set(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`);
        fixture.detectChanges();

        let badge = fixture.debugElement.query(By.directive(FeedbackSuggestionBadgeComponent));
        expect(badge.componentInstance.feedbackText()).toBe(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`);

        component.onCreditsChange(3);
        fixture.detectChanges();

        badge = fixture.debugElement.query(By.directive(FeedbackSuggestionBadgeComponent));
        expect(badge.componentInstance.feedbackText()).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`);
    });

    it('should not add a prefix when editing a plain (non-suggestion) title', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(undefined);
        fixture.detectChanges();
        expect(component.displayTitle()).toBe('');

        component.onTitleInput('Encapsulation broken');
        expect(component.feedbackTitle()).toBe('Encapsulation broken');
    });

    it('should expose the auto-derived label as a placeholder for the title input', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(2);
        fixture.detectChanges();
        expect(component.defaultTitlePlaceholder()).toBe('artemisApp.feedback.type.positive');
    });

    it('should allow dismissal without confirmation only when credits are 0, detail text is empty, and title is empty', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(true);

        component.feedbackDetail.set('Some text');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(false);

        component.feedbackDetail.set('');
        component.feedbackCredits.set(1);
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(false);

        component.feedbackCredits.set(0);
        component.feedbackTitle.set('Encapsulation broken');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(false);
    });

    it('should treat undefined feedbackCredits as 0 when checking dismissal without confirmation', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(undefined as unknown as number);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(true);
    });

    it('should require confirmation to dismiss a zero-credit grading-instruction feedback even without free-form text', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { gradingInstruction: { id: 1, credits: 0, feedback: 'Rubric text' } } as Feedback);
        component.feedbackCredits.set(0);
        component.feedbackDetail.set('');
        component.feedbackTitle.set('');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(false);
    });

    it('should require confirmation to dismiss a persisted zero-credit feedback even without free-form text', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { id: 1 } as Feedback);
        component.feedbackCredits.set(0);
        component.feedbackDetail.set('');
        component.feedbackTitle.set('');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(false);
    });

    it('should not mark the detail as missing for unreferenced rubric-only feedback with no free-form comment', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { gradingInstruction: { id: 1, credits: 1, feedback: 'Rubric text' } } as Feedback);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        expect(component.isDetailMissing()).toBe(false);
    });

    it('should mark the detail as missing for unreferenced feedback with no grading instruction and no free-form comment', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', {} as Feedback);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        expect(component.isDetailMissing()).toBe(true);
    });

    it('should reflect a grading instruction assigned in place after render, not just on a new feedback object', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        const feedback = {} as Feedback;
        fixture.componentRef.setInput('feedback', feedback);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        expect(component.canDismissWithoutConfirm()).toBe(true);
        expect(component.isDetailMissing()).toBe(true);

        // Simulate the drag-and-drop / rubric-dropdown paths, which mutate the existing feedback object in place.
        feedback.gradingInstruction = { id: 1, credits: 0, feedback: 'Rubric text', gradingScale: 'good', instructionDescription: 'description of instruction', usageCount: 0 };
        fixture.detectChanges();

        expect(component.canDismissWithoutConfirm()).toBe(false);
        expect(component.isDetailMissing()).toBe(false);
    });

    it('should emit onDelete directly when dismissal needs no confirmation', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(0);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        const emitSpy = vi.fn();
        component.onDelete.subscribe(emitSpy);

        component.toggleDeleteConfirm();

        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should only arm the inline delete confirmation when the feedback has content', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackDetail.set('Tutor comment');
        fixture.detectChanges();
        const emitSpy = vi.fn();
        component.onDelete.subscribe(emitSpy);

        component.toggleDeleteConfirm();
        fixture.detectChanges();

        expect(emitSpy).not.toHaveBeenCalled();
        const button = fixture.nativeElement.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement;
        expect(button.querySelector(`[data-icon="${faTimes.iconName}"]`)).not.toBeNull();
        expect(button.getAttribute('aria-label')).toBe(component.dismissConfirmTooltip());
        button.click();
        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should not remove a read-only feedback when dismissal is requested', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('readOnly', true);
        component.feedbackCredits.set(0);
        component.feedbackDetail.set('');
        fixture.detectChanges();
        const emitSpy = vi.fn();
        component.onDelete.subscribe(emitSpy);

        component.toggleDeleteConfirm();

        expect(emitSpy).not.toHaveBeenCalled();
    });

    it('should emit onDelete when handleDeleteConfirmed is called', () => {
        const emitSpy = vi.fn();
        component.onDelete.subscribe(emitSpy);

        component.handleDeleteConfirmed();

        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should clear feedbackCredits to undefined immediately when the points field is emptied, without leaving the field', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(1);
        await settle();

        const pointsInput = creditsInputElement();
        pointsInput.value = '';
        pointsInput.dispatchEvent(new Event('input', { bubbles: true }));
        fixture.detectChanges();

        expect(component.feedbackCredits()).toBeUndefined();
    });

    it('should accept a comma as decimal separator in the points field', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(1);
        await settle();

        typeIntoInputNumber(creditsInputElement(), '2,5');
        await settle();

        expect(component.feedbackCredits()).toBe(2.5);
    });

    it('should increment and decrement the points via the step buttons', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackCredits.set(1);
        await settle();

        const increment = fixture.nativeElement.querySelector('.tumaet-ui-input-number-increment') as HTMLButtonElement;
        const decrement = fixture.nativeElement.querySelector('.tumaet-ui-input-number-decrement') as HTMLButtonElement;
        expect(increment).toBeTruthy();
        expect(decrement).toBeTruthy();

        increment.click();
        expect(component.feedbackCredits()).toBe(1.5);

        decrement.click();
        decrement.click();
        expect(component.feedbackCredits()).toBe(0.5);
    });

    it('should cap the title input at 100 characters, matching Apollon', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.detectChanges();
        await fixture.whenStable();

        const titleInput = fixture.nativeElement.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;
        expect(titleInput.maxLength).toBe(100);
    });

    it('should cap the description input at 500 characters and show how many are used', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackDetail.set('Missing an interface');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const detailInput = fixture.nativeElement.querySelector('.unified-feedback-detail-input') as HTMLTextAreaElement;
        expect(detailInput.maxLength).toBe(500);
        expect(fixture.nativeElement.querySelector('.unified-feedback-detail-counter').textContent.trim()).toBe('20/500');
    });

    it('should show the default title for the current points as placeholder while the title is empty', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(undefined);
        component.feedbackCredits.set(-1);
        fixture.detectChanges();
        expect(component.defaultTitlePlaceholder()).toBe('artemisApp.feedback.type.needsRevision');

        // e.g. a dropped grading instruction sets the points from outside the points field
        component.feedbackCredits.set(2);
        fixture.detectChanges();
        expect(component.defaultTitlePlaceholder()).toBe('artemisApp.feedback.type.positive');
        expect(component.feedbackTitle()).toBeUndefined();
    });

    /** Binds a feedback as a reopened assessment does: its stored title and points. */
    const openSaved = (title: string, credits: number): Feedback => {
        const saved = { text: title, credits } as Feedback;
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', saved);
        component.feedbackTitle.set(title);
        component.feedbackCredits.set(credits);
        fixture.detectChanges();
        return saved;
    };

    it('should keep a saved title that reads like a default title when the points change', () => {
        openSaved('artemisApp.feedback.type.positive', 2);

        component.onCreditsChange(-1);
        fixture.detectChanges();
        expect(component.feedbackTitle()).toBe('artemisApp.feedback.type.positive');
    });

    it('should keep a typed title when only the points change', () => {
        openSaved('artemisApp.feedback.type.positive', 2);

        component.onTitleInput('Good interface');
        component.onCreditsChange(-1);
        fixture.detectChanges();
        expect(component.feedbackTitle()).toBe('Good interface');
    });

    it('should let the placeholder of a cleared title follow the points', () => {
        openSaved('Good interface', 2);

        component.onTitleInput('');
        component.onCreditsChange(-1);
        fixture.detectChanges();
        expect(component.feedbackTitle()).toBe('');
        expect(component.defaultTitlePlaceholder()).toBe('artemisApp.feedback.type.needsRevision');
    });

    it('should cut a title and description that bypass the input limits, but keep an older description that exceeds them', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.detectChanges();

        component.onTitleInput('t'.repeat(101));
        expect(component.feedbackTitle()).toHaveLength(100);
        component.onDetailChange('d'.repeat(501));
        expect(component.feedbackDetail()).toHaveLength(500);

        component.feedbackDetail.set('d'.repeat(600));
        component.onDetailChange('d'.repeat(599));
        expect(component.feedbackDetail()).toHaveLength(599);
    });

    it('should not rewrite an untouched suggestion whose own title matches a default title', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}artemisApp.feedback.type.feedback`);
        component.feedbackCredits.set(3);
        fixture.detectChanges();

        expect(component.feedbackTitle()).toBe(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}artemisApp.feedback.type.feedback`);
    });

    it('should not flag a missing description on a referenced feedback', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { reference: 'file:src/Main.java_line:3' } as Feedback);
        component.feedbackDetail.set(undefined);
        fixture.detectChanges();
        expect(component.isDetailMissing()).toBe(false);
    });

    describe('linked criterion chip', () => {
        const linkedFeedback = () =>
            ({ credits: 2, text: 'Visibility', gradingInstruction: { id: 7, instructionDescription: 'Uses modifiers', feedback: 'Fixed rubric text', credits: 2 } }) as any;
        const chip = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="linked-criterion"]');

        beforeEach(() => {
            const criterion = { title: 'Encapsulation', structuredGradingInstructions: [{ id: 7 }] } as GradingCriterion;
            TestBed.inject(GradingInstructionSelectionService).setCriteria([criterion]);
            fixture.componentRef.setInput('assessmentLayout', true);
            fixture.componentRef.setInput('editable', true);
        });

        it('should name the criterion of the linked instruction', () => {
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            expect(component.linkedCriterionTitle()).toBe('Encapsulation');
            expect(chip()?.textContent).toContain('Encapsulation');
            expect(chip()?.querySelector('.unified-feedback-criterion-suffix')?.textContent).toContain('artemisApp.assessment.linkedCriterionSuffix');
        });

        it('should arm the deletion, not the unlinking of the criterion, when the dismiss shortcut is used', () => {
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            component.toggleDeleteConfirm();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('[data-testid="delete-feedback"] button').getAttribute('aria-label')).toBe(component.dismissConfirmTooltip());
            expect(fixture.nativeElement.querySelector('jhi-grading-instruction-link-icon [data-icon="link"]')).not.toBeNull();
        });

        it('should not repeat the criterion as the title of the card while the chip names it', () => {
            fixture.componentRef.setInput('title', 'Encapsulation');
            fixture.componentRef.setInput('titleEditable', false);
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();
            expect(chip()).not.toBeNull();
            expect(fixture.nativeElement.querySelector('.unified-feedback-title')).toBeNull();

            // A collapsed card has no chip, so its title names the criterion
            fixture.componentRef.setInput('editable', false);
            fixture.detectChanges();
            expect(chip()).toBeNull();
            expect(fixture.nativeElement.querySelector('.unified-feedback-title').textContent).toBe('Encapsulation');
        });

        it('should show the grading scale of the linked instruction in its own segment of the chip', () => {
            fixture.componentRef.setInput('feedback', { ...linkedFeedback(), gradingInstruction: { ...linkedFeedback().gradingInstruction, gradingScale: ' Partially correct ' } });
            fixture.detectChanges();

            expect(component.linkedGradingScale()).toBe('Partially correct');
            const scale = chip()?.querySelector('.unified-feedback-criterion-scale');
            expect(scale?.textContent).toBe('Partially correct');
            expect(scale?.previousElementSibling?.classList).toContain('unified-feedback-criterion-content');
        });

        it('should not show a grading scale the instructor left empty', () => {
            fixture.componentRef.setInput('feedback', { ...linkedFeedback(), gradingInstruction: { ...linkedFeedback().gradingInstruction, gradingScale: '  ' } });
            fixture.detectChanges();

            expect(component.linkedGradingScale()).toBeUndefined();
            expect(chip()?.querySelector('.unified-feedback-criterion-scale')).toBeNull();
        });

        it('should show no tooltip while the criterion name and grading scale fit', () => {
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            expect(component.linkedCriterionTooltip()).toBe('');
        });

        it('should repeat the chip in full in the tooltip once it cuts the criterion name or grading scale off', () => {
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            component.linkedCriterionTruncated.set(true);
            expect(component.linkedCriterionTooltip()).toBe('artemisApp.assessment.linkedCriterion Encapsulation artemisApp.assessment.linkedCriterionSuffix');

            fixture.componentRef.setInput('feedback', { ...linkedFeedback(), gradingInstruction: { ...linkedFeedback().gradingInstruction, gradingScale: 'Correct' } });
            expect(component.linkedCriterionTooltip()).toBe('artemisApp.assessment.linkedCriterion Encapsulation artemisApp.assessment.linkedCriterionSuffix | Correct');
            // The instruction's description stays out of the tooltip
            expect(component.linkedCriterionTooltip()).not.toContain('Uses modifiers');
        });

        it('should fall back to a generic name when the criterion is unknown', () => {
            TestBed.inject(GradingInstructionSelectionService).setCriteria([]);
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            expect(component.linkedCriterionTitle()).toBe('artemisApp.assessment.linkedCriterionFallback');
            // The fallback already reads "Assessment Criterion", so it is not followed by the suffix again
            expect(chip()?.querySelector('.unified-feedback-criterion-suffix')).toBeNull();
        });

        it('should not show the chip to a student', () => {
            fixture.componentRef.setInput('assessmentLayout', false);
            fixture.componentRef.setInput('editable', false);
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            expect(component.linkedCriterionTitle()).toBeUndefined();
            expect(chip()).toBeNull();
        });

        it('should hide the chip once the link is removed', () => {
            fixture.componentRef.setInput('feedback', linkedFeedback());
            fixture.detectChanges();

            // Like the assessor: the first click arms the control, the second one removes the link.
            const removeButton = fixture.nativeElement.querySelector('jhi-grading-instruction-link-icon button') as HTMLButtonElement;
            removeButton.click();
            fixture.detectChanges();
            expect(chip()).not.toBeNull();
            removeButton.click();
            fixture.detectChanges();

            expect(chip()).toBeNull();
        });
    });

    it('should show the title input by default when editable, keeping existing consumers unchanged', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        component.feedbackTitle.set('Encapsulation broken');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.titleEditable()).toBe(true);
        expect(fixture.nativeElement.querySelector('.unified-feedback-title-input')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('.unified-feedback-title')).toBeNull();
    });

    it('should render the read-only title instead of the title input when titleEditable is false', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('titleEditable', false);
        fixture.componentRef.setInput('title', 'File Sort.java at line 4');
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.unified-feedback-title-input')).toBeNull();
        const title = fixture.nativeElement.querySelector('.unified-feedback-title');
        expect(title).toBeTruthy();
        expect(title.textContent).toContain('File Sort.java at line 4');
    });

    it('should show the grading instruction label and the fixed points instead of the points input when a grading instruction is attached', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { credits: 2, gradingInstruction: { feedback: 'Fixed rubric text', credits: 2 } } as any);
        component.feedbackCredits.set(2);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="linked-criterion"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('.unified-feedback-rubric-label')?.textContent).toContain('Fixed rubric text');
        expect(creditsInputElement()).toBeNull();
        expect(fixture.nativeElement.querySelectorAll('.tumaet-ui-input-number-button')).toHaveLength(0);
        expect(fixture.nativeElement.querySelector('.unified-feedback-points').textContent.trim()).toBe('+2');
    });

    it('should replace the points input with the fixed points and show the rubric label after a grading instruction is assigned in place post-render (regression test for the stale-computed rubric-state bug)', async () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        const feedback = { credits: 0 } as Feedback;
        fixture.componentRef.setInput('feedback', feedback);
        component.feedbackCredits.set(0);
        await settle();

        const steps = fixture.nativeElement.querySelectorAll('.tumaet-ui-input-number-button') as NodeListOf<HTMLButtonElement>;
        expect(creditsInputElement().disabled).toBe(false);
        expect(steps[0].disabled).toBe(false);
        expect(steps[1].disabled).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="linked-criterion"]')).toBeNull();

        // Mirrors StructuredGradingCriterionService.updateFeedbackWithStructuredGradingInstructionEvent and
        // UnreferencedFeedbackDetailComponent.updateFeedbackOnDrop: the grading instruction is assigned onto the
        // existing feedback object in place, and the model is re-set with that same object reference.
        feedback.gradingInstruction = { feedback: 'Fixed rubric text', credits: 2 } as any;
        fixture.componentRef.setInput('feedback', feedback);
        component.feedbackCredits.set(2);
        await settle();

        expect(creditsInputElement()).toBeNull();
        expect(fixture.nativeElement.querySelectorAll('.tumaet-ui-input-number-button')).toHaveLength(0);
        expect(fixture.nativeElement.querySelector('.unified-feedback-points').textContent.trim()).toBe('+2');
        expect(fixture.nativeElement.querySelector('.unified-feedback-rubric-label')?.textContent).toContain('Fixed rubric text');
        expect(fixture.nativeElement.querySelector('[data-testid="linked-criterion"]')).not.toBeNull();
    });

    it('should not render a footer when the feedback is not a suggestion', () => {
        fixture.componentRef.setInput('feedback', undefined);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.unified-feedback-footer')).toBeNull();
    });

    it('should render the AI suggestion badge inside a footer when feedback.text carries a suggestion prefix and editable is true', () => {
        fixture.componentRef.setInput('assessmentLayout', true);
        fixture.componentRef.setInput('editable', true);
        fixture.componentRef.setInput('feedback', { text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Missing null check` } as any);
        fixture.detectChanges();

        const footer = fixture.nativeElement.querySelector('.unified-feedback-footer');
        expect(footer).toBeTruthy();
        expect(footer.querySelector('jhi-feedback-suggestion-badge')).toBeTruthy();
    });

    it('should not render the AI suggestion badge in non-editable (e.g. student result) views, even when the feedback is a suggestion', () => {
        fixture.componentRef.setInput('editable', false);
        fixture.componentRef.setInput('feedback', { text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Missing null check` } as any);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.unified-feedback-footer')).toBeNull();
    });

    it('should reflect correctionStatus mutated in place after initial render, both showing and clearing the label', () => {
        const feedback = { correctionStatus: 'CORRECT' } as any;
        fixture.componentRef.setInput('feedback', feedback);
        fixture.detectChanges();

        expect(component.correctionStatusLabel()).toBeDefined();
        expect(component.isCorrectionStatusCorrect()).toBe(true);

        feedback.correctionStatus = 'INCORRECT';
        fixture.detectChanges();

        expect(component.isCorrectionStatusCorrect()).toBe(false);

        delete feedback.correctionStatus;
        fixture.detectChanges();

        expect(component.correctionStatusLabel()).toBeUndefined();
    });

    it('should show the points pill of a non-graded feedback suggestion, such as preliminary feedback, in read-only mode', () => {
        fixture.componentRef.setInput('feedback', {
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Consider extracting a helper method`,
            credits: 0,
        } as Feedback);
        fixture.detectChanges();

        const pill = fixture.nativeElement.querySelector('.unified-feedback-points') as HTMLElement;
        expect(pill).not.toBeNull();
        expect(pill.textContent?.trim()).toBe('0');
    });
});
