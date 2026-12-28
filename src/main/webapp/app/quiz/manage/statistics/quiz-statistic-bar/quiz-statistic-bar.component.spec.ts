import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { QuizStatisticBarComponent } from './quiz-statistic-bar.component';

describe('QuizStatisticBarComponent', () => {
    it.each([
        { value: 53, participants: 64, width: '82.8%', text: '53 (82.8%)' },
        { value: 64, participants: 64, width: '100%', text: '64 (100%)' },
        // no division by zero before the first participation
        { value: 0, participants: 0, width: '0%', text: '0 (0%)' },
    ])('shows $value of $participants participants', ({ value, participants, width, text }) => {
        const fixture = TestBed.createComponent(QuizStatisticBarComponent);
        fixture.componentRef.setInput('value', value);
        fixture.componentRef.setInput('participants', participants);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[aria-hidden] > div').style.width).toBe(width);
        expect(fixture.nativeElement.querySelector('span').textContent).toBe(text);
    });
});
