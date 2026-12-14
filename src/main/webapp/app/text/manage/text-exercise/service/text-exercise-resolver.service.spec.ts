/**
 * Tests for TextExerciseResolver.
 * Verifies the resolver's behavior for resolving text exercises in different contexts.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { TextExerciseResolver } from 'app/text/manage/text-exercise/service/text-exercise-resolver.service';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import { MockProvider } from 'ng-mocks';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseManagementResolve } from 'app/course/manage/services/course-management-resolve.service';
import { ActivatedRouteSnapshot, Navigation, Router } from '@angular/router';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { Subject, of } from 'rxjs';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { Course } from 'app/course/shared/entities/course.model';

describe('TextExerciseResolver', () => {
    let resolver: TextExerciseResolver;
    let route: ActivatedRouteSnapshot;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                MockProvider(CourseManagementService),
                MockProvider(TextExerciseService),
                MockProvider(ExerciseGroupService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        resolver = TestBed.inject(TextExerciseResolver);
        route = new ActivatedRouteSnapshot();
        vi.spyOn(route, 'pathFromRoot', 'get').mockReturnValue([route]);
        vi.spyOn(route, 'parent', 'get').mockReturnValue(null);
    });

    it('should resolve a TextExercise when exerciseId is provided', () => {
        const dummyExercise = new TextExercise(undefined, undefined);
        const textExerciseService = TestBed.inject(TextExerciseService);
        vi.spyOn(textExerciseService, 'find').mockReturnValue(of(new HttpResponse({ body: dummyExercise })));

        route.params = { exerciseId: '123' };

        resolver.resolve(route).subscribe((result) => {
            expect(result).toEqual(dummyExercise);
        });

        expect(textExerciseService.find).toHaveBeenCalledWith('123', true);
    });

    it('exposes an imported exercise only after the destination course is available', () => {
        const source = new TextExercise({ id: 1 } as Course, undefined);
        const destination = new Subject<HttpResponse<Course>>();
        vi.spyOn(TestBed.inject(TextExerciseService), 'find').mockReturnValue(of(new HttpResponse({ body: source })));
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForManagement').mockReturnValue(destination);
        route.params = { exerciseId: 123, courseId: 2 };
        route.queryParams = {};
        vi.spyOn(route, 'routeConfig', 'get').mockReturnValue({ path: 'text-exercises/:exerciseId/import' });

        const ready = vi.fn();
        resolver.resolve(route).subscribe(ready);
        expect(ready).not.toHaveBeenCalled();
        destination.next(new HttpResponse({ body: { id: 2 } as Course }));
        destination.complete();
        expect(ready).toHaveBeenCalledWith(expect.objectContaining({ course: { id: 2 }, exerciseGroup: undefined }));
    });

    it('reuses the destination resolved by the course-management route', () => {
        const destination = { id: 2 } as Course;
        const parent = new ActivatedRouteSnapshot();
        parent.data = { course: destination };
        vi.spyOn(parent, 'routeConfig', 'get').mockReturnValue({ resolve: { course: CourseManagementResolve } });
        vi.spyOn(route, 'parent', 'get').mockReturnValue(parent);
        vi.spyOn(route, 'routeConfig', 'get').mockReturnValue({ path: 'text-exercises/:exerciseId/import' });
        route.params = { exerciseId: 123, courseId: '2' };
        route.queryParams = {};
        const source = new TextExercise({ id: 1 } as Course, undefined);
        vi.spyOn(TestBed.inject(TextExerciseService), 'find').mockReturnValue(of(new HttpResponse({ body: source })));
        const findCourse = vi.spyOn(TestBed.inject(CourseManagementService), 'findForManagement').mockReturnValue(of(new HttpResponse({ body: destination })));
        const ready = vi.fn();
        resolver.resolve(route).subscribe(ready);
        expect(ready).toHaveBeenCalledWith(expect.objectContaining({ course: destination, exerciseGroup: undefined }));
        expect(findCourse).not.toHaveBeenCalled();
    });

    it('should resolve the exercise read from a file for a new exercise of a course', () => {
        const course = { id: 1 } as Course;
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
        const fromFile = new TextExercise(undefined, undefined);
        fromFile.title = 'From file';
        vi.spyOn(TestBed.inject(Router), 'currentNavigation').mockReturnValue({ extras: { state: { exerciseForImportFromFile: fromFile } } } as unknown as Navigation);
        route.params = { courseId: '1' };

        let result: TextExercise | undefined;
        resolver.resolve(route).subscribe((exercise) => (result = exercise));

        expect(result).toBe(fromFile);
        expect(result?.course).toBe(course);
    });

    it('should resolve a TextExercise for a course and exercise group', () => {
        const dummyExerciseGroup = { id: 3 } as ExerciseGroup;
        const exerciseGroupService = TestBed.inject(ExerciseGroupService);
        vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(new HttpResponse({ body: dummyExerciseGroup })));

        route.params = { courseId: '1', examId: '2', exerciseGroupId: '3' };

        resolver.resolve(route).subscribe((result) => {
            expect(result).toEqual(
                expect.objectContaining({
                    exerciseGroup: dummyExerciseGroup,
                }),
            );
        });

        expect(exerciseGroupService.find).toHaveBeenCalledWith('1', '2', '3');
    });

    it('should resolve a TextExercise for a course without an exercise group', () => {
        const dummyCourse = { id: 1 } as Course;
        const courseService = TestBed.inject(CourseManagementService);
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: dummyCourse })));

        route.params = { courseId: '1' };

        resolver.resolve(route).subscribe((result) => {
            expect(result).toEqual(
                expect.objectContaining({
                    course: dummyCourse,
                }),
            );
        });

        expect(courseService.findForManagement).toHaveBeenCalledWith('1');
    });
    it('should resolve exam details from an ancestor with the same options', () => {
        const detailService = TestBed.inject(TextExerciseService);
        const exercise = new TextExercise(undefined, undefined);
        const examFind = vi.spyOn(detailService, 'findForExam').mockReturnValue(of(new HttpResponse({ body: exercise })));
        vi.spyOn(detailService, 'find').mockReturnValue(of(new HttpResponse({ body: exercise })));
        const snapshot = new ActivatedRouteSnapshot();
        snapshot.params = { exerciseId: 123 };
        const ancestor = new ActivatedRouteSnapshot();
        ancestor.params = { examId: 7 };
        vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([ancestor, snapshot]);
        resolver.resolve(snapshot).subscribe((result) => expect(result).toBe(exercise));
        expect(examFind).toHaveBeenCalledExactlyOnceWith(123, true);
        expect(detailService.find).not.toHaveBeenCalled();
    });

    it.each([
        ['true', false],
        ['false', true],
        [undefined, true],
    ])('uses import source flag %s before target exam context %s after reload', (sourceFlag, targetIsExam) => {
        const detailService = TestBed.inject(TextExerciseService);
        const exercise = new TextExercise(undefined, undefined);
        const courseFind = vi.spyOn(detailService, 'find').mockReturnValue(of(new HttpResponse({ body: exercise })));
        const examFind = vi.spyOn(detailService, 'findForExam').mockReturnValue(of(new HttpResponse({ body: exercise })));
        const snapshot = new ActivatedRouteSnapshot();
        const targetCourse = { id: 8 } as Course;
        const targetGroup = { id: 9 } as ExerciseGroup;
        vi.spyOn(TestBed.inject(CourseManagementService), 'findForManagement').mockReturnValue(of(new HttpResponse({ body: targetCourse })));
        vi.spyOn(TestBed.inject(ExerciseGroupService), 'find').mockReturnValue(of(new HttpResponse({ body: targetGroup })));
        snapshot.params = { exerciseId: 123, courseId: 8, ...(targetIsExam ? { examId: 7, exerciseGroupId: 9 } : {}) };
        vi.spyOn(snapshot, 'parent', 'get').mockReturnValue(null);
        snapshot.queryParams = sourceFlag === undefined ? {} : { sourceIsExamExercise: sourceFlag };
        vi.spyOn(snapshot, 'routeConfig', 'get').mockReturnValue({ path: 'exercises/:exerciseId/import' });
        vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
        const ready = vi.fn();
        resolver.resolve(snapshot).subscribe(ready);
        expect(ready).toHaveBeenCalledWith(expect.objectContaining({ course: targetIsExam ? undefined : targetCourse, exerciseGroup: targetIsExam ? targetGroup : undefined }));
        expect(sourceFlag === 'true' ? examFind : courseFind).toHaveBeenCalledExactlyOnceWith(123, true);
        expect(sourceFlag === 'true' ? courseFind : examFind).not.toHaveBeenCalled();
    });
});
