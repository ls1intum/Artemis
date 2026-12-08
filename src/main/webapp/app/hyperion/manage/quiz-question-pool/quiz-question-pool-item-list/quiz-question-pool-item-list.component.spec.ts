import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolItemListComponent } from './quiz-question-pool-item-list.component';
import { QuizQuestionPoolItemComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item/quiz-question-pool-item.component';
import { QuizQuestionPoolItemEditorComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item-editor/quiz-question-pool-item-editor.component';
import { QuizQuestionPoolService } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.service';
import { PoolQuestion, PoolReviewState } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

describe('QuizQuestionPoolItemListComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolItemListComponent>;
    let component: QuizQuestionPoolItemListComponent;

    function question(id: number, reviewState: PoolReviewState = 'PENDING'): PoolQuestion {
        return {
            id,
            competencies: [{ id: 9, title: 'Arrays' }],
            lectureUnitId: 4,
            lectureUnitName: 'Arrays in Java',
            language: 'en',
            questionType: 'single-choice',
            difficulty: 'MEDIUM',
            reviewState,
            question: {
                id: `pool-${id}`,
                type: 'single-choice',
                title: `Question ${id}`,
                questionText: `What about ${id}?`,
                options: [
                    { text: 'A', correct: true },
                    { text: 'B', correct: false },
                ],
            },
            onFigureDescription: false,
            testedPages: [],
            updatedAt: '2026-10-13T10:00:00Z',
            version: 2,
        };
    }

    function setup(questions: PoolQuestion[] = [question(1), question(2, 'EXCLUDED'), question(3)], canReview = true): void {
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: QuizQuestionPoolService, useValue: { editQuestion: vi.fn() } },
            ],
        });
        fixture = TestBed.createComponent(QuizQuestionPoolItemListComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('questions', questions);
        set('canReview', canReview);
    }

    /** Sets the input and renders the change. */
    function set(name: string, value: unknown): void {
        fixture.componentRef.setInput(name, value);
        fixture.detectChanges();
    }

    function query(selector: string) {
        return fixture.debugElement.query(By.css(selector.startsWith('pool-') ? `[data-testid="${selector}"]` : selector));
    }

    it('should list the questions in pool order, the excluded ones dimmed in their place, without section headings', () => {
        setup();

        expect(component.views().map((item) => [item.question.id, item.index])).toEqual([
            [1, 0],
            [2, 1],
            [3, 2],
        ]);
        const items = fixture.debugElement.queryAll(By.directive(QuizQuestionPoolItemComponent));
        expect(items).toHaveLength(3);
        expect(query('pool-item-2').nativeElement.classList).toContain('opacity-60');
        expect(query('pool-item-1').nativeElement.classList).not.toContain('opacity-60');
        expect(query('pool-excluded-2')).not.toBeNull();
        expect(query('pool-excluded-1')).toBeNull();
        expect(query('section')).toBeNull();
    });

    it('should keep an open edit and its draft when all questions are collapsed and expanded again', async () => {
        setup();
        set('courseId', 1);
        const item = fixture.debugElement.query(By.directive(QuizQuestionPoolItemComponent)).componentInstance as QuizQuestionPoolItemComponent;
        item.startEditing();
        fixture.detectChanges();
        // the editor loads once the edit starts
        await fixture.whenStable();
        fixture.detectChanges();
        const editor = fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance;

        // "Collapse all" folds every question of the list, "Expand all" unfolds them again
        set('collapsedIds', new Set([1, 2, 3]));
        set('collapsedIds', new Set());

        expect(fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance).toBe(editor);
    });

    it('should exclude a question in use, include an excluded one again and hide the buttons without review rights', () => {
        setup();
        const emitted = vi.fn();
        component.review.subscribe(emitted);

        query('pool-exclude-1').nativeElement.click();
        expect(emitted).toHaveBeenCalledWith({ questionId: 1, reviewState: 'EXCLUDED' });
        query('pool-include-2').nativeElement.click();
        expect(emitted).toHaveBeenCalledWith({ questionId: 2, reviewState: 'PENDING' });

        set('canReview', false);
        expect(query('pool-exclude-1')).toBeNull();
        expect(query('pool-include-2')).toBeNull();
    });

    it('should relay a mark of a question as reviewed, offer none for an excluded one and disable the box of a question being saved', () => {
        setup();
        const emitted = vi.fn();
        component.markReviewed.subscribe(emitted);

        (query('pool-reviewed-checkbox-1').nativeElement.querySelector('input') as HTMLInputElement).click();
        expect(emitted).toHaveBeenCalledWith({ questionId: 1, reviewed: true, version: 2 });
        expect((query('pool-reviewed-checkbox-2').nativeElement.querySelector('input') as HTMLInputElement).disabled).toBe(true);

        set('busyQuestionIds', new Set([3]));
        expect((query('pool-reviewed-checkbox-3').nativeElement.querySelector('input') as HTMLInputElement).disabled).toBe(true);
    });

    it('should offer editing for the questions in use and the excluded ones, and relay saved edits, reverts and deletions', () => {
        setup();
        set('courseId', 5);
        set('canDelete', true);
        const edited = vi.fn();
        const reverted = vi.fn();
        const deleted = vi.fn();
        component.edited.subscribe(edited);
        component.revert.subscribe(reverted);
        component.delete.subscribe(deleted);

        expect(query('pool-edit-1')).not.toBeNull();
        expect(query('pool-edit-2')).not.toBeNull();
        const item = fixture.debugElement.queryAll(By.directive(QuizQuestionPoolItemComponent))[0].componentInstance as QuizQuestionPoolItemComponent;
        const stored = { ...question(1), editedAt: '2026-12-06T12:00:00Z' };
        item.edited.emit(stored);
        item.revert.emit(1);

        expect(edited).toHaveBeenCalledWith(stored);
        expect(reverted).toHaveBeenCalledWith(1);

        query('pool-delete-2').nativeElement.click();
        expect(deleted).toHaveBeenCalledWith(2);
    });

    it('should disable the buttons of a question whose exclusion is being saved', () => {
        setup();
        set('busyQuestionIds', new Set([1]));

        expect(component.views()[0].busy).toBe(true);
        expect(query('pool-exclude-1').nativeElement.disabled).toBe(true);
        expect(query('pool-exclude-3').nativeElement.disabled).toBe(false);
    });

    it('should fold the questions the page marks as collapsed and relay a request to toggle one', () => {
        setup();
        const toggled = vi.fn();
        component.toggleCollapsed.subscribe(toggled);
        expect(component.views()[1].collapsed).toBe(false);

        set('collapsedIds', new Set([2]));

        expect(component.views()[1].collapsed).toBe(true);
        expect(component.views()[0].collapsed).toBe(false);
        expect(query('pool-item-toggle-2').nativeElement.getAttribute('aria-expanded')).toBe('false');
        expect(query('[data-testid="pool-item-2"] jhi-multiple-choice-question')).toBeNull();
        expect(query('pool-excluded-collapsed-2')).not.toBeNull();
        expect(query('[data-testid="pool-item-1"] jhi-multiple-choice-question')).not.toBeNull();

        query('pool-item-toggle-1').nativeElement.click();
        expect(toggled).toHaveBeenCalledWith(1);
    });

    it('should separate the questions by a thin line and keep the same spacing whether they are folded or not', () => {
        setup();
        const list = query('[data-testid="quiz-question-pool-item-list"]').nativeElement as HTMLElement;
        const spacing = () => [
            Array.from(list.classList).filter((name) => name.startsWith('gap-') || name.startsWith('divide-')),
            ...fixture.debugElement.queryAll(By.css('jhi-quiz-question-pool-item')).map((item) => Array.from((item.nativeElement as HTMLElement).classList)),
        ];
        // a line between the rows, in the semantic border colour, rather than a gap; the divider leaves out the last row
        const expected = [['divide-y', 'divide-border'], ...Array(3).fill(['block', 'py-1.5'])];
        expect(spacing()).toEqual(expected);

        set('collapsedIds', new Set([1, 2, 3]));
        expect(spacing()).toEqual(expected);

        set('collapsedIds', new Set([1, 3]));
        expect(spacing()).toEqual(expected);
    });
});
