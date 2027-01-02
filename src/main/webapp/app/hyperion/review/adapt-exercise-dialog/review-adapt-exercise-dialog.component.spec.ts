import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ConsistencyIssueCategory } from 'app/openapi/model/consistency-issue-category';
import { Severity } from 'app/openapi/model/severity';
import { AdaptFinding, adaptFindingTagSeverity } from 'app/exercise/review/review-comment-utils';
import { CommentThreadLocationType } from 'app/openapi/model/comment-thread-location-type';
import { ReviewAdaptExerciseDialogComponent, ReviewAdaptExerciseDialogResult } from 'app/hyperion/review/adapt-exercise-dialog/review-adapt-exercise-dialog.component';

function finding(severity: Severity, description: string, extra: Partial<AdaptFinding> = {}): AdaptFinding {
    return {
        source: 'finding',
        category: ConsistencyIssueCategory.MethodReturnTypeMismatch,
        severity,
        tagSeverity: adaptFindingTagSeverity(severity),
        description,
        targetType: CommentThreadLocationType.SolutionRepo,
        ...extra,
    };
}

function comment(threadId: number, description: string, targetType: CommentThreadLocationType = CommentThreadLocationType.ProblemStatement): AdaptFinding {
    return { threadId, source: 'comment', description, tagSeverity: 'info', targetType, authorName: 'Instructor' };
}

async function setup(findings?: AdaptFinding[]): Promise<{
    component: ReviewAdaptExerciseDialogComponent;
    fixture: ComponentFixture<ReviewAdaptExerciseDialogComponent>;
    confirmed: ReturnType<typeof vi.fn>;
    cancelled: ReturnType<typeof vi.fn>;
}> {
    await TestBed.configureTestingModule({
        imports: [ReviewAdaptExerciseDialogComponent],
        providers: [provideRouter([]), { provide: TranslateService, useClass: MockTranslateService }],
    }).compileComponents();
    const fixture = TestBed.createComponent(ReviewAdaptExerciseDialogComponent);
    if (findings) {
        fixture.componentRef.setInput('findings', findings);
    }
    const confirmed = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.confirmed.subscribe(confirmed);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    fixture.detectChanges();
    return { component: fixture.componentInstance, fixture, confirmed, cancelled };
}

/** Only the footer actions, cancel first. */
function actionButtons(fixture: ComponentFixture<ReviewAdaptExerciseDialogComponent>): HTMLButtonElement[] {
    return Array.from(fixture.nativeElement.querySelectorAll('[data-testid="adapt-cancel"] button, [data-testid="adapt-confirm"] button'));
}

