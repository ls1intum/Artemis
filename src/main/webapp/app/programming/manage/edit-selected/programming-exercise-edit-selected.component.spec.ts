import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Type } from '@angular/core';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ProgrammingExerciseAssessmentOptionsComponent } from 'app/programming/shared/programming-exercise-assessment-options/programming-exercise-assessment-options.component';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { of, throwError } from 'rxjs';

import dayjs from 'dayjs/esm';
import { ProgrammingExerciseTimelineComponent } from 'app/programming/shared/programming-exercise-update-timeline/programming-exercise-timeline.component';

import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { Course } from 'app/course/shared/entities/course.model';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ProgrammingExerciseEditSelectedComponent } from 'app/programming/manage/edit-selected/programming-exercise-edit-selected.component';

describe('ProgrammingExercise Edit Selected Component', () => {
    let comp: ProgrammingExerciseEditSelectedComponent;
    let fixture: ComponentFixture<ProgrammingExerciseEditSelectedComponent>;
    let programmingExerciseService: ProgrammingExerciseService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                provideHttpClient(),
            ],
        })
            .overrideTemplate(ProgrammingExerciseEditSelectedComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(ProgrammingExerciseEditSelectedComponent);
        comp = fixture.componentInstance;
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
    });

    describe('saveAll', () => {
        it('should not save when the timeline is invalid', () => {
            comp.newProgrammingExercise.releaseDate = dayjs();
            fixture.componentRef.setInput('selectedProgrammingExercises', [new ProgrammingExercise(new Course(), undefined)]);
            comp.timelineStatus.set({ valid: false, empty: false, invalidItems: [] });
            const updateSpy = vi.spyOn(programmingExerciseService, 'updateTimeline');

            comp.saveAll();

            expect(updateSpy).not.toHaveBeenCalled();
            expect(comp.isSaving()).toBe(false);
        });

        it('should update each selected exercise', () => {
            // GIVEN
            // the exercise containing the values to update the selected ones
            const newProgrammingExercise = new ProgrammingExercise(new Course(), undefined);
            newProgrammingExercise.releaseDate = dayjs();
            newProgrammingExercise.dueDate = dayjs().add(7, 'days');
            const selectedProgrammingExercises = [];
            const entityOne = new ProgrammingExercise(new Course(), undefined);
            entityOne.id = 123;
            entityOne.releaseDate = dayjs().add(1, 'days');
            const entityTwo = new ProgrammingExercise(new Course(), undefined);
            entityTwo.id = 123;
            entityTwo.releaseDate = dayjs().add(1, 'days');
            selectedProgrammingExercises.push(entityOne);
            selectedProgrammingExercises.push(entityTwo);
            fixture.componentRef.setInput('selectedProgrammingExercises', selectedProgrammingExercises);
            comp.newProgrammingExercise = newProgrammingExercise;
            comp.notificationText = 'A Notification Text';

            vi.spyOn(programmingExerciseService, 'updateTimeline').mockReturnValue(of(new HttpResponse({ body: entityOne })));

            // WHEN
            // The mocked service emits synchronously via of(...), so the subscribe callback runs during saveAll().
            comp.saveAll();

            // THEN
            expect(programmingExerciseService.updateTimeline).toHaveBeenCalledWith(entityOne, { notificationText: comp.notificationText });
            expect(programmingExerciseService.updateTimeline).toHaveBeenCalledWith(entityTwo, { notificationText: comp.notificationText });
            expect(comp.selectedProgrammingExercises()[0].dueDate).toEqual(newProgrammingExercise.dueDate);
            expect(comp.selectedProgrammingExercises()[1].dueDate).toEqual(newProgrammingExercise.dueDate);
            expect(comp.selectedProgrammingExercises()[0].releaseDate).toEqual(newProgrammingExercise.releaseDate);
            expect(comp.selectedProgrammingExercises()[1].releaseDate).toEqual(newProgrammingExercise.releaseDate);
            expect(comp.isSaving()).toBe(false);
        });

        it('should display error and not close modal', () => {
            // GIVEN
            const newProgrammingExercise = new ProgrammingExercise(new Course(), undefined);
            newProgrammingExercise.releaseDate = dayjs();
            newProgrammingExercise.dueDate = dayjs().add(7, 'days');
            const selectedProgrammingExercises = [];
            const entityOne = new ProgrammingExercise(new Course(), undefined);
            entityOne.id = 123;
            entityOne.releaseDate = dayjs().add(1, 'days');
            selectedProgrammingExercises.push(entityOne);
            fixture.componentRef.setInput('selectedProgrammingExercises', selectedProgrammingExercises);
            comp.newProgrammingExercise = newProgrammingExercise;

            vi.spyOn(programmingExerciseService, 'updateTimeline').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            vi.spyOn(comp, 'closeModal');
            // WHEN
            // The mocked service emits synchronously via throwError(...), so the error callback runs during saveAll().
            comp.saveAll();

            // THEN
            expect(programmingExerciseService.updateTimeline).toHaveBeenCalledWith(entityOne, {});
            expect(comp.failureOccurred()).toBe(true);
            expect(comp.isSaving()).toBe(false);
            expect(comp.closeModal).not.toHaveBeenCalled();
        });
    });
});

