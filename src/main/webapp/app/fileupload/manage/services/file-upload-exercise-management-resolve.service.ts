import { exerciseForImportFromFile } from 'app/exercise/import/import-from-file-navigation';
import { resolveExerciseWithImportDestination } from 'app/exercise/import/resolve-exercise-import-destination';
import { isExamExerciseRoute } from 'app/exercise/util/exercise-detail-route-context';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { FileUploadExerciseService } from 'app/fileupload/manage/services/file-upload-exercise.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Course } from 'app/course/shared/entities/course.model';
import { Service, inject } from '@angular/core';
import { ActivatedRouteSnapshot, Resolve, Router } from '@angular/router';
import { HttpResponse } from '@angular/common/http';
import { filter, map, of } from 'rxjs';

@Service()
export class FileUploadExerciseManagementResolve implements Resolve<FileUploadExercise> {
    private fileUploadExerciseService = inject(FileUploadExerciseService);
    private router = inject(Router);
    private courseService = inject(CourseManagementService);
    private exerciseGroupService = inject(ExerciseGroupService);

    /**
     * Resolves the route and initializes file upload exercise either from exerciseId (existing exercise) or
     * from course id (new exercise)
     * @param route
     */
    resolve(route: ActivatedRouteSnapshot) {
        if (route.params['exerciseId']) {
            const source = isExamExerciseRoute(route)
                ? this.fileUploadExerciseService.findForExam(route.params['exerciseId'])
                : this.fileUploadExerciseService.find(route.params['exerciseId']);
            return resolveExerciseWithImportDestination(route, source, this.courseService, this.exerciseGroupService);
        } else if (route.params['courseId']) {
            if (route.params['examId'] && route.params['exerciseGroupId']) {
                return this.exerciseGroupService.find(route.params['courseId'], route.params['examId'], route.params['exerciseGroupId']).pipe(
                    filter((res) => !!res.body),
                    map((exerciseGroup: HttpResponse<ExerciseGroup>) => {
                        const fromFile = exerciseForImportFromFile<FileUploadExercise>(this.router, undefined, exerciseGroup.body!);
                        if (fromFile) {
                            return fromFile;
                        }
                        const fileUploadExercise = new FileUploadExercise(undefined, exerciseGroup.body!);
                        fileUploadExercise.filePattern = 'pdf, png';
                        return fileUploadExercise;
                    }),
                );
            } else {
                return this.courseService.findForManagement(route.params['courseId']).pipe(
                    filter((res) => !!res.body),
                    map((course: HttpResponse<Course>) => {
                        const fromFile = exerciseForImportFromFile<FileUploadExercise>(this.router, course.body!, undefined);
                        if (fromFile) {
                            return fromFile;
                        }
                        const fileUploadExercise = new FileUploadExercise(course.body!, undefined);
                        fileUploadExercise.filePattern = 'pdf, png';
                        return fileUploadExercise;
                    }),
                );
            }
        }
        return of(new FileUploadExercise(undefined, undefined));
    }
}
