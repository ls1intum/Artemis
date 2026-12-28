import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map, tap } from 'rxjs/operators';
import { CompetencyExerciseLink, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { CompetencyPageableSearch, SearchResult } from 'app/foundation/pagination/pageable-table';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AccountService } from 'app/core/auth/account.service';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { Course } from 'app/course/shared/entities/course.model';
import { toCourseCompetency } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';

@Service()
export class CourseCompetencyService {
    private readonly courseCompetencyApi = inject(CourseCompetencyApi);
    private readonly entityTitleService = inject(EntityTitleService);
    private readonly accountService = inject(AccountService);

    getForImport(search: CompetencyPageableSearch): Observable<SearchResult<CourseCompetency>> {
        const { page, pageSize, sortedColumn, sortingOrder, title, description, courseTitle, semester } = search;
        return this.courseCompetencyApi.getCompetenciesForImport(page, pageSize, sortedColumn, sortingOrder, title, description, courseTitle, semester).pipe(
            map((result) => ({
                // The server omits an empty result list.
                resultsOnPage: (result.resultsOnPage ?? []).map(toCourseCompetency),
                numberOfPages: result.numberOfPages,
            })),
        );
    }

    /** Loads the competencies and prerequisites of a course, sets the access rights of their courses and exercises, and publishes their titles. */
    getAllForCourse(courseId: number): Observable<CourseCompetency[]> {
        return this.courseCompetencyApi.getCourseCompetenciesWithProgress(courseId).pipe(
            map((competencies) => competencies.map(toCourseCompetency)),
            tap((competencies) => competencies.forEach((competency) => this.prepareLoadedCompetency(competency))),
        );
    }

    /** Loads one competency or prerequisite, sets the access rights of its course and exercises, and publishes its title. */
    findById(competencyId: number, courseId: number): Observable<CourseCompetency> {
        return this.courseCompetencyApi.getCourseCompetency(competencyId, courseId).pipe(
            map(toCourseCompetency),
            tap((competency) => this.prepareLoadedCompetency(competency)),
        );
    }

    private prepareLoadedCompetency(competency: CourseCompetency): void {
        this.postProcessCompetency(competency);
        this.sendTitlesToEntityTitleService(competency);
    }

    postProcessCompetency(competency: CourseCompetency | undefined): CourseCompetency | undefined {
        if (!competency) {
            return competency;
        }
        if (competency.softDueDate) {
            competency.softDueDate = convertDateFromServer(competency.softDueDate);
        }
        if (competency.course) {
            this.accountService.setAccessRightsForCourse(competency.course);
        }
        this.convertExerciseLinksFromServer(competency.exerciseLinks, competency.course);

        return competency;
    }

    private convertExerciseLinksFromServer(exerciseLinks: CompetencyExerciseLink[] | undefined, course?: Course) {
        exerciseLinks?.forEach((exerciseLink) => {
            exerciseLink.exercise = ExerciseService.convertExerciseDatesFromServer(exerciseLink.exercise);
            if (exerciseLink.exercise) {
                if (course && !exerciseLink.exercise.course) {
                    exerciseLink.exercise.course = course;
                }
                this.accountService.setAccessRightsForExercise(exerciseLink.exercise);
            }
        });
    }

    sendTitlesToEntityTitleService(competency: CourseCompetency | undefined | null) {
        this.entityTitleService.setTitle(EntityType.COMPETENCY, [competency?.id], competency?.title);
    }
}
