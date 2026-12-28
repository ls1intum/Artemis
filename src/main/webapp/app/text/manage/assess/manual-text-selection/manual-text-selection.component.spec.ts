/**
 * Tests for ManualTextSelectionComponent.
 * This test suite verifies the manual text selection functionality including:
 * - Word parsing and display
 * - Word index calculation
 * - Word selection handling and reversal
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ManualTextSelectionComponent } from 'app/text/manage/assess/manual-text-selection/manual-text-selection.component';
import { TextBlock } from 'app/text/shared/entities/text-block.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import { TextBlockRefGroup } from 'app/text/manage/assess/manual-textblock-selection/manual-textblock-selection.component';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';

describe('ManualTextSelectionComponent', () => {
    let component: ManualTextSelectionComponent;
    let fixture: ComponentFixture<ManualTextSelectionComponent>;

    const submission = {
        submissionExerciseType: SubmissionExerciseType.TEXT,
        id: 2278,
        submitted: true,
        type: SubmissionType.MANUAL,
        text: 'First last text. Second text.',
    } as unknown as TextSubmission;

    const blocks = [
        {
            text: 'First last text. Second text.',
            startIndex: 0,
            endIndex: 16,
            submissionId: submission.id,
        } as any as TextBlock,
    ];
    const textBlockRefs = new TextBlockRef(blocks[0]);

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ManualTextSelectionComponent],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(ManualTextSelectionComponent);
                component = fixture.componentInstance;
                // Use setInput for signal inputs
                fixture.componentRef.setInput('textBlockRefGroup', new TextBlockRefGroup(textBlockRefs));
                fixture.componentRef.setInput('submission', submission);
                fixture.detectChanges();
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set words correctly', () => {
        expect(component.submissionWords()).toEqual(['First', 'last', 'text.']);
    });

    it('should calculate word indices correctly', () => {
        component.calculateIndex(1);

        expect(component.currentWordIndex).toBe(6);
    });

    it('should reverse word entries if the tutor clicks on the last word first', () => {
        component.selectedWords = [{ word: 'last', index: 6 }];
        component.currentWordIndex = 0;
        component.selectWord('first');

        expect(component.selectedWords[0]).toEqual({ word: 'first', index: 0 });
        expect(component.selectedWords[1]).toEqual({ word: 'last', index: 6 });
    });

    it('should emit the selected words when a text block is selected manually', () => {
        component.ready = true;
        const didSelectWordSpy = vi.spyOn(component.didSelectWord, 'emit');
        component.selectWord('lastWord');
        fixture.changeDetectorRef.detectChanges();
        expect(didSelectWordSpy).toHaveBeenCalledExactlyOnceWith(component.selectedWords);
    });
});
