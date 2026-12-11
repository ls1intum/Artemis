import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent } from 'ng-mocks';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolSlideDialogComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-slide-dialog/quiz-question-pool-slide-dialog.component';
import { QuizQuestionPoolItemComponent } from './quiz-question-pool-item.component';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { QuizQuestionPoolItemEditorComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item-editor/quiz-question-pool-item-editor.component';
import { QuizQuestionPoolService } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.service';
import { PoolQuestion, PoolQuestionView } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import hyperionEn from 'src/main/webapp/i18n/en/hyperion.json';
import hyperionDe from 'src/main/webapp/i18n/de/hyperion.json';

describe('QuizQuestionPoolItemComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolItemComponent>;
    let component: QuizQuestionPoolItemComponent;

    const EDITED = { editedAt: '2026-12-06T12:00:00Z', materialChanged: false };
    /** Pages of the lecture unit's stored PDF that the question tests. */
    const ON_SLIDES = { testedPages: [50, 53], slidesLink: 'attachments/attachment-video-units/4/Loops.pdf', slidesVersion: 2 };

    /** The view of question 7, the third of its list, with the given changes to the question and to the view. */
    function view(changes: Partial<PoolQuestion> = {}, viewChanges: Partial<PoolQuestionView> = {}): PoolQuestionView {
        return {
            question: {
                id: 7,
                competencies: [{ id: 9, title: 'Arrays' }],
                lectureUnitId: 4,
                lectureUnitName: 'Arrays in Java',
                language: 'en',
                questionType: 'single-choice',
                difficulty: 'MEDIUM',
                reviewState: 'PENDING',
                question: { id: 'pool-7', type: 'single-choice', title: 'Q7', questionText: 'What?', options: [{ text: 'A', correct: true }] },
                onFigureDescription: false,
                testedPages: [],
                updatedAt: '2026-10-13T10:00:00Z',
                version: 2,
                ...changes,
            },
            index: 2,
            collapsed: false,
            busy: false,
            ...viewChanges,
        };
    }

    function setup(item: PoolQuestionView, canReview = true, courseId?: number): void {
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: QuizQuestionPoolService, useValue: { editQuestion: vi.fn() } },
            ],
        }).overrideComponent(QuizQuestionPoolItemComponent, {
            remove: { imports: [QuizQuestionPoolSlideDialogComponent] },
            add: { imports: [MockComponent(QuizQuestionPoolSlideDialogComponent)] },
        });
        fixture = TestBed.createComponent(QuizQuestionPoolItemComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('item', item);
        fixture.componentRef.setInput('canReview', canReview);
        fixture.componentRef.setInput('courseId', courseId);
        fixture.detectChanges();
    }

    /** Sets the inputs and renders the change. */
    function change(inputs: Record<string, unknown>): void {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
    }

    function query(testId: string) {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
    }

    const studentView = () => fixture.debugElement.query(By.css('jhi-multiple-choice-question'));

    /** Hovers the element, or the element with the given test id, and returns the text of the tooltip that opens. */
    async function tooltipOf(target: string | HTMLElement): Promise<string | undefined> {
        vi.useFakeTimers();
        try {
            (typeof target === 'string' ? query(target).nativeElement : target).dispatchEvent(new MouseEvent('mouseenter'));
            await vi.advanceTimersByTimeAsync(200);
            fixture.detectChanges();
            return document.querySelector('.tumaet-ui-tooltip-bubble')?.textContent ?? undefined;
        } finally {
            vi.useRealTimers();
        }
    }

    it('should neither dim nor tag a question in use and offer to exclude it, without approval and without revert', () => {
        setup(view(), true, 1);
        const emitted = vi.fn();
        component.review.subscribe(emitted);

        expect(query('pool-item-7').nativeElement.classList).not.toContain('opacity-60');
        for (const absent of ['pool-excluded-7', 'pool-approve-7', 'pool-include-7', 'pool-edited-7', 'pool-revert-7']) {
            expect(query(absent)).toBeNull();
        }
        query('pool-exclude-7').nativeElement.click();

        expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewState: 'EXCLUDED' });
    });

    it('should dim an excluded question, tag it and offer to include it again', async () => {
        setup(view({ reviewState: 'EXCLUDED' }));
        const emitted = vi.fn();
        component.review.subscribe(emitted);

        expect(query('pool-item-7').nativeElement.classList).toContain('opacity-60');
        expect(query('pool-excluded-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.excludedTag');
        expect(await tooltipOf('pool-excluded-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.excludedHint');
        expect(query('pool-exclude-7')).toBeNull();
        const include = query('pool-include-7').nativeElement as HTMLButtonElement;
        expect(include.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.includeAgain');
        include.click();

        expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewState: 'PENDING' });
    });

    it('should disable the exclusion while the change is saved', () => {
        setup(view({}, { busy: true }));

        expect(query('pool-exclude-7').nativeElement.disabled).toBe(true);
    });

    describe('reviewed mark', () => {
        const REVIEWED = { reviewedAt: '2026-12-08T10:30:00Z', reviewerName: 'Ada Lovelace' };

        /** The checkbox input of the reviewed mark of question 7. */
        const reviewedBox = () => query('pool-reviewed-checkbox-7').nativeElement.querySelector('input') as HTMLInputElement;

        it('should offer an unticked reviewed checkbox right after the exclusion and mark the question on the version shown', () => {
            setup(view(), true, 1);
            const emitted = vi.fn();
            component.markReviewed.subscribe(emitted);

            const exclude = query('pool-exclude-7').nativeElement as HTMLElement;
            const reviewed = query('pool-reviewed-7').nativeElement as HTMLElement;
            expect(exclude.nextElementSibling).toBe(reviewed);
            expect(reviewed.querySelector('label')?.textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.reviewed');
            expect(reviewed.querySelector('label')?.getAttribute('for')).toBe('pool-reviewed-checkbox-7');
            expect(reviewedBox().checked).toBe(false);
            expect(reviewedBox().disabled).toBe(false);
            reviewedBox().click();

            expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewed: true, version: 2 });
        });

        it('should tick a reviewed question and remove the mark on a click', () => {
            setup(view(REVIEWED), true, 1);
            const emitted = vi.fn();
            component.markReviewed.subscribe(emitted);

            expect(reviewedBox().checked).toBe(true);
            reviewedBox().click();

            expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewed: false, version: 2 });
        });

        it('should show the stored state while the change is saved and after a refused one, and the new state once it is stored', () => {
            setup(view(), true, 1);
            reviewedBox().click();
            fixture.detectChanges();
            expect(component.reviewedShown()).toBe(true);

            // the page marks the question as busy: the box is disabled and shows the stored state until the server answers
            change({ item: view({}, { busy: true }) });
            expect(reviewedBox().disabled).toBe(true);
            expect(reviewedBox().checked).toBe(false);

            // a refused change leaves the question as it was
            change({ item: view() });
            expect(reviewedBox().checked).toBe(false);
            expect(reviewedBox().disabled).toBe(false);

            change({ item: view(REVIEWED) });
            expect(reviewedBox().checked).toBe(true);
        });

        it('should disable the checkbox of an excluded question and explain why', async () => {
            setup(view({ reviewState: 'EXCLUDED' }), true, 1);

            expect(reviewedBox().disabled).toBe(true);
            expect(reviewedBox().checked).toBe(false);
            expect(query('pool-include-7').nativeElement.nextElementSibling).toBe(query('pool-reviewed-7').nativeElement);
            expect(await tooltipOf('pool-reviewed-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.reviewedExcludedHint');
        });

        it('should name the reviewer and the date and time of the review in the tooltip', async () => {
            setup(view(REVIEWED), true, 1);
            const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

            const tooltip = await tooltipOf('pool-reviewed-7');

            expect(tooltip).toContain('artemisApp.hyperion.quizQuestionPool.list.reviewedBy');
            expect(tooltip).not.toContain('artemisApp.hyperion.quizQuestionPool.list.reviewedOn');
            expect(instant).toHaveBeenCalledWith(
                'artemisApp.hyperion.quizQuestionPool.list.reviewedBy',
                expect.objectContaining({ name: 'Ada Lovelace', date: expect.stringMatching(/\S/), time: expect.stringMatching(/\d{2}:\d{2}/) }),
            );
        });

        it('should give the date and time of a review whose reviewer is unknown', async () => {
            setup(view({ reviewedAt: REVIEWED.reviewedAt }), true, 1);
            const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

            const tooltip = await tooltipOf('pool-reviewed-7');

            expect(tooltip).toContain('artemisApp.hyperion.quizQuestionPool.list.reviewedOn');
            expect(tooltip).not.toContain('artemisApp.hyperion.quizQuestionPool.list.reviewedBy');
            expect(instant).toHaveBeenCalledWith(
                'artemisApp.hyperion.quizQuestionPool.list.reviewedOn',
                expect.objectContaining({ date: expect.stringMatching(/\S/), time: expect.stringMatching(/\d{2}:\d{2}/) }),
            );
            expect(instant).not.toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.reviewedBy', expect.anything());
        });

        it('should show no tooltip on a question that is not reviewed and no checkbox without review rights', async () => {
            setup(view(), true, 1);
            expect(await tooltipOf('pool-reviewed-7')).toBeUndefined();

            change({ canReview: false });
            expect(query('pool-reviewed-7')).toBeNull();
        });
    });

    it('should tag a question built on the description of a slide figure for the reviewer', async () => {
        setup(view());
        expect(query('pool-figure-description-7')).toBeNull();

        change({ item: view({ onFigureDescription: true }) });

        const tag = query('pool-figure-description-7');
        expect(tag).not.toBeNull();
        expect(tag.nativeElement.querySelector('[jhiTranslate="artemisApp.hyperion.quizQuestionPool.list.onFigureDescription"]')).not.toBeNull();
        expect(await tooltipOf('pool-figure-description-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.onFigureDescriptionHint');
    });

    it('should offer deletion only to instructors and emit the question id', () => {
        setup(view());
        expect(fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]'))).toBeNull();
        const deleted = vi.fn();
        component.delete.subscribe(deleted);

        fixture.componentRef.setInput('canDelete', true);
        fixture.detectChanges();
        fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]')).nativeElement.click();

        expect(deleted).toHaveBeenCalledWith(7);

        fixture.componentRef.setInput('deletionBlocked', true);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]')).nativeElement.disabled).toBe(true);
    });

    it('should explain in a tooltip why a question cannot be deleted while a build runs', async () => {
        setup(view());
        change({ canDelete: true, deletionBlocked: true });

        // The disabled button receives no pointer events, so the tooltip sits on the element around it.
        expect(await tooltipOf(query('pool-delete-7').nativeElement.parentElement)).toContain('artemisApp.hyperion.quizQuestionPool.list.deleteBlocked');
    });

    it('should show the competencies of the question', () => {
        setup(view());

        expect(query('pool-item-competency-7-9').nativeElement.textContent).toContain('Arrays');
    });

    it('should show the question as student practice does after an answer: its sample solution, without a selection or a toggle for explanations', () => {
        setup(
            view({
                question: {
                    id: 'pool-7',
                    type: 'single-choice',
                    title: 'Loops',
                    questionText: 'What does `while` do?',
                    explanation: 'A loop repeats its body.',
                    options: [
                        { text: 'It repeats its body', correct: true, explanation: 'That is its purpose.' },
                        { text: 'It declares a variable', correct: false },
                    ],
                },
            }),
        );

        const student = fixture.debugElement.query(By.directive(MultipleChoiceQuestionComponent)).componentInstance as MultipleChoiceQuestionComponent;
        expect(student.showResult()).toBe(true);
        expect(student.forceSampleSolution()).toBe(true);
        expect(student.clickDisabled()).toBe(true);
        expect(student.selectedAnswerOptions()).toEqual([]);
        expect(student.questionIndex()).toBe(3);
        const question = student.question();
        expect(question).toBeInstanceOf(MultipleChoiceQuestion);
        expect(question.title).toBe('Loops');
        expect(question.text).toBe('What does `while` do?');
        expect(question.explanation).toBe('A loop repeats its body.');
        expect(question.points).toBe(1);
        expect(question.singleChoice).toBe(true);
        expect(question.answerOptions?.map((option) => [option.text, option.isCorrect, option.explanation])).toEqual([
            ['It repeats its body', true, 'That is its purpose.'],
            ['It declares a variable', false, undefined],
        ]);
        // The student component renders the Markdown, as in practice, and marks the correct option.
        expect(fixture.nativeElement.querySelector('.mc-question p code')?.textContent).toBe('while');
        expect(fixture.nativeElement.querySelector('#answer-option-0-correct')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#answer-option-1-wrong')).not.toBeNull();
        expect(query('pool-toggle-explanations-7')).toBeNull();
    });

    it('should hide the student header, the points and the request to choose, only in the pool and without changing the shared component', () => {
        setup(view());
        const host = query('pool-student-view').nativeElement as HTMLElement;

        // The utilities hide exactly the elements of the shared component that the selectors name.
        expect(host.classList).toContain('[&_.mc-question>.question-score]:hidden');
        expect(host.classList).toContain('[&_.mc-question>h6]:hidden');
        expect(host.querySelector('.mc-question > .question-score')?.textContent).toContain('artemisApp.quizQuestion.score');
        expect(host.querySelector('.mc-question > h6')?.textContent).toContain('artemisApp.quizQuestion.singleOption');
    });

    it('should let a multiple-choice question allow several options', () => {
        const item = view();
        setup(view({ questionType: 'multiple-choice', question: { ...item.question.question!, type: 'multiple-choice' } }));

        expect(component.studentQuestion()?.singleChoice).toBe(false);
    });

    it('should keep the student view of a refreshed question whose content did not change and show a changed one anew', () => {
        setup(view());
        const shown = component.studentQuestion();

        change({ item: view() });
        expect(component.studentQuestion()).toBe(shown);

        change({ item: view({ question: { ...view().question.question!, questionText: 'Why?' } }) });
        expect(component.studentQuestion()).not.toBe(shown);
        expect(component.studentQuestion()?.text).toBe('Why?');
    });

    it('should offer the slides a question tests at the end of its tags and open them in a dialog only on request', () => {
        setup(view(ON_SLIDES));
        const slideDialog = () => fixture.debugElement.query(By.directive(QuizQuestionPoolSlideDialogComponent));
        const button = query('pool-show-slide-7').nativeElement as HTMLButtonElement;
        expect(button.textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.showSlide');
        expect(button.classList).toContain('ms-auto');
        expect(button.parentElement?.lastElementChild).toBe(button);
        expect(slideDialog()).toBeNull();

        button.click();
        fixture.detectChanges();

        const dialog = slideDialog().componentInstance as QuizQuestionPoolSlideDialogComponent;
        expect(dialog.question().testedPages).toEqual([50, 53]);
        expect(dialog.visible()).toBe(true);

        component.slideDialogVisible.set(false);
        fixture.detectChanges();
        expect(slideDialog()).toBeNull();
    });

    it('should offer no slides for a question without pages of a stored PDF or without review rights', () => {
        setup(view());
        expect(query('pool-show-slide-7')).toBeNull();

        change({ item: view(ON_SLIDES), canReview: false });
        expect(query('pool-show-slide-7')).toBeNull();
    });

    it('should show the whole question with a chevron that folds it', () => {
        setup(view());
        const toggled = vi.fn();
        component.toggleCollapsed.subscribe(toggled);

        const toggle = query('pool-item-toggle-7').nativeElement as HTMLButtonElement;
        expect(toggle.type).toBe('button');
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(toggle.getAttribute('aria-controls')).toBe('pool-item-body-7');
        expect(fixture.debugElement.query(By.css('#pool-item-body-7'))).not.toBeNull();
        expect(studentView()).not.toBeNull();
        // The question shows the title already; the button keeps it only as its accessible name.
        const title = query('pool-item-title-7').nativeElement as HTMLElement;
        expect(title.classList).toContain('sr-only');
        expect(title.textContent?.trim()).toBe('3. Q7');

        toggle.click();

        expect(toggled).toHaveBeenCalledWith(7);
    });

    it('should fold a question to its title on a single line and keep focus on the same toggle', () => {
        setup(view());
        const toggle = query('pool-item-toggle-7').nativeElement as HTMLButtonElement;
        toggle.focus();

        change({ item: view({}, { collapsed: true }) });

        expect(query('pool-item-toggle-7').nativeElement).toBe(toggle);
        expect(document.activeElement).toBe(toggle);
        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(toggle.hasAttribute('aria-controls')).toBe(false);
        const title = query('pool-item-title-7').nativeElement as HTMLElement;
        expect(title.textContent?.trim()).toBe('3. Q7');
        expect(title.classList).toContain('truncate');
        expect(title.classList).not.toContain('sr-only');
        for (const hidden of ['#pool-item-body-7', 'jhi-multiple-choice-question', '[data-testid="pool-exclude-7"]']) {
            expect(fixture.debugElement.query(By.css(hidden))).toBeNull();
        }

        const toggled = vi.fn();
        component.toggleCollapsed.subscribe(toggled);
        toggle.click();
        expect(toggled).toHaveBeenCalledWith(7);
    });

    it('should load the editor, with its Markdown editors, only once an edit starts', async () => {
        setup(view(), true, 1);
        expect(await fixture.getDeferBlocks()).toHaveLength(0);

        query('pool-edit-7').nativeElement.click();
        fixture.detectChanges();

        expect(await fixture.getDeferBlocks()).toHaveLength(1);
    });

    it('should open the editor in place of the question and close it on cancel', async () => {
        setup(view(), true, 1);

        query('pool-edit-7').nativeElement.click();
        fixture.detectChanges();
        // the editor loads once the edit starts
        await fixture.whenStable();
        fixture.detectChanges();

        expect(query('pool-editor-7')).not.toBeNull();
        expect(studentView()).toBeNull();
        expect(query('pool-edit-7')).toBeNull();
        expect(query('pool-exclude-7')).toBeNull();

        query('pool-editor-cancel-7').nativeElement.click();
        fixture.detectChanges();

        expect(query('pool-editor-7')).toBeNull();
        expect(studentView()).not.toBeNull();
        expect(query('pool-edit-7')).not.toBeNull();
    });

    it('should keep the editor and its draft while the question is folded and unfolded again', async () => {
        setup(view(), true, 1);
        query('pool-edit-7').nativeElement.click();
        fixture.detectChanges();
        // the editor loads once the edit starts
        await fixture.whenStable();
        fixture.detectChanges();
        const editor = fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance;

        change({ item: view({}, { collapsed: true }) });

        expect(fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance).toBe(editor);
        expect(query('pool-item-body-7').nativeElement.classList).toContain('hidden');

        change({ item: view({}, { collapsed: false }) });

        expect(fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance).toBe(editor);
        expect(query('pool-item-body-7').nativeElement.classList).not.toContain('hidden');
    });

    it('should offer to edit an excluded question but neither edits nor exclusions without review rights', () => {
        setup(view({ reviewState: 'EXCLUDED' }), true, 1);
        expect(query('pool-edit-7')).not.toBeNull();

        change({ item: view(), canReview: false });
        for (const absent of ['pool-edit-7', 'pool-exclude-7', 'pool-include-7']) {
            expect(query(absent)).toBeNull();
        }
    });

    it('should close the editor once the edit is saved and hand the stored question on', async () => {
        setup(view(), true, 1);
        const edited = vi.fn();
        component.edited.subscribe(edited);
        query('pool-edit-7').nativeElement.click();
        fixture.detectChanges();
        // the editor loads once the edit starts
        await fixture.whenStable();
        fixture.detectChanges();
        const stored = view(EDITED).question;

        fixture.debugElement.query(By.directive(QuizQuestionPoolItemEditorComponent)).componentInstance.saved.emit(stored);
        fixture.detectChanges();

        expect(edited).toHaveBeenCalledWith(stored);
        expect(component.editing()).toBe(false);
        expect(query('pool-editor-7')).toBeNull();
    });

    it('should tag an edited question and offer to revert it to the original', () => {
        setup(view(EDITED), true, 1);
        const reverted = vi.fn();
        component.revert.subscribe(reverted);

        expect(query('pool-edited-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.edit.edited');
        // editors edit as well, so the tag names no role
        expect(hyperionEn.artemisApp.hyperion.quizQuestionPool.edit.edited).toBe('Edited');
        expect(hyperionDe.artemisApp.hyperion.quizQuestionPool.edit.edited).toBe('Bearbeitet');
        expect(query('pool-outdated-7')).toBeNull();
        query('pool-revert-7').nativeElement.click();

        expect(reverted).toHaveBeenCalledWith(7);
    });

    it('should name the editor and the date and time of the last edit in the tooltip of the edited tag', async () => {
        setup(view({ ...EDITED, editorName: 'Grace Hopper' }), true, 1);
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

        const tooltip = await tooltipOf('pool-edited-7');

        expect(tooltip).toContain('artemisApp.hyperion.quizQuestionPool.edit.editedBy');
        expect(tooltip).not.toContain('artemisApp.hyperion.quizQuestionPool.edit.editedOn');
        expect(instant).toHaveBeenCalledWith(
            'artemisApp.hyperion.quizQuestionPool.edit.editedBy',
            expect.objectContaining({ name: 'Grace Hopper', date: expect.stringMatching(/\S/), time: expect.stringMatching(/\d{2}:\d{2}/) }),
        );
    });

    it('should give the date and time of an edit whose editor is unknown', async () => {
        setup(view(EDITED), true, 1);
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

        const tooltip = await tooltipOf('pool-edited-7');

        expect(tooltip).toContain('artemisApp.hyperion.quizQuestionPool.edit.editedOn');
        expect(tooltip).not.toContain('artemisApp.hyperion.quizQuestionPool.edit.editedBy');
        expect(instant).toHaveBeenCalledWith(
            'artemisApp.hyperion.quizQuestionPool.edit.editedOn',
            expect.objectContaining({ date: expect.stringMatching(/\S/), time: expect.stringMatching(/\d{2}:\d{2}/) }),
        );
        expect(instant).not.toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.edit.editedBy', expect.anything());
    });

    it('should tag an edited question whose material changed since as outdated and still offer to revert it', async () => {
        setup(view({ ...EDITED, materialChanged: true }), true, 1);

        expect(query('pool-outdated-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.outdated');
        expect(await tooltipOf('pool-outdated-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.outdatedHint');
        expect(query('pool-revert-7')).not.toBeNull();
        expect(query('pool-edit-7')).not.toBeNull();
    });

    it('should keep the outdated tag on a reverted question, which has nothing to revert', () => {
        setup(view({ materialChanged: true }), true, 1);

        expect(query('pool-outdated-7')).not.toBeNull();
        expect(query('pool-edited-7')).toBeNull();
        expect(query('pool-revert-7')).toBeNull();
    });

    it.each([
        { case: 'an edited question', tags: ['edited'], changes: EDITED },
        { case: 'an excluded and outdated question', tags: ['excluded', 'outdated'], changes: { reviewState: 'EXCLUDED', materialChanged: true } as const },
        { case: 'a reviewed question', tags: ['reviewed'], changes: { reviewedAt: '2026-12-08T10:30:00Z' } },
        { case: 'an edited and reviewed question', tags: ['edited', 'reviewed'], changes: { ...EDITED, reviewedAt: '2026-12-08T10:30:00Z' } },
    ])('should tag $case in its folded title line', ({ tags, changes }) => {
        setup(view(changes, { collapsed: true }), true, 1);
        for (const tag of tags) {
            expect(query(`pool-${tag}-collapsed-7`)).not.toBeNull();
        }

        change({ item: view({}, { collapsed: true }) });
        for (const tag of tags) {
            expect(query(`pool-${tag}-collapsed-7`)).toBeNull();
        }
    });

    it('should keep the folded tags in the row of the title, right after it, and wrap them below in line with the title text', () => {
        setup(view({ ...EDITED, reviewedAt: '2026-12-08T10:30:00Z', reviewState: 'EXCLUDED' }, { collapsed: true }), true, 1);
        const toggle = query('pool-item-toggle-7').nativeElement as HTMLElement;
        const row = toggle.parentElement!;
        const tags = query('pool-reviewed-collapsed-7').nativeElement.closest('div') as HTMLElement;

        // the tags follow the title in its row instead of being pushed to the far end of it
        expect(tags.parentElement).toBe(row);
        expect(toggle.nextElementSibling).toBe(tags);
        expect(toggle.classList).not.toContain('grow');
        expect(tags.querySelectorAll('tumaet-ui-tag')).toHaveLength(3);
        // the row is indented by the width of the arrow, which hangs into the indent, so that wrapped tags line up with the title text
        expect(row.classList).toContain('flex-wrap');
        expect(row.classList).toContain('ps-6');
        expect(toggle.classList).toContain('-ms-6');

        change({ item: view({}, { collapsed: false }) });
        expect(row.classList).not.toContain('flex-wrap');
        expect(row.classList).not.toContain('ps-6');
        expect(toggle.classList).not.toContain('-ms-6');
    });

    it('should explain the folded outdated tag with the hint of the unfolded one', async () => {
        setup(view({ materialChanged: true }, { collapsed: true }), true, 1);

        expect(query('pool-outdated-collapsed-7').componentInstance.severity()).toBe('warn');
        expect(query('pool-outdated-collapsed-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.outdated');
        // the tooltip sits on the element around the tag, as on the unfolded tag
        expect(await tooltipOf(query('pool-outdated-collapsed-7').nativeElement.parentElement)).toContain('artemisApp.hyperion.quizQuestionPool.list.outdatedHint');
    });

    it('should give the folded reviewed tag the severity of a success', () => {
        setup(view({ reviewedAt: '2026-12-08T10:30:00Z' }, { collapsed: true }), true, 1);

        expect(query('pool-reviewed-collapsed-7').componentInstance.severity()).toBe('success');
        expect(query('pool-reviewed-collapsed-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.reviewed');
    });

    it.each([
        {
            tag: 'reviewed',
            changes: { reviewedAt: '2026-12-08T10:30:00Z', reviewerName: 'Ada Lovelace' },
            shown: 'list.reviewedBy',
            hidden: 'list.reviewedOn',
            name: 'Ada Lovelace',
        },
        { tag: 'reviewed', changes: { reviewedAt: '2026-12-08T10:30:00Z' }, shown: 'list.reviewedOn', hidden: 'list.reviewedBy', name: undefined },
        { tag: 'edited', changes: { ...EDITED, editorName: 'Grace Hopper' }, shown: 'edit.editedBy', hidden: 'edit.editedOn', name: 'Grace Hopper' },
        { tag: 'edited', changes: EDITED, shown: 'edit.editedOn', hidden: 'edit.editedBy', name: undefined },
    ])('should name who made the mark and when on hovering the folded $tag tag ($shown)', async ({ tag, changes, shown, hidden, name }) => {
        setup(view(changes, { collapsed: true }), true, 1);
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

        // the tooltip sits on the element around the tag, as on the unfolded tags
        const tooltip = await tooltipOf(query(`pool-${tag}-collapsed-7`).nativeElement.parentElement);

        expect(tooltip).toContain(`artemisApp.hyperion.quizQuestionPool.${shown}`);
        expect(tooltip).not.toContain(`artemisApp.hyperion.quizQuestionPool.${hidden}`);
        const when = { date: expect.stringMatching(/\S/), time: expect.stringMatching(/\d{2}:\d{2}/) };
        expect(instant).toHaveBeenCalledWith(`artemisApp.hyperion.quizQuestionPool.${shown}`, expect.objectContaining(name ? { ...when, name } : when));
    });
});
