import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { SpanType } from 'app/exercise/shared/entities/statistics.model';
import { CourseManagementStatisticsComponent } from 'app/course/manage/statistics/course-management-statistics.component';
import { StatisticsService } from 'app/exercise/statistics-graph/service/statistics.service';
import { of } from 'rxjs';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { StatisticsAverageScoreGraphComponent } from 'app/exercise/statistics-graph/average-score-graph/statistics-average-score-graph.component';

describe('CourseManagementStatisticsComponent', () => {
    let fixture: ComponentFixture<CourseManagementStatisticsComponent>;
    let component: CourseManagementStatisticsComponent;
    let service: StatisticsService;

    const returnValue = {
        averageScoreOfCourse: 75,
        averageScoresOfExercises: [
            { exerciseId: 1, exerciseName: 'PatternsExercise', averageScore: 50, exerciseType: ExerciseType.PROGRAMMING },
            { exerciseId: 2, exerciseName: 'MorePatterns', averageScore: 50, exerciseType: ExerciseType.MODELING },
        ],
    };

    beforeEach(async () => {
        TestBed.configureTestingModule({
            imports: [RouterModule.forRoot([]), CourseManagementStatisticsComponent],
            providers: [
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ courseId: 123 }) },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        await TestBed.compileComponents();
        fixture = TestBed.createComponent(CourseManagementStatisticsComponent);
        component = fixture.componentInstance;
        service = TestBed.inject(StatisticsService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        const statisticsService = vi.spyOn(service, 'getCourseStatistics').mockReturnValue(of(returnValue));
        fixture.detectChanges();
        expect(statisticsService).toHaveBeenCalledOnce();
    });

    it('should show the average scores that the server sends', () => {
        fixture.detectChanges();
        TestBed.inject(HttpTestingController)
            .expectOne({ method: 'GET', url: '/api/core/management/statistics/course-statistics?courseId=123' })
            .flush({
                averageScoreOfCourse: 40,
                averageScoresOfExercises: [
                    { exerciseId: 2, exerciseName: 'Upload', averageScore: 80, exerciseType: 'file-upload', categories: ['{"category":"Week 1","color":"#6ae8ac"}'] },
                    { exerciseId: 1, exerciseName: 'Patterns', averageScore: 0, exerciseType: 'quiz' },
                ],
            });
        fixture.detectChanges();

        const graph: StatisticsAverageScoreGraphComponent = fixture.debugElement.query(By.directive(StatisticsAverageScoreGraphComponent)).componentInstance;
        expect(graph.courseAverage()).toBe(40);
        expect(graph.chartEntries()).toEqual([
            { name: 'Patterns', value: 0, exerciseType: ExerciseType.QUIZ, exerciseId: 1 },
            { name: 'Upload', value: 80, exerciseType: ExerciseType.FILE_UPLOAD, exerciseId: 2 },
        ]);
        expect(graph.exerciseTypeFilter.typeSet).toEqual(new Set([ExerciseType.QUIZ, ExerciseType.FILE_UPLOAD]));
        expect(graph.chartCategoryFilter.exerciseCategories).toEqual(new Set(['Week 1']));
        expect(graph.chartCategoryFilter.exercisesWithoutCategoriesPresent).toBe(true);
    });

    it('should trigger when tab changed', async () => {
        vi.spyOn(service, 'getCourseStatistics').mockReturnValue(of(returnValue));
        const tabSpy = vi.spyOn(component, 'onTabChanged');
        fixture.detectChanges();

        const buttons: HTMLButtonElement[] = Array.from(fixture.debugElement.nativeElement.querySelectorAll('tumaet-ui-select-button button'));
        buttons.find((button) => button.textContent?.trim() === 'statistics.span.month')!.click();

        await fixture.whenStable();
        expect(tabSpy).toHaveBeenCalledOnce();
        expect(component.currentSpan()).toBe(SpanType.MONTH);
    });
});
