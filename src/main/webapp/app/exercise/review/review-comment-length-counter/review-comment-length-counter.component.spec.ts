import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';

import { ReviewCommentLengthCounterComponent } from 'app/exercise/review/review-comment-length-counter/review-comment-length-counter.component';
import { REVIEW_COMMENT_TEXT_MAX_LENGTH } from 'app/exercise/shared/entities/review/comment-content.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ReviewCommentLengthCounterComponent', () => {
    let fixture: ComponentFixture<ReviewCommentLengthCounterComponent>;

    const counter = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="review-comment-length-counter"]');

    const render = (text: string) => {
        fixture.componentRef.setInput('text', text);
        fixture.detectChanges();
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ReviewCommentLengthCounterComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(ReviewCommentLengthCounterComponent);
    });

    it('should stay hidden while the text is far from the limit', () => {
        render('A short review comment');

        expect(counter()).toBeNull();
    });

    it('should appear once the text comes close to the limit', () => {
        render('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH * 0.8));

        expect(counter()).not.toBeNull();
        expect(counter()!.classList).toContain('text-muted-color');
        expect(counter()!.style.color).toBe('');
    });

    it('should be highlighted once the text reaches the limit', () => {
        render('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH));

        expect(counter()!.style.color).toBe('var(--danger)');
    });

    it('should lose the highlight again when the text drops below the limit', () => {
        render('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH));
        render('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH - 1));

        expect(counter()).not.toBeNull();
        expect(counter()!.style.color).toBe('');
    });

    it('should disappear again when the text gets shorter', () => {
        render('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH));
        render('a'.repeat(100));

        expect(counter()).toBeNull();
    });
});
