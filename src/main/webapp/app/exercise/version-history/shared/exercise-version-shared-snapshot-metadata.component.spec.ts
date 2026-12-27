import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { ExerciseVersionSharedSnapshotMetadataComponent } from 'app/exercise/version-history/shared/exercise-version-shared-snapshot-metadata.component';
import { ProgrammingExercisePlantUmlExtensionWrapper } from 'app/programming/shared/instructions-render/extensions/programming-exercise-plant-uml.extension';
import { Subject } from 'rxjs';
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
        }, 5000);
    });

    it('formats the grading instructions of the version', async () => {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.markdown-block em')?.textContent).toBe('tests');
        }, 5000);
    });

    it('loads the diagrams if the browser has to render the texts', async () => {
        const wrapper = TestBed.inject(ProgrammingExercisePlantUmlExtensionWrapper);
        const loadDiagram = vi.fn();
        const found = new Subject<() => void>();
        vi.spyOn(wrapper, 'subscribeForInjectableElementsFound').mockReturnValue(found);
        fixture = TestBed.createComponent(ExerciseVersionSharedSnapshotMetadataComponent);
        fixture.componentRef.setInput('snapshot', { id: 23, problemStatement: '[task][Sort](1)\n\n@startuml\nclass Policy\n@enduml' });
        fixture.detectChanges();
        found.next(loadDiagram);

        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(loadDiagram).toHaveBeenCalledOnce();
        }, 5000);
        const statement: HTMLElement = fixture.nativeElement.querySelector('.markdown-block--problem');
        expect(statement.querySelector('[id^="plantUml-23"]')).not.toBeNull();
        expect(statement.textContent).not.toContain('@startuml');
    });

    it('should render shared snapshot values', () => {
        const text = fixture.nativeElement.textContent;
        expect(text).toContain('Version title');
        expect(text).toContain('V23');
        expect(text).toContain('chan-1');
        expect(text).toContain('algorithms');
    });
});
