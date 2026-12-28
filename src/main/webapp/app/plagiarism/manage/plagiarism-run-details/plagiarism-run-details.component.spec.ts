import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CUSTOM_ELEMENTS_SCHEMA, NO_ERRORS_SCHEMA } from '@angular/core';
import { Range } from 'app/foundation/util/utils';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { PlagiarismRunDetailsComponent } from 'app/plagiarism/manage/plagiarism-run-details/plagiarism-run-details.component';
import { PlagiarismInspectorService } from 'app/plagiarism/manage/plagiarism-inspector/plagiarism-inspector.service';
import dayjs from 'dayjs/esm';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { DatePipe } from '@angular/common';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiChartSelectEvent, TumAetUiChartTooltipConfig } from '@tumaet/ui-angular/chart';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { PlagiarismStatus } from 'app/plagiarism/shared/entities/PlagiarismStatus';
import { PlagiarismResult } from 'app/plagiarism/shared/entities/PlagiarismResult';
import { GraphColors } from 'app/exercise/shared/entities/statistics.model';

describe('Plagiarism Run Details', () => {
    let comp: PlagiarismRunDetailsComponent;
    let fixture: ComponentFixture<PlagiarismRunDetailsComponent>;

    let injectorService: PlagiarismInspectorService;

    const plagiarismResult = {
        duration: 5200,
        similarityDistribution: [24, 18, 16, 13, 7, 9, 5, 4, 0, 1],
    } as any;

    beforeEach(async () => {
        TestBed.overrideComponent(PlagiarismRunDetailsComponent, {
            set: {
                imports: [DatePipe, ArtemisDatePipe, ArtemisTranslatePipe],
                schemas: [CUSTOM_ELEMENTS_SCHEMA],
            },
        });
        await TestBed.configureTestingModule({
            schemas: [NO_ERRORS_SCHEMA],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(PlagiarismRunDetailsComponent);
        comp = fixture.componentInstance;

        injectorService = TestBed.inject(PlagiarismInspectorService);
    });

    afterEach(() => {
        vi.resetAllMocks();
    });

    it('updates chart data on changes', () => {
        vi.spyOn(comp, 'updateChartDataSet');
        vi.spyOn(injectorService, 'filterComparisons').mockReturnValue([]);

        // The constructor effect rebuilds the chart whenever plagiarismResult() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismResult', plagiarismResult);
        fixture.detectChanges();

        expect(comp.updateChartDataSet).toHaveBeenCalledOnce();
        for (let i = 0; i < 10; i++) {
            expect(comp.chartEntries()[i].value).toBe(plagiarismResult.similarityDistribution[i]);
        }
    });

    it('updates the chart data correctly', () => {
        expect(comp.chartEntries()).toHaveLength(0);

        comp.updateChartDataSet([0, 1, 2, 3, 4, 5, 6, 7, 8, 9]);

        expect(comp.chartEntries()).toHaveLength(10);
    });

    it('sets BucketDTOs', () => {
        const filterComparisonsMock = vi.spyOn(injectorService, 'filterComparisons').mockReturnValue([]);

        // The constructor effect rebuilds the buckets whenever plagiarismResult() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('plagiarismResult', plagiarismResult);
        fixture.detectChanges();

        expect(filterComparisonsMock).toHaveBeenCalledTimes(10);
        expect(comp.bucketDTOs).toHaveLength(10);
    });

    it.each([0, 10, 20, 30, 40, 50, 60, 70, 80, 90])('emits the correct range if bar is selected', (minimumBorder: number) => {
        const similaritySelectedStub = vi.spyOn(comp.similaritySelected, 'emit').mockImplementation(() => {});
        const maximumBorder = minimumBorder + 10;

        comp.updateChartDataSet(plagiarismResult.similarityDistribution);
        const event: TumAetUiChartSelectEvent = { seriesIndex: 0, index: minimumBorder / 10, label: `[${minimumBorder}%-${maximumBorder}%)` };

        comp.onSelect(event);

        expect(similaritySelectedStub).toHaveBeenCalledOnce();
        expect(similaritySelectedStub).toHaveBeenCalledWith(new Range(minimumBorder, maximumBorder));
        vi.restoreAllMocks();
    });

    it('does not emit a range if the click did not hit a bar', () => {
        const similaritySelectedStub = vi.spyOn(comp.similaritySelected, 'emit').mockImplementation(() => {});

        comp.updateChartDataSet(plagiarismResult.similarityDistribution);
        comp.onSelect({ seriesIndex: 0, index: 0 });

        expect(similaritySelectedStub).not.toHaveBeenCalled();
    });

    it.each([1, 2, 3])('return correct bucketDTO', (label: number) => {
        comp.chartLabels = ['1', '2', '3'];
        comp.bucketDTOs = [
            { confirmed: 1, denied: 1, open: 1 },
            { confirmed: 2, denied: 2, open: 2 },
            { confirmed: 3, denied: 3, open: 3 },
        ];

        const result = comp.getBucketDTO(label.toString());

        expect(result.confirmed).toBe(label);
        expect(result.denied).toBe(label);
        expect(result.open).toBe(label);
    });

    it('displays the created date (startedAt) in short format without timezone shift', () => {
        const created = dayjs('2024-09-01T10:15:00.000Z');
        const locale = navigator.language || 'en';
        const expected = created.locale(locale).format(ArtemisDatePipe.format(locale, 'short'));

        fixture.componentRef.setInput('plagiarismResult', { ...plagiarismResult, createdDate: created } as any);
        fixture.detectChanges();

        const startedAtInfo: HTMLElement = fixture.nativeElement.querySelector('.plagiarism-run-details-stats-item:nth-child(5) .plagiarism-run-details-info');
        expect(startedAtInfo.textContent?.trim()).toBe(expected);
    });

    it('formats duration as HH:mm:ss in GMT', () => {
        const durationMs = 5200; // 5.2 seconds
        fixture.componentRef.setInput('plagiarismResult', { ...plagiarismResult, duration: durationMs } as any);
        fixture.detectChanges();

        const expected = new Date(durationMs).toISOString().substring(11, 19);

        const durationInfo: HTMLElement = fixture.nativeElement.querySelector('.plagiarism-run-details-stats-item:nth-child(4) .plagiarism-run-details-info.duration');
        expect(durationInfo.textContent?.trim()).toBe(expected);
    });

    it('shows empty created date when not provided', () => {
        fixture.componentRef.setInput('plagiarismResult', { ...plagiarismResult, createdDate: undefined } as any);
        fixture.detectChanges();

        const startedAtInfo: HTMLElement = fixture.nativeElement.querySelector('.plagiarism-run-details-stats-item:nth-child(5) .plagiarism-run-details-info');
        expect(startedAtInfo.textContent?.trim()).toBe('');
    });

    it('does not rebuild the chart while no plagiarism result is set', () => {
        const updateSpy = vi.spyOn(comp, 'updateChartDataSet');

        // The effect runs on change detection but must skip its work while plagiarismResult() is undefined.
        fixture.detectChanges();

        expect(updateSpy).not.toHaveBeenCalled();
    });

    it('falls back to empty arrays when the result has neither comparisons nor a similarity distribution', () => {
        const filterComparisonsMock = vi.spyOn(injectorService, 'filterComparisons').mockReturnValue([]);

        fixture.componentRef.setInput('plagiarismResult', { duration: 0 } as any);
        fixture.detectChanges();

        expect(filterComparisonsMock).toHaveBeenCalledTimes(10);
        expect(comp.bucketDTOs).toHaveLength(10);
        expect(comp.chartEntries()).toHaveLength(0);
    });

    it('builds the tooltip title and label lines via the chart options callbacks', () => {
        vi.spyOn(injectorService, 'filterComparisons').mockReturnValue([]);
        fixture.componentRef.setInput('plagiarismResult', plagiarismResult);
        fixture.detectChanges();

        const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

        // title(): empty string when nothing is hovered, otherwise a (translated) string.
        expect(tooltip.title!([])).toBe('');
        expect(typeof tooltip.title!([{ seriesIndex: 0, index: 0, label: '[0%-10%)', value: 5 }])).toBe('string');

        // label(): a known bucket label with data present produces the five detail lines.
        const knownLabelLines = tooltip.label!({ seriesIndex: 0, index: 0, label: '[0%-10%)', value: 24 });
        expect(knownLabelLines).toHaveLength(5);

        // label(): an unknown label hits the bucketDTO?.x ?? 0 fallback.
        const fallbackLines = tooltip.label!({ seriesIndex: 0, index: 0, label: 'unknown', value: 0 });
        expect(fallbackLines).toHaveLength(5);
    });

    it('reports a zero portion in the tooltip label when no plagiarisms were detected', () => {
        vi.spyOn(injectorService, 'filterComparisons').mockReturnValue([]);
        // An all-zero distribution keeps totalDetectedPlagiarisms at 0, exercising the "> 0 ? … : 0" branch.
        fixture.componentRef.setInput('plagiarismResult', { duration: 0, similarityDistribution: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] } as any);
        fixture.detectChanges();

        const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;
        const lines = tooltip.label!({ seriesIndex: 0, index: 0, label: '[0%-10%)', value: 0 });

        expect(lines).toHaveLength(5);
    });

    describe('similarity buckets and tooltips', () => {
        const comparison = (similarity: number, status: PlagiarismStatus) => ({ similarity, status }) as PlagiarismComparison;

        const resultWithComparisons = {
            similarityDistribution: [3, 1, 0, 0, 0, 0, 0, 0, 0, 2],
            comparisons: [
                comparison(5, PlagiarismStatus.CONFIRMED),
                comparison(7, PlagiarismStatus.DENIED),
                comparison(9.9, PlagiarismStatus.NONE),
                comparison(10, PlagiarismStatus.CONFIRMED),
                comparison(95, PlagiarismStatus.NONE),
                comparison(100, PlagiarismStatus.DENIED),
            ],
        } as PlagiarismResult;

        it('defines ten similarity ranges and highlights the two highest in red', () => {
            expect(comp.chartLabels).toEqual(['[0%-10%)', '[10%-20%)', '[20%-30%)', '[30%-40%)', '[40%-50%)', '[50%-60%)', '[60%-70%)', '[70%-80%)', '[80%-90%)', '[90%-100%]']);
            expect(comp.chartColors).toEqual([...Array(8).fill(GraphColors.LIGHT_BLUE), GraphColors.RED, GraphColors.RED]);
        });

        it('counts confirmed, denied and open comparisons per similarity range', () => {
            fixture.componentRef.setInput('plagiarismResult', resultWithComparisons);
            fixture.detectChanges();

            expect(comp.bucketDTOs[0]).toEqual({ confirmed: 1, denied: 1, open: 1 });
            expect(comp.bucketDTOs[1]).toEqual({ confirmed: 1, denied: 0, open: 0 });
            expect(comp.bucketDTOs[9]).toEqual({ confirmed: 0, denied: 1, open: 1 });
            for (let i = 2; i < 9; i++) {
                expect(comp.bucketDTOs[i]).toEqual({ confirmed: 0, denied: 0, open: 0 });
            }
        });

        it('labels each bar with its range and sums up all detected pairs', () => {
            comp.updateChartDataSet([4, 6]);

            expect(comp.chartEntries()).toEqual([
                { name: '[0%-10%)', value: 4 },
                { name: '[10%-20%)', value: 6 },
            ]);
            expect(comp.totalDetectedPlagiarisms).toBe(10);
        });

        it('shows the number of identified pairs in the tooltip title', () => {
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

            tooltip.title!([{ seriesIndex: 0, index: 1, label: '[10%-20%)', value: 7 }]);

            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.numberIdentifiedPairs', { amount: 7 });
        });

        it('shows the case states and the portion of all pairs in the tooltip label', () => {
            fixture.componentRef.setInput('plagiarismResult', resultWithComparisons);
            fixture.detectChanges();
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

            tooltip.label!({ seriesIndex: 0, index: 0, label: '[0%-10%)', value: 3 });

            expect(instantSpy.mock.calls).toEqual([
                ['artemisApp.plagiarism.confirmed', { amount: 1 }],
                ['artemisApp.plagiarism.denied', { amount: 1 }],
                ['artemisApp.plagiarism.open', { amount: 1 }],
                ['artemisApp.plagiarism.withSimilarity', { range: '[0%-10%)' }],
                ['artemisApp.plagiarism.portionOfAllCases', { percentage: 50 }],
            ]);
        });

        it('rounds the portion of all pairs to two decimals', () => {
            comp.updateChartDataSet([1, 2]);
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

            tooltip.label!({ seriesIndex: 0, index: 0, label: '[0%-10%)', value: 1 });

            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.portionOfAllCases', { percentage: 33.33 });
        });

        it('shows zero cases and a zero portion when nothing was detected', () => {
            comp.updateChartDataSet([0, 0]);
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            const tooltip = comp.chartConfig().tooltip as TumAetUiChartTooltipConfig;

            tooltip.label!({ seriesIndex: 0, index: 5, label: 'unknown', value: 0 });

            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.confirmed', { amount: 0 });
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.denied', { amount: 0 });
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.open', { amount: 0 });
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.plagiarism.portionOfAllCases', { percentage: 0 });
        });

        it('caps the value axis, shows integer ticks only and prints the raw count on each bar', () => {
            const config = comp.chartConfig();

            expect(config.yAxis!.max).toBe(comp.yScaleMax());
            expect(config.yAxis!.tickFormatter).toBe(comp.yAxisTickFormatting);
            expect(config.dataLabels!.formatter!(3, { seriesIndex: 0, index: 0, label: '[0%-10%)', value: 3 })).toBe('3');
        });

        it('raises the value axis above five pairs so that no bar is cut', () => {
            comp.updateChartDataSet([2, 1]);
            expect(comp.chartConfig().yAxis!.max).toBe(5);

            comp.updateChartDataSet([12, 1]);
            expect(comp.chartConfig().yAxis!.max).toBe(12);
        });

        it('emits the closed range of the highest similarity bar', () => {
            const emitSpy = vi.spyOn(comp.similaritySelected, 'emit').mockImplementation(() => {});

            comp.onSelect({ seriesIndex: 0, index: 9, label: '[90%-100%]' });

            expect(emitSpy).toHaveBeenCalledWith(new Range(90, 100));
        });
    });
});
