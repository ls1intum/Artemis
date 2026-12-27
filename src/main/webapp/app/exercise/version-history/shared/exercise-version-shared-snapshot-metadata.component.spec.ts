import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { ExerciseVersionSharedSnapshotMetadataComponent } from 'app/exercise/version-history/shared/exercise-version-shared-snapshot-metadata.component';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ExerciseVersionSharedSnapshotMetadataComponent', () => {
    let fixture: ComponentFixture<ExerciseVersionSharedSnapshotMetadataComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExerciseVersionSharedSnapshotMetadataComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(ExerciseVersionSharedSnapshotMetadataComponent);
        fixture.componentRef.setInput('snapshot', {
            id: 23,
            title: 'Version title',
            shortName: 'V23',
            channelName: 'chan-1',
            maxPoints: 10,
            difficulty: 'EASY' as any,
            mode: 'INDIVIDUAL' as any,
            categories: ['algorithms'],
            problemStatement: 'Hello **world**',
            gradingInstructions: 'Use _tests_',
        });
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('formats the problem statement of the version', async () => {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.markdown-block--problem strong')?.textContent).toBe('world');
        });
    });

    it('formats the grading instructions of the version', async () => {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.markdown-block em')?.textContent).toBe('tests');
        });
    });

    it('should render shared snapshot values', () => {
        const text = fixture.nativeElement.textContent;
        expect(text).toContain('Version title');
        expect(text).toContain('V23');
        expect(text).toContain('chan-1');
        expect(text).toContain('algorithms');
    });
});
