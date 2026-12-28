import { Service, inject } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
    CompetencyContributionCardDTO,
    CompetencyExerciseLink,
    CourseCompetency,
    CourseCompetencyProgress,
    CourseCompetencyType,
} from 'app/atlas/shared/entities/competency.model';
import { map, tap } from 'rxjs/operators';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { CompetencyPageableSearch, SearchResult } from 'app/foundation/pagination/pageable-table';
import { HttpParams } from '@angular/common/http';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AccountService } from 'app/core/auth/account.service';
import { CompetencyRecommendation } from 'app/atlas/manage/generate-competencies/generate-competencies.component';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { Course } from 'app/course/shared/entities/course.model';
import { toCompetency, toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

type EntityArrayResponseType = HttpResponse<CourseCompetency[]>;
type EntityResponseDTOType = HttpResponse<CourseCompetencyResponse>;
type EntityArrayResponseDTOType = HttpResponse<CourseCompetencyResponse[]>;

@Service()
export class CourseCompetencyService {
    protected httpClient = inject(HttpClient);
    protected entityTitleService = inject(EntityTitleService);
    protected accountService = inject(AccountService);

    protected resourceURL = 'api/atlas';

    getForImport(pageable: CompetencyPageableSearch) {
        const params = this.createCompetencySearchHttpParams(pageable);
        return this.httpClient.get<SearchResult<CourseCompetencyResponse>>(`${this.resourceURL}/course-competencies/for-import`, { params, observe: 'response' }).pipe(
            map((resp) => {
                const body = resp.body;
                if (!body) {
                    const emptyResult: SearchResult<CourseCompetency> = { resultsOnPage: [], numberOfPages: 0 };
                    return emptyResult;
                }
                // The server omits an empty result list and a page count of 0, so a search without matches has neither.
                return cloneWith(body, {
                    resultsOnPage: (body.resultsOnPage ?? []).map((dto) => this.toCourseCompetency(dto)),
                    numberOfPages: body.numberOfPages ?? 0,
                });
            }),
        );
    }

    /**
     * Creates HttpParams for each field of the given pageable element.
     *
     * @param pageable the CompetencyPageableSearch to create HttpParams for
     * @return the HttpParams
     */
    private createCompetencySearchHttpParams(pageable: CompetencyPageableSearch) {
        return new HttpParams()
            .set('pageSize', String(pageable.pageSize))
            .set('page', String(pageable.page))
            .set('sortingOrder', pageable.sortingOrder)
            .set('sortedColumn', pageable.sortedColumn)
            .set('title', pageable.title)
            .set('description', pageable.description)
            .set('courseTitle', pageable.courseTitle)
            .set('semester', pageable.semester);
    }

    getAllForCourse(courseId: number, filtered = false): Observable<EntityArrayResponseType> {
        return this.httpClient
            .get<CourseCompetencyResponse[]>(`${this.resourceURL}/courses/${courseId}/course-competencies${filtered ? '?filter=true' : ''}`, { observe: 'response' })
            .pipe(
                map((res: EntityArrayResponseDTOType) => {
                    const competencies = res.body?.map((dto) => this.toCourseCompetency(dto)) ?? [];
                    competencies.forEach((competency) => {
                        this.postProcessCompetency(competency);
                    });
                    return new HttpResponse({ body: competencies, headers: res.headers, status: res.status, url: res.url ?? undefined });
                }),
                tap((res: EntityArrayResponseType) => res?.body?.forEach(this.sendTitlesToEntityTitleService.bind(this))),
            );
    }

    getCourseProgress(competencyId: number, courseId: number) {
        return this.httpClient.get<CourseCompetencyProgress>(`${this.resourceURL}/courses/${courseId}/course-competencies/${competencyId}/course-progress`, {
            observe: 'response',
        });
    }

    findById(competencyId: number, courseId: number) {
        return this.httpClient.get<CourseCompetencyResponse>(`${this.resourceURL}/courses/${courseId}/course-competencies/${competencyId}`, { observe: 'response' }).pipe(
            map((res: EntityResponseDTOType) => {
                const competency = res.body ? this.toCourseCompetency(res.body) : undefined;
                this.postProcessCompetency(competency);
                this.sendTitlesToEntityTitleService(competency);
                return new HttpResponse({ body: competency, headers: res.headers, status: res.status, url: res.url ?? undefined });
            }),
        );
    }

    // triggers the generation of competencies from the given course description
    // the generated competencies are returned asynchronously over the websocket on the topic /topic/iris/competencies/{courseId}
    generateCompetenciesFromCourseDescription(courseId: number, courseDescription: string, currentCompetencies: CompetencyRecommendation[]): Observable<HttpResponse<void>> {
        const params = {
            courseDescription: courseDescription,
            currentCompetencies: currentCompetencies,
        };
        return this.httpClient.post<void>(`${this.resourceURL}/courses/${courseId}/course-competencies/generate-from-description`, params, {
            observe: 'response',
        });
    }

    getCourseCompetencyTitles(courseId: number, excludeId?: number) {
        let params = new HttpParams();
        if (excludeId !== undefined) {
            params = params.set('excludeId', excludeId.toString());
        }
        return this.httpClient.get<string[]>(`${this.resourceURL}/courses/${courseId}/course-competencies/titles`, {
            params,
            observe: 'response',
        });
    }

    /**
     * Retrieves the competency contributions for the given exercise.
     *
     * @param exerciseId the id of the exercise for which to get the contributions
     * @return an Observable of HttpResponse containing the list of competency contributions
     */
    getCompetencyContributionsForExercise(exerciseId: number) {
        return this.httpClient.get<CompetencyContributionCardDTO[]>(`${this.resourceURL}/exercises/${exerciseId}/contributions`, { observe: 'response' });
    }

    /**
     * Retrieves the competency contributions for the given lecture unit.
     *
     * @param lectureUnitId the id of the lecture unit for which to get the contributions
     * @return an Observable of HttpResponse containing the list of competency contributions
     */
    getCompetencyContributionsForLectureUnit(lectureUnitId: number) {
        return this.httpClient.get<CompetencyContributionCardDTO[]>(`${this.resourceURL}/lecture-units/${lectureUnitId}/contributions`, { observe: 'response' });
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

    private toCourseCompetency(dto: CourseCompetencyResponse): CourseCompetency {
        if (dto.type === CourseCompetencyType.PREREQUISITE) {
            return toPrerequisite(dto);
        }
        return toCompetency(dto);
    }
}