describe('ProgrammingExercise Edit Selected Component template', () => {
    let comp: ProgrammingExerciseEditSelectedComponent;
    let fixture: ComponentFixture<ProgrammingExerciseEditSelectedComponent>;

    const exerciseWithTitle = (title: string) => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.title = title;
        return exercise;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
            ],
        });
        fixture = TestBed.createComponent(ProgrammingExerciseEditSelectedComponent);
        comp = fixture.componentInstance;
        fixture.componentRef.setInput('selectedProgrammingExercises', [exerciseWithTitle('Sorting'), exerciseWithTitle('Graphs')]);
        fixture.componentRef.setInput('visible', true);
    });

    afterEach(() => {
        fixture.destroy();
    });

    it('should list the selected exercises inside the table layout before saving', () => {
        fixture.detectChanges();

        const layout = document.querySelector('tumaet-ui-table-layout')!;
        const titles = Array.from(layout.querySelectorAll('tbody td')).map((cell) => cell.textContent!.trim());
        expect(titles).toEqual(['Sorting', 'Graphs']);
    });

    it('should list the failed exercises instead of the selection after a failed save', () => {
        fixture.detectChanges(); // opening the dialog resets the result state
        comp.failureOccurred.set(true);
        comp.failedExercises.set(['Graphs']);
        fixture.detectChanges();

        const layout = document.querySelector('tumaet-ui-table-layout')!;
        expect(Array.from(layout.querySelectorAll('tbody td')).map((cell) => cell.textContent!.trim())).toEqual(['Graphs']);
        expect(document.querySelectorAll('tumaet-ui-table-layout')).toHaveLength(1);
    });

    it('saves with a click on the button, but not with the enter key in a date field', () => {
        const saveSpy = vi.spyOn(comp, 'saveAll').mockImplementation(() => undefined);
        fixture.detectChanges();
        const dateField = document.querySelector<HTMLInputElement>('jhi-programming-exercise-timeline input[type="text"]')!;
        const saveButton = document.querySelector<HTMLButtonElement>('#save-entity button')!;

        // The enter key presses the submit button of the form. The browser does this, not the test environment, so check that there is none.
        expect(dateField.form!.querySelector('button[type="submit"]')).toBeNull();
        dateField.form!.requestSubmit();
        expect(saveSpy).not.toHaveBeenCalled();

        saveButton.click();
        expect(saveSpy).toHaveBeenCalledOnce();
    });

    it('offers the options of the schedule and of the grading for the values to save', () => {
        fixture.detectChanges();
        // The dialog opens in an overlay.
        const child = <T>(type: Type<T>) => fixture.debugElement.query(By.directive(type)).componentInstance as T;
        const dueDate = dayjs();
        child(ProgrammingExerciseTimelineComponent).dueDate.set(dueDate);
        child(ProgrammingExerciseTimelineComponent).assessmentType.set(AssessmentType.AUTOMATIC);
        fixture.detectChanges();

        const options = child(ProgrammingExerciseAssessmentOptionsComponent);
        expect(options.dueDate()).toBe(dueDate);
        expect(options.assessmentType()).toBe(AssessmentType.AUTOMATIC);
        options.allowComplaintsForAutomaticAssessments.set(true);
        options.showTestNamesToStudents.set(true);
        expect(comp.newProgrammingExercise.allowComplaintsForAutomaticAssessments).toBe(true);
        expect(comp.newProgrammingExercise.showTestNamesToStudents).toBe(true);
    });
});

