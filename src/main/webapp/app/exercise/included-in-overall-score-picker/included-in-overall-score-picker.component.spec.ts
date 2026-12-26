import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { beforeEach, describe, expect, it } from 'vitest';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('IncludedInOverallScorePickerComponent', () => {
    let fixture: ComponentFixture<IncludedInOverallScorePickerComponent>;
    let emitted: IncludedInOverallScore[];

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [IncludedInOverallScorePickerComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(IncludedInOverallScorePickerComponent);
        emitted = [];
        fixture.componentInstance.includedInOverallScoreChange.subscribe((value) => emitted.push(value));
    });

    const options = () => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('[data-testid="picker-option"]'));

    it('is one segmented control that reports the chosen value', async () => {
        fixture.componentRef.setInput('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);
        await fixture.whenStable();
        expect(fixture.nativeElement.querySelectorAll('tumaet-ui-select-button')).toHaveLength(1);
        expect(emitted).toEqual([]);
        options()[1].click();
        expect(emitted).toEqual([IncludedInOverallScore.INCLUDED_AS_BONUS]);
    });

    it('offers two options when an exercise must count', async () => {
        fixture.componentRef.setInput('allowNotIncluded', false);
        await fixture.whenStable();
        expect(options().map((option) => option.textContent?.trim())).toEqual(['artemisApp.exercise.scoreOption.included', 'artemisApp.exercise.scoreOption.bonus']);
    });

    it('offers to not include an exercise where that is allowed', async () => {
        fixture.componentRef.setInput('allowNotIncluded', true);
        fixture.componentRef.setInput('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
        await fixture.whenStable();
        expect(options().map((option) => option.closest('button')?.getAttribute('aria-pressed'))).toEqual(['false', 'false', 'true']);
        expect(options()[2].textContent?.trim()).toBe('artemisApp.exercise.scoreOption.optional');
    });
});
