import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MockModule, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FormsModule } from '@angular/forms';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamExerciseImportComponent } from 'app/exam/manage/exams/exam-exercise-import/exam-exercise-import.component';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faFileUpload } from '@fortawesome/free-solid-svg-icons/faFileUpload';
import { faFont } from '@fortawesome/free-solid-svg-icons/faFont';
import { faKeyboard } from '@fortawesome/free-solid-svg-icons/faKeyboard';
import { faProjectDiagram } from '@fortawesome/free-solid-svg-icons/faProjectDiagram';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MODULE_FEATURE_TEXT } from 'app/app.constants';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CourseExistingExerciseDetailsType, ExerciseService } from 'app/exercise/services/exercise.service';
import { of } from 'rxjs';

type DuplicateType = keyof Pick<ExamExerciseImportComponent, 'exercisesWithDuplicatedTitles' | 'exercisesWithDuplicatedShortNames'>;

describe('Exam Exercise Import Component', () => {
    let component: ExamExerciseImportComponent;
    let fixture: ComponentFixture<ExamExerciseImportComponent>;

    // Initializing one Exercise Group per Exercise Type
    const exerciseGroup1 = { title: 'exerciseGroup1' } as ExerciseGroup;
    const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, exerciseGroup1);
    modelingExercise.id = 1;
    modelingExercise.title = 'ModelingExercise';
    exerciseGroup1.exercises = [modelingExercise];

    // Exercise Group contains two exercises
    const exerciseGroup2 = { title: 'exerciseGroup2' } as ExerciseGroup;
    const textExercise = new TextExercise(undefined, exerciseGroup2);
    textExercise.id = 2;
    textExercise.title = 'TextExercise';
    const textExercise2 = new TextExercise(undefined, exerciseGroup2);
    textExercise2.id = 22;
    textExercise2.title = 'TextExercise2';
    exerciseGroup2.exercises = [textExercise, textExercise2];

    const exerciseGroup3 = { title: 'exerciseGroup3' } as ExerciseGroup;
    const programmingExercise = new ProgrammingExercise(undefined, exerciseGroup3);
    programmingExercise.id = 3;
    programmingExercise.title = 'ProgrammingExercise';
    programmingExercise.shortName = 'progEx';
    exerciseGroup3.exercises = [programmingExercise];

    const exerciseGroup4 = { title: 'exerciseGroup4' } as ExerciseGroup;
    const quizExercise = new QuizExercise(undefined, exerciseGroup4);
    quizExercise.id = 4;
    quizExercise.title = 'QuizExercise';
    exerciseGroup4.exercises = [quizExercise];

    const exerciseGroup5 = { title: 'exerciseGroup5' } as ExerciseGroup;
    const fileUploadExercise = new FileUploadExercise(undefined, exerciseGroup5);
    fileUploadExercise.id = 5;
    fileUploadExercise.title = 'FileUploadExercise';
    exerciseGroup5.exercises = [fileUploadExercise];

    const exam1 = {
        id: 10,
        exerciseGroups: [exerciseGroup1, exerciseGroup2, exerciseGroup3, exerciseGroup4, exerciseGroup5],
    } as Exam;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [MockModule(FormsModule), FontAwesomeTestingModule, MockPipe(ArtemisTranslatePipe)],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                {
                    provide: ExerciseService,
                    useValue: {
                        getExistingExerciseDetailsInCourse: () => of({ exerciseTitles: new Set<string>(), shortNames: new Set<string>() } as CourseExistingExerciseDetailsType),
                    },
                },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ExamExerciseImportComponent);
        component = fixture.componentInstance;

        const profileService = TestBed.inject(ProfileService);
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_TEXT] } as ProfileInfo);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize ngOnInit without titleAndShortNameOfProgrammingExercises', () => {
        fixture.componentRef.setInput('exam', exam1);
        fixture.componentRef.setInput('importInSameCourse', false);
        component.ngOnInit();

        expect(component.selectedExercises.size).toBe(5);
        expect(component.selectedExercises.get(exerciseGroup1)).toEqual(new Set<Exercise>().add(modelingExercise));
        expect(component.selectedExercises.get(exerciseGroup2)).toEqual(new Set<Exercise>().add(textExercise).add(textExercise2));
        expect(component.selectedExercises.get(exerciseGroup3)).toEqual(new Set<Exercise>().add(programmingExercise));
        expect(component.selectedExercises.get(exerciseGroup4)).toEqual(new Set<Exercise>().add(quizExercise));
        expect(component.selectedExercises.get(exerciseGroup5)).toEqual(new Set<Exercise>().add(fileUploadExercise));

        expect(component.containsProgrammingExercises.size).toBe(5);
        expect(component.containsProgrammingExercises.get(exerciseGroup3)).toBe(true);
        expect(component.containsProgrammingExercises.get(exerciseGroup1)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup2)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup4)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup5)).toBe(false);

        // For importInSameCourse = false, this should be preliminary empty
        expect(component.titleAndShortNameOfProgrammingExercises.size).toBe(0);
    });

    it('should initialize ngOnInit with titleAndShortNameOfProgrammingExercises', () => {
        fixture.componentRef.setInput('exam', exam1);
        fixture.componentRef.setInput('importInSameCourse', true);
        component.ngOnInit();

        expect(component.selectedExercises.size).toBe(5);
        expect(component.selectedExercises.get(exerciseGroup1)).toEqual(new Set<Exercise>().add(modelingExercise));
        expect(component.selectedExercises.get(exerciseGroup2)).toEqual(new Set<Exercise>().add(textExercise).add(textExercise2));
        expect(component.selectedExercises.get(exerciseGroup3)).toEqual(new Set<Exercise>().add(programmingExercise));
        expect(component.selectedExercises.get(exerciseGroup4)).toEqual(new Set<Exercise>().add(quizExercise));
        expect(component.selectedExercises.get(exerciseGroup5)).toEqual(new Set<Exercise>().add(fileUploadExercise));

        expect(component.containsProgrammingExercises.size).toBe(5);
        expect(component.containsProgrammingExercises.get(exerciseGroup3)).toBe(true);
        expect(component.containsProgrammingExercises.get(exerciseGroup1)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup2)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup4)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup5)).toBe(false);

        // For importInSameCourse = true, this should be initialized
        expect(component.titleAndShortNameOfProgrammingExercises.size).toBe(1);
        expect(component.titleAndShortNameOfProgrammingExercises.get(programmingExercise.id!)).toEqual([programmingExercise.title, programmingExercise.shortName]);
        expect(component.getBlocklistTitleOfProgrammingExercise(programmingExercise.id!)).toEqual(programmingExercise.title);
        expect(component.getBlocklistShortNameOfProgrammingExercise(programmingExercise.id!)).toEqual(programmingExercise.shortName);
    });

    it('should initialize maps when updateMapsAfterRejectedImport is called', () => {
        fixture.componentRef.setInput('exam', exam1);
        fixture.componentRef.setInput('importInSameCourse', false);
        // Step 1: Initialize the component
        component.ngOnInit();
        // As importInSameCourse = false, this should be preliminary empty
        expect(component.titleAndShortNameOfProgrammingExercises.size).toBe(0);

        // Needed to test the titleAndShortNameOfProgrammingExercises
        const formerProgrammingExerciseTitle = programmingExercise.title;
        const formerProgrammingExerciseShortName = programmingExercise.shortName;

        // Step 2: Simulate exception by the server, as the programming exercise project key is not unique -> title and short name are undefined;
        // Therefore create exercise group that is replacing the exerciseGroup3
        const exerciseGroup3Rejected = {} as ExerciseGroup;
        const programmingExerciseRejected = new ProgrammingExercise(undefined, exerciseGroup3Rejected);
        programmingExerciseRejected.id = 3;
        exerciseGroup3Rejected.exercises = [programmingExerciseRejected];
        const exam = {
            id: 10,
            exerciseGroups: [exerciseGroup1, exerciseGroup2, exerciseGroup3Rejected, exerciseGroup4, exerciseGroup5],
        } as Exam;
        fixture.componentRef.setInput('exam', exam);

        // Method called by Parent-Component
        component.updateMapsAfterRejectedImportDueToInvalidProjectKey();

        // Check if titleAndShortNameOfProgrammingExercises contains the rejected title + shortName
        expect(component.titleAndShortNameOfProgrammingExercises.size).toBe(1);
        expect(component.getBlocklistTitleOfProgrammingExercise(programmingExercise.id!)).toEqual(formerProgrammingExerciseTitle);
        expect(component.titleAndShortNameOfProgrammingExercises.get(programmingExercise.id!)).toEqual([formerProgrammingExerciseTitle, formerProgrammingExerciseShortName]);

        expect(component.selectedExercises.size).toBe(5);
        expect(component.selectedExercises.get(exerciseGroup1)).toEqual(new Set<Exercise>().add(modelingExercise));
        expect(component.selectedExercises.get(exerciseGroup2)).toEqual(new Set<Exercise>().add(textExercise).add(textExercise2));
        // Contains "new" / rejected exercise group
        expect(component.selectedExercises.get(exerciseGroup3Rejected)).toEqual(new Set<Exercise>().add(programmingExerciseRejected));
        expect(component.selectedExercises.get(exerciseGroup4)).toEqual(new Set<Exercise>().add(quizExercise));
        expect(component.selectedExercises.get(exerciseGroup5)).toEqual(new Set<Exercise>().add(fileUploadExercise));

        expect(component.containsProgrammingExercises.size).toBe(5);
        expect(component.containsProgrammingExercises.get(exerciseGroup3Rejected)).toBe(true);
        expect(component.containsProgrammingExercises.get(exerciseGroup1)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup2)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup4)).toBe(false);
        expect(component.containsProgrammingExercises.get(exerciseGroup5)).toBe(false);
    });

    it('should correctly process the selection of a modellingExercise', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();

        // Step 1 ( after initialization): Modelling Exercise is selected
        expect(component.exerciseGroupContainsExercises(exerciseGroup1)).toBe(true);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup1)).toBe(false);
        expect(component.exerciseIsSelected(modelingExercise, exerciseGroup1)).toBe(true);

        // Step 2: Unselect the Modelling Exercise
        component.onSelectExercise(modelingExercise, exerciseGroup1);
        expect(component.exerciseGroupContainsExercises(exerciseGroup1)).toBe(false);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup1)).toBe(false);
        expect(component.exerciseIsSelected(modelingExercise, exerciseGroup1)).toBe(false);

        // Step 3: Select the Modelling Exercise again
        component.onSelectExercise(modelingExercise, exerciseGroup1);
        expect(component.exerciseGroupContainsExercises(exerciseGroup1)).toBe(true);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup1)).toBe(false);
        expect(component.exerciseIsSelected(modelingExercise, exerciseGroup1)).toBe(true);
    });

    it('should correctly process the selection of a programmingExercise', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();

        // Step 1 ( after initialization): Programming Exercise is selected
        expect(component.exerciseGroupContainsExercises(exerciseGroup3)).toBe(true);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup3)).toBe(true);
        expect(component.exerciseIsSelected(programmingExercise, exerciseGroup3)).toBe(true);

        // Step 2: Unselect the Programming Exercise
        component.onSelectExercise(programmingExercise, exerciseGroup3);
        expect(component.exerciseGroupContainsExercises(exerciseGroup3)).toBe(false);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup3)).toBe(true);
        expect(component.exerciseIsSelected(programmingExercise, exerciseGroup3)).toBe(false);

        // Step 3: Select the Programming Exercise again
        component.onSelectExercise(programmingExercise, exerciseGroup3);
        expect(component.exerciseGroupContainsExercises(exerciseGroup3)).toBe(true);
        expect(component.exerciseGroupContainsProgrammingExercises(exerciseGroup3)).toBe(true);
        expect(component.exerciseIsSelected(programmingExercise, exerciseGroup3)).toBe(true);
    });

    it('should correctly return an empty string when titleAndShortNameOfProgrammingExercises do not contain exercise', () => {
        expect(component.getBlocklistTitleOfProgrammingExercise(55)).toBe('');
        expect(component.getBlocklistShortNameOfProgrammingExercise(55)).toBe('');
    });

    it('should correctly map selected Exercises To Exercise Groups', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();

        // Initial Case: All Exercise Groups are selected
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual(exam1.exerciseGroups);

        // Case 1: Two Exercises are unselected, but exerciseGroup2 still contains one exercise (textExercise2)
        component.onSelectExercise(modelingExercise, exerciseGroup1);
        component.onSelectExercise(textExercise, exerciseGroup2);
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual([exerciseGroup2, exerciseGroup3, exerciseGroup4, exerciseGroup5]);

        // Case 2: Second Exercise is unselected -> exerciseGroup2 should be "deleted"
        component.onSelectExercise(textExercise2, exerciseGroup2);
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual([exerciseGroup3, exerciseGroup4, exerciseGroup5]);

        // Case 3: Unselect two additional ones
        component.onSelectExercise(programmingExercise, exerciseGroup3);
        component.onSelectExercise(quizExercise, exerciseGroup4);
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual([exerciseGroup5]);

        // Case 5: Add quiz exercise again
        component.onSelectExercise(quizExercise, exerciseGroup4);
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual([exerciseGroup4, exerciseGroup5]);

        // Case 6: No Exercise selected
        component.onSelectExercise(quizExercise, exerciseGroup4);
        component.onSelectExercise(fileUploadExercise, exerciseGroup5);
        expect(component.mapSelectedExercisesToExerciseGroups()).toEqual([]);
    });

    it('should correctly validate the user input', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();

        // Programming Exercises with this title and short name should not be accepted
        component.titleAndShortNameOfProgrammingExercises.set(programmingExercise.id!, ['rejectedTitle', 'rejectedShortName']);

        expect(component.validateUserInput()).toBe(true);

        exerciseGroup1.title = undefined;
        expect(component.validateUserInput()).toBe(false);
        exerciseGroup1.title = 'exerciseGroup1';

        modelingExercise.title = undefined;
        expect(component.validateUserInput()).toBe(false);
        modelingExercise.title = 'ModelingExercise';

        programmingExercise.title = undefined;
        expect(component.validateUserInput()).toBe(false);
        // Title Pattern mismatch
        programmingExercise.title = '//';
        expect(component.validateUserInput()).toBe(false);
        programmingExercise.title = 'rejectedTitle';
        expect(component.validateUserInput()).toBe(false);
        programmingExercise.title = 'ProgrammingExercise';

        programmingExercise.shortName = undefined;
        expect(component.validateUserInput()).toBe(false);
        // Too short ( >= 3)
        programmingExercise.shortName = 'AA';
        expect(component.validateUserInput()).toBe(false);
        // ShortName Pattern mismatch (no leading number)
        programmingExercise.shortName = '9AAA';
        expect(component.validateUserInput()).toBe(false);
        programmingExercise.shortName = 'rejectedShortName';
        expect(component.validateUserInput()).toBe(false);
        programmingExercise.shortName = 'prog3';

        expect(component.validateUserInput()).toBe(true);
    });

    it('should return a specific error key for each invalid programming exercise title and short name', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();
        const prefix = 'artemisApp.examManagement.exerciseGroup.importModal.error.';
        // A programming exercise with this title and short name is blocked (rejected by the server / same-course import)
        component.titleAndShortNameOfProgrammingExercises.set(programmingExercise.id!, ['rejectedTitle', 'rejectedShortName']);

        // Valid baseline -> no error
        programmingExercise.title = 'ProgrammingExercise';
        programmingExercise.shortName = 'prog3';
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBeUndefined();
        expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBeUndefined();

        // Title errors
        programmingExercise.title = undefined;
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titleRequired');
        programmingExercise.title = '//';
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titlePattern');
        // The whole title must match, not only its beginning
        programmingExercise.title = 'Exercise: 1';
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titlePattern');
        // Letters beyond ASCII are allowed, as on the server
        programmingExercise.title = 'Übung 1';
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBeUndefined();
        programmingExercise.title = 'ProgrammingExercise';
        component.exercisesWithDuplicatedTitles.set(programmingExercise.id!, 'ProgrammingExercise');
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titleDuplicate');
        component.exercisesWithDuplicatedTitles.delete(programmingExercise.id!);
        programmingExercise.title = 'rejectedTitle';
        expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titleAlreadyExists');
        programmingExercise.title = 'ProgrammingExercise';

        // Short name errors
        programmingExercise.shortName = 'AA';
        expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBe(prefix + 'shortNameLength');
        programmingExercise.shortName = '9AAA';
        expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBe(prefix + 'shortNamePattern');
        programmingExercise.shortName = 'prog3';
        component.exercisesWithDuplicatedShortNames.set(programmingExercise.id!, 'prog3');
        expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBe(prefix + 'shortNameDuplicate');
        component.exercisesWithDuplicatedShortNames.delete(programmingExercise.id!);
        programmingExercise.shortName = 'rejectedShortName';
        expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBe(prefix + 'shortNameAlreadyExists');
    });

    it('should return a specific error key for an invalid exercise group title', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();
        const prefix = 'artemisApp.examManagement.exerciseGroup.importModal.error.';

        expect(component.getExerciseGroupTitleError(exerciseGroup1)).toBeUndefined();
        exerciseGroup1.title = undefined;
        expect(component.getExerciseGroupTitleError(exerciseGroup1)).toBe(prefix + 'groupTitleRequired');
        exerciseGroup1.title = '';
        expect(component.getExerciseGroupTitleError(exerciseGroup1)).toBe(prefix + 'groupTitleRequired');
        // restore for the other (shared) tests
        exerciseGroup1.title = 'exerciseGroup1';
    });

    it('should return a specific error key for an invalid non-programming exercise title', () => {
        fixture.componentRef.setInput('exam', exam1);
        component.ngOnInit();
        const prefix = 'artemisApp.examManagement.exerciseGroup.importModal.error.';

        expect(component.getNonProgrammingExerciseTitleError(modelingExercise)).toBeUndefined();
        modelingExercise.title = undefined;
        expect(component.getNonProgrammingExerciseTitleError(modelingExercise)).toBe(prefix + 'titleRequired');
        // restore for the other (shared) tests
        modelingExercise.title = 'ModelingExercise';
    });

    describe('live validation against the target course', () => {
        it('should flag programming exercise titles and short names already used in the target course', () => {
            // Set explicit values rather than relying on the shared programmingExercise mutated by earlier tests
            programmingExercise.title = 'ProgrammingExercise';
            programmingExercise.shortName = 'progEx';
            const exerciseService = TestBed.inject(ExerciseService);
            const spy = vi
                .spyOn(exerciseService, 'getExistingExerciseDetailsInCourse')
                .mockReturnValue(of({ exerciseTitles: new Set(['ProgrammingExercise']), shortNames: new Set(['progEx']) }));
            fixture.componentRef.setInput('exam', exam1);
            fixture.componentRef.setInput('targetCourseId', 42);
            component.ngOnInit();

            expect(spy).toHaveBeenCalledWith(42, ExerciseType.PROGRAMMING);
            const prefix = 'artemisApp.examManagement.exerciseGroup.importModal.error.';
            // The source title / short name already exist in the target course -> flagged live, before any submit
            expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBe(prefix + 'titleAlreadyExists');
            expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBe(prefix + 'shortNameAlreadyExists');

            // Renaming to values not used in the target course clears the errors
            programmingExercise.title = 'A brand new title';
            programmingExercise.shortName = 'brandNewShort';
            expect(component.getProgrammingExerciseTitleError(programmingExercise)).toBeUndefined();
            expect(component.getProgrammingExerciseShortNameError(programmingExercise)).toBeUndefined();

            // restore for the other (shared) tests
            programmingExercise.title = 'ProgrammingExercise';
            programmingExercise.shortName = 'progEx';
        });

        it('should not fetch existing exercise details when no target course is set', () => {
            const exerciseService = TestBed.inject(ExerciseService);
            const spy = vi.spyOn(exerciseService, 'getExistingExerciseDetailsInCourse');
            fixture.componentRef.setInput('exam', exam1);
            component.ngOnInit();
            expect(spy).not.toHaveBeenCalled();
        });

        it('should not fetch existing exercise details when the exam contains no programming exercises', () => {
            const exerciseService = TestBed.inject(ExerciseService);
            const spy = vi.spyOn(exerciseService, 'getExistingExerciseDetailsInCourse');
            const examWithoutProgramming = { id: 11, exerciseGroups: [exerciseGroup1, exerciseGroup2] } as Exam;
            fixture.componentRef.setInput('exam', examWithoutProgramming);
            fixture.componentRef.setInput('targetCourseId', 42);
            component.ngOnInit();
            expect(spy).not.toHaveBeenCalled();
        });
    });

    it('should correctly return the Exercise Icon', () => {
        expect(component.getExerciseIcon(modelingExercise.type)).toEqual(faProjectDiagram);
        expect(component.getExerciseIcon(textExercise.type)).toEqual(faFont);
        expect(component.getExerciseIcon(programmingExercise.type)).toEqual(faKeyboard);
        expect(component.getExerciseIcon(quizExercise.type)).toEqual(faCheckDouble);
        expect(component.getExerciseIcon(fileUploadExercise.type)).toEqual(faFileUpload);
    });

    describe('Programming exercise import validation', () => {
        const exerciseGroup6 = { title: 'exerciseGroup6' } as ExerciseGroup;
        const programmingExercise2 = new ProgrammingExercise(undefined, exerciseGroup6);

        programmingExercise2.id = 6;
        programmingExercise2.title = 'ProgrammingExercise';
        programmingExercise2.shortName = 'progEx1';

        const programmingExercise3 = new ProgrammingExercise(undefined, exerciseGroup6);
        programmingExercise3.id = 7;
        programmingExercise3.title = 'ProgrammingExercise';
        programmingExercise3.shortName = 'progEx2';
        exerciseGroup6.exercises = [programmingExercise2, programmingExercise3];

        const exam2 = {
            id: 10,
            exerciseGroups: [exerciseGroup1, exerciseGroup2, exerciseGroup3, exerciseGroup4, exerciseGroup5, exerciseGroup6],
        } as Exam;

        beforeEach(() => {
            fixture.componentRef.setInput('exam', exam2);
            fixture.componentRef.setInput('importInSameCourse', false);
            component.ngOnInit();
        });

        afterEach(() => {
            programmingExercise2.title = 'ProgrammingExercise';
            programmingExercise2.shortName = 'progEx1';
            programmingExercise3.title = 'ProgrammingExercise';
            programmingExercise3.shortName = 'progEx2';
        });

        it('should remove duplicated titles when importing', () => {
            expect(programmingExercise.title).toBe('ProgrammingExercise');
            expect(programmingExercise2.title).toBe('');
            expect(programmingExercise3.title).toBe('');
        });

        it.each<DuplicateType>(['exercisesWithDuplicatedTitles', 'exercisesWithDuplicatedShortNames'])(
            'should check for programming exercise duplicated titles and short names when entering input',
            (attrToCheck) => {
                const duplicatesToCheck = component[attrToCheck];
                const duplicatedTitles = attrToCheck === 'exercisesWithDuplicatedTitles';

                if (duplicatedTitles) {
                    programmingExercise2.title = programmingExercise.title;
                    programmingExercise3.title = programmingExercise.title;
                } else {
                    programmingExercise2.shortName = programmingExercise.shortName;
                    programmingExercise3.shortName = programmingExercise.shortName;
                }

                component.checkForDuplicatedTitlesOrShortNamesOfProgrammingExercise(programmingExercise, exerciseGroup3, duplicatedTitles);

                expect(duplicatesToCheck.size).toBe(3);
                expect(duplicatesToCheck.has(programmingExercise.id!)).toBe(true);
                expect(duplicatesToCheck.has(programmingExercise2.id!)).toBe(true);
                expect(duplicatesToCheck.has(programmingExercise3.id!)).toBe(true);
            },
        );

        it.each<[DuplicateType, boolean]>([
            ['exercisesWithDuplicatedShortNames', false],
            ['exercisesWithDuplicatedShortNames', true],
            ['exercisesWithDuplicatedTitles', false],
            ['exercisesWithDuplicatedTitles', true],
        ])('should remove exercise from duplicates when title / short name is changed', (attrToCheck, additionalDuplicate) => {
            const duplicatesToCheck = component[attrToCheck];
            const duplicatedTitles = attrToCheck === 'exercisesWithDuplicatedTitles';

            // setup duplicates
            duplicatesToCheck.set(programmingExercise.id!, duplicatedTitles ? programmingExercise.title! : programmingExercise.shortName!);
            duplicatesToCheck.set(programmingExercise2.id!, duplicatedTitles ? programmingExercise.title! : programmingExercise.shortName!);
            if (additionalDuplicate) {
                duplicatesToCheck.set(programmingExercise3.id!, duplicatedTitles ? programmingExercise.title! : programmingExercise.shortName!);
            }

            if (duplicatedTitles) {
                programmingExercise2.title = 'new title';
            } else {
                programmingExercise2.shortName = 'new short name';
            }

            component.checkForDuplicatedTitlesOrShortNamesOfProgrammingExercise(programmingExercise2, exerciseGroup6, duplicatedTitles);
            expect(duplicatesToCheck.size).toBe(additionalDuplicate ? 2 : 0);
        });

        it.each<DuplicateType>(['exercisesWithDuplicatedTitles', 'exercisesWithDuplicatedShortNames'])(
            'should check for programming exercise duplicated titles and short names when unselecting exercises',
            (attrToCheck) => {
                const duplicatesToCheck = component[attrToCheck];
                const duplicatedTitles = attrToCheck === 'exercisesWithDuplicatedTitles';

                duplicatesToCheck.set(programmingExercise.id!, duplicatedTitles ? programmingExercise.title! : programmingExercise.shortName!);
                duplicatesToCheck.set(programmingExercise2.id!, duplicatedTitles ? programmingExercise.title! : programmingExercise.shortName!);

                if (duplicatedTitles) {
                    programmingExercise2.title = programmingExercise.title;
                } else {
                    programmingExercise2.shortName = programmingExercise.shortName;
                }

                component.onSelectExercise(programmingExercise2, exerciseGroup6);
                expect(duplicatesToCheck.size).toBe(0);

                component.onSelectExercise(programmingExercise2, exerciseGroup6);
                expect(duplicatesToCheck.size).toBe(2);
                expect(duplicatesToCheck.has(programmingExercise.id!)).toBe(true);
                expect(duplicatesToCheck.has(programmingExercise2.id!)).toBe(true);
            },
        );

        it.each<DuplicateType>(['exercisesWithDuplicatedTitles', 'exercisesWithDuplicatedShortNames'])('should ignore unselected exercises', (attrToCheck) => {
            const duplicatesToCheck = component[attrToCheck];
            const duplicatedTitles = attrToCheck === 'exercisesWithDuplicatedTitles';

            component.selectedExercises.get(exerciseGroup6)?.delete(programmingExercise3);

            if (duplicatedTitles) {
                programmingExercise3.title = programmingExercise.title;
            } else {
                programmingExercise3.shortName = programmingExercise.shortName;
            }

            component.checkForDuplicatedTitlesOrShortNamesOfProgrammingExercise(programmingExercise3, exerciseGroup6, duplicatedTitles);
            expect(duplicatesToCheck.size).toBe(0);

            component.checkForDuplicatedTitlesOrShortNamesOfProgrammingExercise(programmingExercise, exerciseGroup6, duplicatedTitles);
            expect(duplicatesToCheck.size).toBe(0);
        });
    });
});