describe('ProgrammingExercise Edit Selected Component assessment options', () => {
    let comp: ProgrammingExerciseEditSelectedComponent;
    let fixture: ComponentFixture<ProgrammingExerciseEditSelectedComponent>;
    let httpMock: HttpTestingController;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ProfileService, useClass: MockProfileService },
            ],
        });
        httpMock = TestBed.inject(HttpTestingController);
        vi.spyOn(window, 'confirm').mockReturnValue(true);
        fixture = TestBed.createComponent(ProgrammingExerciseEditSelectedComponent);
        comp = fixture.componentInstance;
        // The exercise list of the course does not contain the stored options, so the exercises have the defaults of the model.
        const exercises = [1, 2].map((id) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.id = id;
            return exercise;
        });
        fixture.componentRef.setInput('selectedProgrammingExercises', exercises);
        // As on the page, the dialog exists before it is opened.
        fixture.detectChanges();
        fixture.componentRef.setInput('visible', true);
        fixture.detectChanges();
        await fixture.whenStable();
    });

    afterEach(() => {
        fixture.destroy();
        vi.restoreAllMocks();
    });

    const timeline = () => fixture.debugElement.query(By.directive(ProgrammingExerciseTimelineComponent)).componentInstance as ProgrammingExerciseTimelineComponent;

    const checkbox = (id: string) => document.getElementById(id) as HTMLInputElement;

    const savedBodies = () => {
        comp.saveAll();
        return httpMock.match({ method: 'PUT', url: 'api/programming/programming-exercises/timeline' }).map((request) => request.request.body);
    };

    it('should send the checked options for every selected exercise', async () => {
        checkbox('field_showTestNamesToStudents').click();
        await fixture.whenStable();
        // The tests can only be published together with an example solution.
        expect(checkbox('releaseTestsWithExampleSolution').disabled).toBe(true);
        timeline().exampleSolutionPublicationDate.set(dayjs().add(1, 'day'));
        await fixture.whenStable();
        expect(checkbox('releaseTestsWithExampleSolution').disabled).toBe(false);
        checkbox('releaseTestsWithExampleSolution').click();
        await fixture.whenStable();

        const bodies = savedBodies();

        expect(bodies.map((body) => body.id)).toEqual([1, 2]);
        bodies.forEach((body) => {
            expect(body.showTestNamesToStudents).toBe(true);
            expect(body.releaseTestsWithExampleSolution).toBe(true);
        });
    });

    it('should keep the stored options that the user did not change', () => {
        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => {
            expect(body.showTestNamesToStudents).toBeUndefined();
            expect(body.releaseTestsWithExampleSolution).toBeUndefined();
        });
    });

    it('should switch an option off that the user checked and unchecked again', async () => {
        checkbox('field_showTestNamesToStudents').click();
        await fixture.whenStable();
        checkbox('field_showTestNamesToStudents').click();
        await fixture.whenStable();

        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => expect(body.showTestNamesToStudents).toBe(false));
    });

    it('should keep the stored complaint setting for automatic assessment, because the dialog does not show it', () => {
        expect(checkbox('allowComplaintsForAutomaticAssessment')).toBeNull();

        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => {
            expect(body.allowComplaintsForAutomaticAssessments).toBeUndefined();
        });
    });

    it('should keep the stored assessment type that the user did not change', () => {
        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => expect(body.assessmentType).toBeUndefined());
    });

    it('should switch to automatic assessment after the user checked and unchecked manual assessment', async () => {
        timeline().dueDate.set(dayjs().add(1, 'day'));
        await fixture.whenStable();
        checkbox('manualAssessmentEnabled').click();
        await fixture.whenStable();
        checkbox('manualAssessmentEnabled').click();
        await fixture.whenStable();

        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => expect(body.assessmentType).toBe(AssessmentType.AUTOMATIC));
    });

    it('should forget a changed assessment type when the dialog is opened again', async () => {
        timeline().dueDate.set(dayjs().add(1, 'day'));
        await fixture.whenStable();
        checkbox('manualAssessmentEnabled').click();
        await fixture.whenStable();
        fixture.componentRef.setInput('visible', false);
        await fixture.whenStable();
        fixture.componentRef.setInput('visible', true);
        await fixture.whenStable();

        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => expect(body.assessmentType).toBeUndefined());
    });

    it('should switch complaints about automatic assessments off for manual assessment', async () => {
        timeline().dueDate.set(dayjs().add(1, 'day'));
        await fixture.whenStable();
        checkbox('manualAssessmentEnabled').click();
        await fixture.whenStable();

        const bodies = savedBodies();

        expect(bodies).toHaveLength(2);
        bodies.forEach((body) => {
            expect(body.assessmentType).toBe(AssessmentType.SEMI_AUTOMATIC);
            expect(body.allowComplaintsForAutomaticAssessments).toBe(false);
        });
    });
});
