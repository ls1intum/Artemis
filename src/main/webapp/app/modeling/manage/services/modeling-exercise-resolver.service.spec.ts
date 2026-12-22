import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { ModelingExerciseResolver } from 'app/modeling/manage/services/modeling-exercise-resolver.service';
import { ModelingExerciseService } from 'app/modeling/manage/services/modeling-exercise.service';
import { MockProvider } from 'ng-mocks';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ActivatedRouteSnapshot, Navigation, Router } from '@angular/router';
import { importFromFileNavigation } from 'app/exercise/import/import-from-file-navigation';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { firstValueFrom, of } from 'rxjs';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { Course } from 'app/course/shared/entities/course.model';

describe('ModelingExerciseResolver', () => {
    let component: ModelingExerciseResolver;
    let currentRoute: ActivatedRouteSnapshot;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                MockProvider(CourseManagementService),
                MockProvider(ModelingExerciseService),
                MockProvider(ExerciseGroupService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        component = TestBed.inject(ModelingExerciseResolver);

        currentRoute = {} as ActivatedRouteSnapshot;
    });

    it('should resolve a ModelingExercise when exerciseId is provided', async () => {
        const dummyExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        const modelingExerciseService = TestBed.inject(ModelingExerciseService);
        vi.spyOn(modelingExerciseService, 'find').mockReturnValue(of(new HttpResponse({ body: dummyExercise })));

        currentRoute.params = { exerciseId: '123' };

        const result = await firstValueFrom(component.resolve(currentRoute));

        expect(result).toEqual(dummyExercise);
        expect(modelingExerciseService.find).toHaveBeenCalledWith('123');
    });

    it('should resolve a ModelingExercise for a course and exercise group', async () => {
        const dummyExerciseGroup = { id: 3 } as ExerciseGroup;
        const exerciseGroupService = TestBed.inject(ExerciseGroupService);
        vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(new HttpResponse({ body: dummyExerciseGroup })));

        currentRoute.params = { courseId: '1', examId: '2', exerciseGroupId: '3' };

        const result = await firstValueFrom(component.resolve(currentRoute));

        expect(result).toEqual(
            expect.objectContaining({
                diagramType: UMLDiagramType.ClassDiagram,
                exerciseGroup: dummyExerciseGroup,
            }),
        );
        expect(exerciseGroupService.find).toHaveBeenCalledWith('1', '2', '3');
    });

    it('should resolve a ModelingExercise for a course without an exercise group', async () => {
        const dummyCourse = { id: 1 } as Course;
        const courseService = TestBed.inject(CourseManagementService);
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: dummyCourse })));

        currentRoute.params = { courseId: '1' };

        const result = await firstValueFrom(component.resolve(currentRoute));

        expect(result).toEqual(
            expect.objectContaining({
                diagramType: UMLDiagramType.ClassDiagram,
                course: dummyCourse,
            }),
        );
        expect(courseService.findForManagement).toHaveBeenCalledWith('1');
    });

    it.each([
        { scope: 'a course', params: { courseId: '1' }, course: { id: 1 } as Course, exerciseGroup: undefined },
        { scope: 'an exercise group', params: { courseId: '1', examId: '2', exerciseGroupId: '3' }, course: undefined, exerciseGroup: { id: 3 } as ExerciseGroup },
    ])('should resolve the exercise read from a file into $scope', async ({ params, course, exerciseGroup }) => {
        const fromFile = new ModelingExercise(UMLDiagramType.ActivityDiagram, { id: 99 } as Course, undefined);
        vi.spyOn(TestBed.inject(Router), 'currentNavigation').mockReturnValue({ extras: importFromFileNavigation(fromFile).extras } as Navigation);
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(TestBed.inject(ExerciseGroupService), 'find').mockReturnValue(of(new HttpResponse({ body: exerciseGroup })));
        currentRoute.params = params;

        const result = await firstValueFrom(component.resolve(currentRoute));

        expect(result).toBe(fromFile);
        expect(result.diagramType).toBe(UMLDiagramType.ActivityDiagram);
        expect(result.course).toBe(course);
        expect(result.exerciseGroup).toBe(exerciseGroup);
    });

    it('should resolve a new class diagram ModelingExercise when the route names neither an exercise nor a course', async () => {
        currentRoute.params = {};

        const result = await firstValueFrom(component.resolve(currentRoute));

        expect(result).toBeInstanceOf(ModelingExercise);
        expect(result.diagramType).toBe(UMLDiagramType.ClassDiagram);
        expect(result.course).toBeUndefined();
        expect(result.exerciseGroup).toBeUndefined();
    });
});
