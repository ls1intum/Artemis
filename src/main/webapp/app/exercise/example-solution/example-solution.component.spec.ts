import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ArtemisMarkdownService } from 'app/foundation/service/markdown.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('Example Solution Component', () => {
    let comp: ExampleSolutionComponent;
    let fixture: ComponentFixture<ExampleSolutionComponent>;
    let exerciseService: ExerciseService;
    let artemisMarkdownService: ArtemisMarkdownService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: new MockActivatedRoute({ exerciseId: 10 }),
                },
                MockProvider(ExerciseService),
                MockProvider(ArtemisMarkdownService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideTemplate(ExampleSolutionComponent, '')
            .compileComponents();
        fixture = TestBed.createComponent(ExampleSolutionComponent);
        comp = fixture.componentInstance;
        exerciseService = TestBed.inject(ExerciseService);
        artemisMarkdownService = TestBed.inject(ArtemisMarkdownService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([new TextExercise(undefined, undefined), new FileUploadExercise(undefined, undefined)])(
        'renders a server-authorized $type solution before student publication',
        (exercise) => {
            exercise.exampleSolution = 'Example solution';
            exercise.exampleSolutionPublicationDate = dayjs().add(1, 'day');
            const load = vi.spyOn(exerciseService, 'getExerciseForExampleSolution').mockReturnValue(of(exercise));
            vi.spyOn(artemisMarkdownService, 'safeHtmlForMarkdown').mockReturnValue('Rendered solution');

            fixture.detectChanges();

            expect(load).toHaveBeenCalledExactlyOnceWith(10);
            expect(comp.exampleSolutionInfo()?.exampleSolution).toBe('Rendered solution');
            expect(comp.exampleSolutionInfo()?.exampleSolutionPublished).toBe(false);
        },
    );

    it('renders a server-authorized diagram without a student publication date', () => {
        const exercise = new ModelingExercise(undefined, undefined, undefined);
        exercise.exampleSolutionModel = JSON.stringify({ elements: {} });
        vi.spyOn(exerciseService, 'getExerciseForExampleSolution').mockReturnValue(of(exercise));

        fixture.detectChanges();

        expect(comp.exampleSolutionInfo()?.exampleSolutionUML).toEqual({ elements: {} });
    });
});
