import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { StatisticsGraphComponent } from 'app/exercise/statistics-graph/statistics-graph.component';
import { StatisticsService } from 'app/exercise/statistics-graph/service/statistics.service';
import { Graphs, SpanType, StatisticsView } from 'app/exercise/shared/entities/statistics.model';
import dayjs from 'dayjs/esm';
import { Subject, of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { vi } from 'vitest';

describe('StatisticsGraphComponent', () => {
    let fixture: ComponentFixture<StatisticsGraphComponent>;
    let component: StatisticsGraphComponent;
    let service: StatisticsService;
    let httpMock: HttpTestingController;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [StatisticsGraphComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient(), provideHttpClientTesting()],
        }).compileComponents();
        fixture = TestBed.createComponent(StatisticsGraphComponent);
        component = fixture.componentInstance;
        service = TestBed.inject(StatisticsService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        vi.clearAllMocks();
    });

    it('should initialize', () => {
        let graphData: number[];
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('statisticsView', StatisticsView.ARTEMIS);
        let arrayLength = 0;
        const getChartDataMock = vi.spyOn(service, 'getChartData');

        for (const span of Object.values(SpanType)) {
            switch (span) {
                case SpanType.DAY:
                    arrayLength = 24;
                    break;
                case SpanType.WEEK:
                    arrayLength = 7;
                    break;
                case SpanType.MONTH:
                    arrayLength = dayjs().diff(dayjs().subtract(1, 'months'), 'days');
                    break;
                case SpanType.QUARTER:
                    arrayLength = 12;
                    break;
                case SpanType.YEAR:
                    arrayLength = 12;
                    break;
            }
            graphData = [];
            for (let i = 0; i < arrayLength; i++) {
                graphData[i] = i + 1;
            }
            getChartDataMock.mockReturnValue(of(graphData));

            fixture.componentRef.setInput('currentSpan', span);
            fixture.detectChanges();

            expect(component.dataForSpanType).toEqual(graphData);
            graphData.forEach((data, index) => {
                expect(component.chartEntries()[index].value).toBe(data);
            });
            expect(component.currentSpan()).toEqual(span);
        }
    });

    it('should initialize after changes', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('statisticsView', StatisticsView.COURSE);
        fixture.componentRef.setInput('entityId', 1);
        fixture.componentRef.setInput('currentSpan', SpanType.DAY);
        const graphData = [];
        for (let i = 0; i < 24; i++) {
            graphData[i] = i + 1;
        }

        fixture.detectChanges();
        const req = httpMock.expectOne({ method: 'GET' });
        req.flush([...graphData]);

        expect(component.dataForSpanType).toEqual(graphData);
        expect(component.currentSpan()).toEqual(SpanType.DAY);
    });

    it('should switch time span', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', StatisticsView.ARTEMIS);
        const graphData = [1, 2, 3, 4, 5, 6, 8];
        vi.spyOn(service, 'getChartData').mockReturnValue(of(graphData));

        fixture.detectChanges();

        component.switchTimeSpan(true);

        expect(component.dataForSpanType).toEqual(graphData);
    });

    it('should cancel the request for the previous span when the span changes', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', StatisticsView.COURSE);
        fixture.componentRef.setInput('entityId', 1);
        fixture.detectChanges();
        const weekRequest = httpMock.expectOne({ method: 'GET' });

        fixture.componentRef.setInput('currentSpan', SpanType.DAY);
        fixture.detectChanges();
        const dayRequest = httpMock.expectOne({ method: 'GET' });
        const dayData = Array.from({ length: 24 }, (_, index) => index + 1);
        dayRequest.flush(dayData);

        expect(weekRequest.cancelled).toBe(true);
        expect(component.dataForSpanType).toEqual(dayData);
        expect(component.chartEntries()).toHaveLength(24);
    });

    it('should not apply a response for a previous period after switching the period', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', StatisticsView.ARTEMIS);
        const currentPeriod = new Subject<number[]>();
        const previousPeriod = new Subject<number[]>();
        vi.spyOn(service, 'getChartData').mockReturnValueOnce(currentPeriod).mockReturnValueOnce(previousPeriod);
        fixture.detectChanges();

        component.switchTimeSpan(false);
        previousPeriod.next([1, 1, 1, 1, 1, 1, 1]);
        currentPeriod.next([9, 9, 9, 9, 9, 9, 9]);

        expect(component.dataForSpanType).toEqual([1, 1, 1, 1, 1, 1, 1]);
    });

    it('should load the chart again after a request failed', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', StatisticsView.COURSE);
        fixture.componentRef.setInput('entityId', 1);
        fixture.detectChanges();
        httpMock.expectOne({ method: 'GET' }).flush(null, { status: 500, statusText: 'Internal Server Error' });

        fixture.componentRef.setInput('currentSpan', SpanType.DAY);
        fixture.detectChanges();
        const dayData = Array.from({ length: 24 }, (_, index) => index + 1);
        httpMock.expectOne({ method: 'GET' }).flush(dayData);

        expect(component.dataForSpanType).toEqual(dayData);
    });

    it.each([
        [StatisticsView.COURSE, 12],
        [StatisticsView.EXERCISE, 7],
    ])('should ask for the previous period of one %s with a negative index', (view, entityId) => {
        fixture.componentRef.setInput('graphType', Graphs.ACTIVE_USERS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', view);
        fixture.componentRef.setInput('entityId', entityId);
        fixture.detectChanges();
        httpMock
            .expectOne(`/api/core/management/statistics/data-for-content?span=WEEK&periodIndex=0&graphType=ACTIVE_USERS&view=${view}&entityId=${entityId}`)
            .flush([1, 2, 3, 4, 5, 6, 7]);

        component.switchTimeSpan(component.LEFT);

        httpMock
            .expectOne(`/api/core/management/statistics/data-for-content?span=WEEK&periodIndex=-1&graphType=ACTIVE_USERS&view=${view}&entityId=${entityId}`)
            .flush([7, 6, 5, 4, 3, 2, 1]);
        expect(component.dataForSpanType).toEqual([7, 6, 5, 4, 3, 2, 1]);
    });

    it('should not apply a response that arrives after the component was destroyed', () => {
        fixture.componentRef.setInput('graphType', Graphs.SUBMISSIONS);
        fixture.componentRef.setInput('currentSpan', SpanType.WEEK);
        fixture.componentRef.setInput('statisticsView', StatisticsView.COURSE);
        fixture.componentRef.setInput('entityId', 1);
        fixture.detectChanges();
        const request = httpMock.expectOne({ method: 'GET' });

        fixture.destroy();

        expect(request.cancelled).toBe(true);
        expect(component.chartEntries()).toEqual([]);
    });
});
