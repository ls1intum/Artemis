import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MockComponent, MockPipe } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExamExerciseImportDialogComponent } from 'app/exam/manage/exercise-groups/exercise-import-dialog/exam-exercise-import-dialog.component';
import { ExerciseImportComponent } from 'app/exercise/import/exercise-import.component';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

describe('ExamExerciseImportDialogComponent', () => {
    let fixture: ComponentFixture<ExamExerciseImportDialogComponent>;
    let component: ExamExerciseImportDialogComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExamExerciseImportDialogComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(ExamExerciseImportDialogComponent, {
                remove: { imports: [ExerciseImportComponent, ArtemisTranslatePipe] },
                add: { imports: [MockComponent(ExerciseImportComponent), MockPipe(ArtemisTranslatePipe, (key: string) => key)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExamExerciseImportDialogComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
        document.body.querySelectorAll('.cdk-overlay-container').forEach((container) => container.replaceChildren());
    });

    function open(exerciseType: ExerciseType): void {
        fixture.componentRef.setInput('exerciseType', exerciseType);
        fixture.componentRef.setInput('courseId', 3);
        component.visible.set(true);
        fixture.detectChanges();
    }

    it.each([
        [ExerciseType.TEXT, 'artemisApp.textExercise.home.importLabel'],
        [ExerciseType.FILE_UPLOAD, 'artemisApp.fileUploadExercise.home.importLabel'],
        [ExerciseType.PROGRAMMING, 'artemisApp.programmingExercise.home.importLabel'],
    ])('should use the import label of the %s exercise type as header', (exerciseType, headerKey) => {
        fixture.componentRef.setInput('exerciseType', exerciseType);
        expect(component['headerKey']()).toBe(headerKey);
    });

    it('should offer the import from a file and pass on the chosen exercise', () => {
        const imported = vi.fn();
        component.imported.subscribe(imported);
        open(ExerciseType.QUIZ);

        const exerciseImport = fixture.debugElement.query(By.directive(ExerciseImportComponent)).componentInstance as ExerciseImportComponent;
        expect(exerciseImport.exerciseType()).toBe(ExerciseType.QUIZ);
        expect(exerciseImport.courseId()).toBe(3);
        expect(exerciseImport.fileImport()).toBe(true);
        const exercise = { id: 7 } as Exercise;
        exerciseImport.selected.emit(exercise);
        expect(imported).toHaveBeenCalledExactlyOnceWith(exercise);
    });
});
