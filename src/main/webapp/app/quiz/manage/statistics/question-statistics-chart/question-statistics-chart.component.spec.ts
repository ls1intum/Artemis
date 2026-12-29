import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizStatisticBarComponent } from 'app/quiz/manage/statistics/quiz-statistic-bar/quiz-statistic-bar.component';
import { QuestionStatisticsChartComponent } from './question-statistics-chart.component';

describe('question statistics chart', () => {
    let fixture: ComponentFixture<QuestionStatisticsChartComponent>;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(QuestionStatisticsChartComponent);
        fixture.componentRef.setInput('rows', [
            { letter: 'A', solution: 'Client', invalid: false },
            { letter: 'B', invalid: true },
        ]);
        fixture.componentRef.setInput('data', [2, 1]);
        fixture.componentRef.setInput('participants', 4);
        fixture.detectChanges();
    });

    const rows = () => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('li'));
    const states = () => fixture.debugElement.queryAll(By.directive(QuizStatisticBarComponent)).map((bar) => bar.componentInstance.state());

    it('shows one row for each element and its solution only on request', () => {
        expect(rows()).toHaveLength(2);
        expect(rows()[0].textContent).toContain('2 (50%)');
        expect(rows()[0].textContent).not.toContain('Client');
        expect(rows()[1].textContent).toContain('1 (25%)');
        expect(states()).toEqual(['neutral', 'invalid']);

        fixture.componentRef.setInput('showSolution', true);
        fixture.detectChanges();

        expect(rows()[0].textContent).toContain('Client');
        expect(states()).toEqual(['correct', 'invalid']);
        expect(fixture.nativeElement.querySelectorAll('button')[0].textContent).toContain('hideSampleSolution');
    });

    it('updates the participants and emits solution and rating changes from the buttons', () => {
        const solution = vi.fn();
        const rating = vi.fn();
        fixture.componentInstance.toggleSolution.subscribe(solution);
        fixture.componentInstance.toggleRated.subscribe(rating);
        const buttons = fixture.nativeElement.querySelectorAll('button');
        buttons[0].click();
        buttons[1].click();
        expect(solution).toHaveBeenCalledOnce();
        expect(rating).toHaveBeenCalledOnce();

        fixture.componentRef.setInput('participants', 8);
        fixture.componentRef.setInput('rated', false);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="quiz-statistic-participants"]').textContent).toContain('8');
        expect(rows()[0].textContent).toContain('2 (25%)');
        expect(buttons[1].textContent).toContain('artemisApp.showStatistic.switchToRated');
    });
});