describe('ReviewAdaptExerciseDialogComponent', () => {
    afterEach(() => TestBed.resetTestingModule());

    it('renders the findings as a labelled list, highest severity first, and discloses automatic persistence', async () => {
        const { fixture } = await setup([finding(Severity.Low, 'sorted-last'), finding(Severity.High, 'sorted-first'), finding(Severity.Medium, 'sorted-second')]);

        const list = fixture.nativeElement.querySelector('[role="group"][aria-labelledby="adaptExerciseFindingsHeading"]');
        expect(fixture.nativeElement.querySelector('#adaptExerciseFindingsHeading')).not.toBeNull();
        const items = Array.from(list.querySelectorAll('li'), (item) => (item as HTMLElement).textContent);
        expect(items[0]).toContain('sorted-first');
        expect(items[1]).toContain('sorted-second');
        expect(items[2]).toContain('sorted-last');
        expect(list.querySelectorAll('tumaet-ui-tag')).toHaveLength(3);
        // The notice is present from the moment the dialog opens, so it is read in document order rather than
        // announced: this message delegates announcements to its surrounding dialog.
        const notice = fixture.nativeElement.querySelector('[data-testid="adapt-persistence-notice"]');
        expect(notice).not.toBeNull();
        expect(notice.getAttribute('role')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('adaptExercise.persistenceNotice');
    });

    it('keeps the selected scope when editing a suggested instruction', async () => {
        const { component, fixture, confirmed } = await setup();
        component['scope'].set('STATEMENT');
        fixture.detectChanges();
        fixture.nativeElement.querySelector('[data-testid="adapt-suggest-simplify"] button').click();
        expect(component.instructions()).toContain('suggestions.simplify.text');
        component.instructions.set('Simplify the first paragraph.');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-suggestions"]')).toBeNull();
        actionButtons(fixture)[1].click();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'STATEMENT', instructions: 'Simplify the first paragraph.' });
    });

    it('requires instructions before confirming when no findings were selected', async () => {
        const { component, fixture, confirmed } = await setup();
        const [, confirmButton] = actionButtons(fixture);
        expect(confirmButton.disabled).toBe(true);

        confirmButton.click();
        expect(confirmed).not.toHaveBeenCalled();

        component.instructions.set('  make it harder  ');
        fixture.detectChanges();
        expect(confirmButton.disabled).toBe(false);

        confirmButton.click();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: 'make it harder' } satisfies ReviewAdaptExerciseDialogResult);
    });

    it('confirms with findings and no instructions, reporting an undefined prompt', async () => {
        const { fixture, confirmed } = await setup([finding(Severity.High, 'fix it')]);
        const [, confirmButton] = actionButtons(fixture);

        expect(confirmButton.disabled).toBe(false);
        confirmButton.click();

        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: undefined } satisfies ReviewAdaptExerciseDialogResult);
    });

    it('lets the instructor select and deselect existing comments without typing instructions', async () => {
        const { fixture, component, confirmed } = await setup([comment(7, 'Clarify empty input')]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', []);
        fixture.detectChanges();
        const [, confirm] = actionButtons(fixture);
        expect(confirm.disabled).toBe(true);
        const checkbox = fixture.nativeElement.querySelector('[data-testid="adapt-feedback-selection"] input') as HTMLInputElement;
        checkbox.click();
        fixture.detectChanges();
        expect(confirm.disabled).toBe(false);
        confirm.click();
        expect(confirmed).toHaveBeenCalledWith({ scope: 'EXERCISE', instructions: undefined, selectedFeedbackThreadIds: [7] });
        checkbox.click();
        fixture.detectChanges();
        expect(confirm.disabled).toBe(true);
        expect(component.selectedIds()).toEqual([]);
    });

    it('reports a cancellation without a result', async () => {
        const { fixture, confirmed, cancelled } = await setup([finding(Severity.High, 'fix it')]);

        actionButtons(fixture)[0].click();

        expect(cancelled).toHaveBeenCalledOnce();
        expect(confirmed).not.toHaveBeenCalled();
    });

    it('caps the instructions and describes the textarea with the help text and the remaining-character count', async () => {
        const { fixture } = await setup();

        const textarea = fixture.nativeElement.querySelector('#adaptExerciseInstructions');
        expect(textarea.getAttribute('maxlength')).toBe('8000');
        expect(textarea.getAttribute('aria-describedby')).toBe('adaptExerciseFreeHelp adaptExerciseCharacterCount');
        expect(fixture.nativeElement.querySelector('#adaptExerciseCharacterCount').textContent).toContain('adaptExercise.charactersRemaining');
    });
    it('submits selected comments together with trimmed additional instructions', async () => {
        const { fixture, component, confirmed } = await setup([comment(7, 'Clarify empty input')]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', [7]);
        component.instructions.set('  Include an example too.  ');
        fixture.detectChanges();
        actionButtons(fixture)[1].click();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: 'Include an example too.', selectedFeedbackThreadIds: [7] });
    });

    it('blocks a run that becomes active while drafting without losing either input', async () => {
        const { fixture, component, confirmed } = await setup([comment(7, 'Clarify empty input')]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', [7]);
        component.instructions.set('Keep this instruction');
        fixture.componentRef.setInput('blockedReason', 'artemisApp.review.adaptExercise.runInProgress');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-blocked-reason"]').textContent).toContain('runInProgress');
        actionButtons(fixture)[1].click();
        expect(confirmed).not.toHaveBeenCalled();
        fixture.componentRef.setInput('blockedReason', undefined);
        fixture.detectChanges();
        actionButtons(fixture)[1].click();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: 'Keep this instruction', selectedFeedbackThreadIds: [7] });
    });

    it('locks submission inputs while pending and retains them for retry after a failure', async () => {
        const { fixture, component, confirmed } = await setup([comment(7, 'Clarify empty input')]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', [7]);
        component.instructions.set('Keep my guidance');
        fixture.componentRef.setInput('submitting', true);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(actionButtons(fixture).every((button) => button.disabled)).toBe(true);
        expect(fixture.nativeElement.querySelector('textarea').disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('input[type="checkbox"]').disabled).toBe(true);
        component['confirm']();
        expect(confirmed).not.toHaveBeenCalled();
        fixture.componentRef.setInput('submitting', false);
        fixture.componentRef.setInput('submissionError', 'artemisApp.review.adaptExercise.startFailed');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toContain('startFailed');
        actionButtons(fixture)[1].click();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: 'Keep my guidance', selectedFeedbackThreadIds: [7] });
    });

    it('does not reference absent help text when comments exist but none are selected', async () => {
        const { fixture } = await setup([comment(7, 'Clarify empty input')]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', []);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('textarea').getAttribute('aria-describedby')).toBe('adaptExerciseCharacterCount');
    });

    it('rejects overlong instructions even if a review comment is selected', async () => {
        const { fixture, component, confirmed } = await setup([finding(Severity.High, 'fix it')]);
        component.instructions.set('a'.repeat(8001));
        fixture.detectChanges();
        component['confirm']();
        expect(confirmed).not.toHaveBeenCalled();
        expect(actionButtons(fixture)[1].disabled).toBe(true);
    });
    it('leads with an active run notice that links to the run and keeps Adapt exercise disabled', async () => {
        const { fixture, component, confirmed } = await setup();
        const cancelled = vi.fn();
        component.cancelled.subscribe(cancelled);
        component.instructions.set('Shorten the tests');
        fixture.componentRef.setInput('progressLink', TestBed.inject(Router).createUrlTree(['/editor'], { queryParams: { aiRun: 'authoring:42:latest' } }));
        fixture.componentRef.setInput('blockedReason', 'artemisApp.review.adaptExercise.runInProgress');
        fixture.detectChanges();

        const notice = fixture.nativeElement.querySelector('[data-testid="adapt-run-notice"]') as HTMLElement;
        expect(notice.querySelector('[data-testid="adapt-blocked-reason"]')!.textContent).toContain('runInProgress');
        const link = notice.querySelector('[data-testid="adapt-open-progress"]') as HTMLAnchorElement;
        expect(link.textContent).toContain('artemisApp.hyperion.generation.actions.viewRun');
        expect(actionButtons(fixture)[1].disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('tumaet-ui-button[data-testid="adapt-confirm"]').textContent).toContain('artemisApp.review.adaptExercise.confirm');
        component['confirm']();
        expect(confirmed).not.toHaveBeenCalled();
        // A modified click leaves the navigation to the browser, so the spec observes only the dialog closing.
        link.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true }));
        expect(cancelled).toHaveBeenCalledOnce();
    });

    it('allows instructions alone and explains the empty state when there are no review comments', async () => {
        const { fixture, component, confirmed } = await setup();
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-no-comments"]').textContent).toContain('artemisApp.review.adaptExercise.freeHelp');
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-run-notice"]')).toBeNull();
        component.instructions.set('Add a second task');
        fixture.detectChanges();
        component['confirm']();
        expect(confirmed).toHaveBeenCalledExactlyOnceWith({ scope: 'EXERCISE', instructions: 'Add a second task' });
    });

    it('opens progress in the current tab without discarding the adaptation draft', async () => {
        const { component, fixture } = await setup();
        component.instructions.set('Keep my instructions');
        fixture.componentRef.setInput('progressLink', TestBed.inject(Router).createUrlTree(['/editor'], { queryParams: { aiRun: 'authoring:42:latest' } }));
        fixture.componentRef.setInput('submissionError', 'artemisApp.review.adaptExercise.startFailed');
        fixture.detectChanges();
        const link = fixture.nativeElement.querySelector('[data-testid="adapt-open-progress"]') as HTMLAnchorElement;
        expect(link.getAttribute('href')).toBe('/editor?aiRun=authoring:42:latest');
        expect(link.target).toBe('');
        expect(link.rel).toBe('');
        expect(component.instructions()).toBe('Keep my instructions');
    });

    it('groups comments by where they sit, selects a whole group through its checkbox, and clears everything', async () => {
        const { fixture, component } = await setup([
            comment(1, 'statement first', CommentThreadLocationType.ProblemStatement),
            comment(2, 'template', CommentThreadLocationType.TemplateRepo),
            comment(3, 'template again', CommentThreadLocationType.TemplateRepo),
        ]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', [1]);
        fixture.detectChanges();

        const groups = Array.from(fixture.nativeElement.querySelectorAll('section[data-testid^="adapt-group-"]')) as HTMLElement[];
        expect(groups.map((group) => group.dataset['testid'])).toEqual(['adapt-group-PROBLEM_STATEMENT', 'adapt-group-TEMPLATE_REPO']);

        const templateGroupCheckbox = groups[1].querySelector('[data-testid="adapt-group-selection"] input') as HTMLInputElement;
        templateGroupCheckbox.click();
        fixture.detectChanges();
        expect(component.selectedIds()).toEqual([1, 2, 3]);
        expect(component['selectedCount']()).toBe(3);

        (fixture.nativeElement.querySelector('[data-testid="adapt-clear-selection"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(component.selectedIds()).toEqual([]);
        (fixture.nativeElement.querySelector('[data-testid="adapt-select-visible"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(component.selectedIds()).toEqual([1, 2, 3]);
    });

    it('offers a filter and a search only with many comments, and "select shown" selects exactly the visible ones', async () => {
        const few = await setup([comment(1, 'a'), comment(2, 'b')]);
        expect(few.fixture.nativeElement.querySelector('[data-testid="adapt-triage-tools"]')).toBeNull();
        TestBed.resetTestingModule();

        const { fixture, component } = await setup([
            comment(1, 'rename the method'),
            comment(2, 'rename the class'),
            comment(3, 'add a test', CommentThreadLocationType.TestRepo),
            finding(Severity.High, 'return type mismatch', { threadId: 4 }),
            finding(Severity.Low, 'unused import', { threadId: 5 }),
        ]);
        fixture.componentRef.setInput('selectedFeedbackThreadIds', []);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-triage-tools"]')).not.toBeNull();

        component['query'].set('rename');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('[data-testid="adapt-feedback-selection"]')).toHaveLength(2);
        (fixture.nativeElement.querySelector('[data-testid="adapt-select-visible"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(component.selectedIds()).toEqual([1, 2]);

        component['query'].set('');
        component['onFilterChange']('findings');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('[data-testid="adapt-feedback-selection"]')).toHaveLength(2);
        component['onFilterChange']('selected');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('[data-testid="adapt-feedback-selection"]')).toHaveLength(2);
        // The selection survives the view changing underneath it: the count still reports what is selected overall.
        expect(component['selectedCount']()).toBe(2);

        component['query'].set('nothing matches this');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-no-match"]')).not.toBeNull();
    });

    it('caps bulk selection at 25 while allowing deselection and replacement without losing instructions', async () => {
        const { component, fixture, confirmed } = await setup(Array.from({ length: 26 }, (_, i) => comment(i + 1, 'Comment ' + (i + 1))));
        fixture.componentRef.setInput('selectedFeedbackThreadIds', []);
        component.instructions.set('Keep my instructions');
        fixture.detectChanges();
        (fixture.nativeElement.querySelector('[data-testid="adapt-select-visible"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(component.selectedIds()).toHaveLength(25);
        const extra = fixture.nativeElement.querySelector('#adapt-feedback-26') as HTMLInputElement;
        expect(extra.disabled).toBe(true);
        (fixture.nativeElement.querySelector('#adapt-feedback-1') as HTMLInputElement).click();
        fixture.detectChanges();
        expect(extra.disabled).toBe(false);
        extra.click();
        fixture.detectChanges();
        actionButtons(fixture)[1].click();
        expect(confirmed).toHaveBeenCalledOnce();
        expect(confirmed.mock.calls[0][0].selectedFeedbackThreadIds).toHaveLength(25);
        expect(confirmed.mock.calls[0][0].selectedFeedbackThreadIds).toContain(26);
        expect(confirmed.mock.calls[0][0].selectedFeedbackThreadIds).not.toContain(1);
        expect(confirmed.mock.calls[0][0].instructions).toBe('Keep my instructions');
    });

    it('counts selections outside the current search toward the same limit', async () => {
        const { component, fixture } = await setup(Array.from({ length: 30 }, (_, i) => comment(i + 1, i < 24 ? 'Selected' : 'Visible')));
        fixture.componentRef.setInput(
            'selectedFeedbackThreadIds',
            Array.from({ length: 24 }, (_, i) => i + 1),
        );
        component['query'].set('Visible');
        fixture.detectChanges();
        (fixture.nativeElement.querySelector('[data-testid="adapt-select-visible"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(component.selectedIds()).toEqual(Array.from({ length: 25 }, (_, i) => i + 1));
        expect(fixture.nativeElement.querySelector('[data-testid="adapt-feedback-limit"]')).not.toBeNull();
    });

    it('explains oversized incoming selections instead of silently dropping comments or submitting an invalid request', async () => {
        const { component, fixture, confirmed } = await setup(Array.from({ length: 26 }, (_, i) => comment(i + 1, 'Comment ' + i)));
        fixture.componentRef.setInput(
            'selectedFeedbackThreadIds',
            Array.from({ length: 26 }, (_, i) => i + 1),
        );
        fixture.detectChanges();
        expect(component.selectedIds()).toHaveLength(26);
        expect(actionButtons(fixture)[1].disabled).toBe(true);
        component['confirm']();
        expect(confirmed).not.toHaveBeenCalled();
        expect(fixture.nativeElement.textContent).toContain('adaptExercise.selectionOverLimit');
        (fixture.nativeElement.querySelector('#adapt-feedback-1') as HTMLInputElement).click();
        fixture.detectChanges();
        expect(actionButtons(fixture)[1].disabled).toBe(false);
    });

    it('clamps a long description until it is expanded', async () => {
        const long = 'line\n'.repeat(12);
        const { fixture } = await setup([comment(1, long), comment(2, 'short')]);
        const labels = Array.from(fixture.nativeElement.querySelectorAll('label.line-clamp-3'));
        expect(labels).toHaveLength(1);
        const expand = fixture.nativeElement.querySelector('[data-testid="adapt-finding-expand"]') as HTMLButtonElement;
        expect(expand.getAttribute('aria-expanded')).toBe('false');
        expand.click();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('label.line-clamp-3')).toHaveLength(0);
        expect(expand.getAttribute('aria-expanded')).toBe('true');
    });
});
