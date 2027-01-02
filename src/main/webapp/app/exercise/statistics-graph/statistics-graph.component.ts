import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { StatisticsService } from 'app/exercise/statistics-graph/service/statistics.service';
import { StatisticsApi } from 'app/openapi/api/statistics-api';
import dayjs from 'dayjs/esm';
import { GraphColors, Graphs, SpanType, StatisticsView } from 'app/exercise/shared/entities/statistics.model';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { yAxisTickFormatting } from 'app/exercise/statistics-graph/util/statistics-graph.utils';
import { TranslateService } from '@ngx-translate/core';
import { ChartSeriesEntry } from 'app/shared-ui/chart/chart-data.model';
import { singleSeriesChart } from 'app/shared-ui/chart/tum-aet-ui-chart-adapters';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiBarChartComponent, TumAetUiBarChartConfig } from '@tumaet/ui-angular/chart';
import { EMPTY, Observable, Subject, catchError, switchMap } from 'rxjs';

@Component({
    selector: 'jhi-statistics-graph',
    templateUrl: './statistics-graph.component.html',
    imports: [FaIconComponent, TumAetUiBarChartComponent, ArtemisTranslatePipe],
})
export class StatisticsGraphComponent {
    private service = inject(StatisticsService);
    private readonly statisticsApi = inject(StatisticsApi);
    private translateService = inject(TranslateService);

    readonly graphType = input.required<Graphs>();
    readonly currentSpan = input.required<SpanType>();
    readonly statisticsView = input.required<StatisticsView>();
    readonly entityId = input<number>();

    // Html properties
    LEFT = false;
    RIGHT = true;
    SpanType = SpanType;
    // Histogram related properties
    readonly chartName = signal<string>(undefined!);
    readonly chartTime = signal<string>(undefined!);
    // Data
    barChartLabels: string[] = [];
    dataForSpanType: number[] = [];

    readonly chartEntries = signal<ChartSeriesEntry[]>([]);
    tooltipTranslation = '';
    readonly yScaleMax = signal<number | undefined>(undefined);

    private readonly chartColors = [GraphColors.DARK_BLUE];

    readonly chartData = computed(() => singleSeriesChart(this.chartEntries(), this.chartColors));
    readonly chartConfig = computed<TumAetUiBarChartConfig>(() => ({
        yAxis: { max: this.yScaleMax(), tickFormatter: (value) => yAxisTickFormatting(String(value)) },
        tooltip: {
            label: (item) => `${this.translateService.instant(this.tooltipTranslation)}: ${item.value}`,
        },
        dataLabels: { formatter: (value) => `${value}` },
    }));

    // Left arrow -> decrease, right arrow -> increase
    private currentPeriod = 0;
    /** Requests for the chart data; a new request cancels the previous one, so a late response cannot overwrite newer data. */
    private readonly chartDataRequests = new Subject<Observable<number[]>>();

    // Icons
    faArrowLeft = faArrowLeft;
    faArrowRight = faArrowRight;

    constructor() {
        this.translateService.onLangChange.pipe(takeUntilDestroyed()).subscribe(() => {
            this.onSystemLanguageChange();
        });
        this.chartDataRequests
            .pipe(
                // A failed request is reported by the HTTP error handling; it must not end the subscription, or the chart would not load again.
                switchMap((request) => request.pipe(catchError(() => EMPTY))),
                takeUntilDestroyed(),
            )
            .subscribe((res: number[]) => {
                this.dataForSpanType = res;
                this.pushToData();
            });
        effect(() => {
            this.setupAndInitializeChart();
        });
    }

    private setupAndInitializeChart(): void {
        this.barChartLabels = [];
        this.currentPeriod = 0;
        this.chartName.set(`statistics.${this.graphType().toString().toLowerCase()}`);
        this.tooltipTranslation = `statistics.${this.graphType().toString().toLowerCase()}Title`;
        this.initializeChart();
    }

    private initializeChart(): void {
        this.createLabels();
        if (this.statisticsView() === StatisticsView.ARTEMIS) {
            this.chartDataRequests.next(this.service.getChartData(this.currentSpan(), this.currentPeriod, this.graphType()));
        } else {
            const entityId = this.entityId();
            // Without an entity there is nothing to request, but a pending response for the previous chart must not arrive either.
            this.chartDataRequests.next(
                entityId === undefined
                    ? EMPTY
                    : this.statisticsApi.getChartData(`${this.currentSpan()}`, this.currentPeriod, `${this.graphType()}`, `${this.statisticsView()}`, entityId),
            );
        }
    }

    private createLabels(): void {
        const now = dayjs();
        let startDate;
        let endDate;
        switch (this.currentSpan()) {
            case SpanType.DAY:
                for (let i = 0; i < 24; i++) {
                    this.barChartLabels[i] = `${i}:00-${i + 1}:00`;
                }
                this.chartTime.set(now.add(this.currentPeriod, 'days').format('DD.MM.YYYY'));
                break;
            case SpanType.WEEK:
                this.barChartLabels = this.getWeekdays();
                startDate = dayjs().add(this.currentPeriod, 'weeks').subtract(6, 'days').format('DD.MM.YYYY');
                endDate = dayjs().add(this.currentPeriod, 'weeks').format('DD.MM.YYYY');
                this.chartTime.set(startDate + ' - ' + endDate);
                break;
            case SpanType.MONTH:
                startDate = dayjs().subtract(1 - this.currentPeriod, 'months');
                endDate = dayjs().subtract(-this.currentPeriod, 'months');
                this.barChartLabels = this.getLabelsForMonth(endDate.diff(startDate, 'days'));
                this.chartTime.set(
                    now
                        .add(this.currentPeriod, 'months')
                        .subtract(Math.floor(this.barChartLabels.length / 2.0) - 1, 'days')
                        .format('MMMM YYYY'),
                );
                break;
            case SpanType.QUARTER:
                startDate = dayjs().subtract(11 + 12 * -this.currentPeriod, 'weeks');
                endDate = this.currentPeriod !== 0 ? dayjs().subtract(12 * -this.currentPeriod, 'weeks') : dayjs();

                let currentWeek;
                for (let i = 0; i < 12; i++) {
                    currentWeek = dayjs()
                        .subtract(11 + 12 * -this.currentPeriod - i, 'weeks')
                        .isoWeekday(1)
                        .isoWeek();
                    this.barChartLabels[i] = this.translateService.instant('calendar_week') + ' ' + currentWeek;
                }
                this.chartTime.set(startDate.isoWeekday(1).format('DD.MM.YYYY') + ' - ' + endDate.isoWeekday(7).format('DD.MM.YYYY'));
                break;
            case SpanType.YEAR:
                this.barChartLabels = this.getMonths();
                this.chartTime.set(now.add(this.currentPeriod, 'years').subtract(5, 'months').format('YYYY'));
                break;
        }
    }

    private getMonths(): string[] {
        const currentMonth = dayjs().month();
        const year = [
            this.translateService.instant('months.january'),
            this.translateService.instant('months.february'),
            this.translateService.instant('months.march'),
            this.translateService.instant('months.april'),
            this.translateService.instant('months.may'),
            this.translateService.instant('months.june'),
            this.translateService.instant('months.july'),
            this.translateService.instant('months.august'),
            this.translateService.instant('months.september'),
            this.translateService.instant('months.october'),
            this.translateService.instant('months.november'),
            this.translateService.instant('months.december'),
        ];
        const back = year.slice(currentMonth + 1, year.length);
        const front = year.slice(0, currentMonth + 1);
        return back.concat(front);
    }

    private getLabelsForMonth(daysInMonth: number): string[] {
        const days: string[] = [];

        for (let i = 0; i < daysInMonth; i++) {
            days.push(
                dayjs()
                    .subtract(-this.currentPeriod, 'months')
                    .subtract(daysInMonth - 1 - i, 'days')
                    .format('DD.MM'),
            );
        }
        return days;
    }

    private getWeekdays(): string[] {
        const currentDay = dayjs().day();
        const days = [
            this.translateService.instant('weekdays.monday'),
            this.translateService.instant('weekdays.tuesday'),
            this.translateService.instant('weekdays.wednesday'),
            this.translateService.instant('weekdays.thursday'),
            this.translateService.instant('weekdays.friday'),
            this.translateService.instant('weekdays.saturday'),
            this.translateService.instant('weekdays.sunday'),
        ];
        const back = days.slice(currentDay, days.length);
        const front = days.slice(0, currentDay);
        return back.concat(front);
    }

    public switchTimeSpan(index: boolean): void {
        if (index) {
            this.currentPeriod += 1;
        } else {
            this.currentPeriod -= 1;
        }
        this.initializeChart();
    }

    /**
     * Converts the data retrieved from the service to chart series entries
     * and publishes them to the chart.
     * Then, computes the upper limit for the y-axis of the chart.
     */
    private pushToData(): void {
        this.chartEntries.set(this.dataForSpanType.map((score, index) => ({ name: this.barChartLabels[index], value: score })));
        this.yScaleMax.set(Math.max(3, ...this.dataForSpanType));
    }

    /**
     * Handles the update of the data labels if the user changes the system language
     */
    private onSystemLanguageChange(): void {
        this.createLabels();
        this.chartEntries.update((entries) => entries.map((entry, index) => ({ name: this.barChartLabels[index], value: entry.value })));
    }
}
