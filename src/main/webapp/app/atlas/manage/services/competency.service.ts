import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map, tap } from 'rxjs/operators';
import { toCompetency, toCompetencyWithTailRelation, toCourseCompetencyRequestDTO } from 'app/atlas/shared/dto/course-competency-response.dto';
import { Competency, CompetencyWithTailRelationDTO, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { CompetencyApi } from 'app/openapi/api/competency-api';
import { CompetencyImportOptions } from 'app/openapi/model/competency-import-options';
import { CompetencyWithTailRelation } from 'app/openapi/model/competency-with-tail-relation';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

@Service()
export class CompetencyService {
    private readonly competencyApi = inject(CompetencyApi);
    private readonly courseCompetencyService = inject(CourseCompetencyService);

    getAllForCourse(courseId: number): Observable<Competency[]> {
        return this.competencyApi.getCompetenciesWithProgress(courseId).pipe(
            map((dtos) => dtos.map((dto) => this.hydrate(dto))),
            tap((competencies) => competencies.forEach((competency) => this.courseCompetencyService.sendTitlesToEntityTitleService(competency))),
        );
    }

    findById(competencyId: number, courseId: number): Observable<Competency> {
        return this.competencyApi.getCompetency(competencyId, courseId).pipe(
            map((dto) => this.hydrate(dto)),
            tap((competency) => this.courseCompetencyService.sendTitlesToEntityTitleService(competency)),
        );
    }

    create(competency: Competency, courseId: number): Observable<Competency> {
        return this.competencyApi.createCompetency(courseId, toCourseCompetencyRequestDTO(competency)).pipe(map((dto) => this.hydrate(dto)));
    }

    /** Creates a competency through the server-owned Hyperion checklist provenance route. */
    createFromHyperionChecklist(competency: Competency, courseId: number): Observable<Competency> {
        return this.competencyApi.createCompetencyGeneratedFromHyperionChecklist(courseId, toCourseCompetencyRequestDTO(competency)).pipe(map((dto) => this.hydrate(dto)));
    }

    createBulkFromCourseDescription(competencies: Competency[], courseId: number): Observable<Competency[]> {
        return this.competencyApi
            .createCompetenciesGeneratedFromDescription(courseId, competencies.map(toCourseCompetencyRequestDTO))
            .pipe(map((dtos) => dtos.map((dto) => this.hydrate(dto))));
    }

    importBulk(courseCompetencies: CourseCompetency[], courseId: number, importRelations: boolean): Observable<CompetencyWithTailRelationDTO[]> {
        const payload: CompetencyImportOptions = {
            competencyIds: courseCompetencies.map((competency) => competency.id).filter((id): id is number => id !== undefined),
            importRelations,
            importExercises: false,
            importLectures: false,
        };
        return this.competencyApi.importCompetencies(courseId, payload).pipe(map((dtos) => this.hydrateImported(dtos)));
    }

    importAll(courseId: number, sourceCourseId: number, importRelations: boolean): Observable<CompetencyWithTailRelationDTO[]> {
        const payload: CompetencyImportOptions = {
            competencyIds: [],
            sourceCourseId,
            importRelations,
            importExercises: false,
            importLectures: false,
        };
        return this.competencyApi.importAllCompetenciesFromCourse(courseId, payload).pipe(map((dtos) => this.hydrateImported(dtos)));
    }

    importStandardizedCompetencies(competencyIdsToImport: number[], courseId: number) {
        return this.competencyApi.importStandardizedCompetencies(courseId, competencyIdsToImport);
    }

    update(competency: Competency, courseId: number): Observable<Competency> {
        return this.competencyApi.updateCompetency(courseId, toCourseCompetencyRequestDTO(competency)).pipe(map((dto) => this.hydrate(dto)));
    }

    delete(competencyId: number, courseId: number) {
        return this.competencyApi.deleteCompetency(competencyId, courseId);
    }

    private hydrate(dto: CourseCompetencyResponse): Competency {
        const competency = toCompetency(dto);
        this.courseCompetencyService.postProcessCompetency(competency);
        return competency;
    }

    private hydrateImported(dtos: CompetencyWithTailRelation[]): CompetencyWithTailRelationDTO[] {
        return dtos.map((dto) => toCompetencyWithTailRelation(dto, (competency) => this.hydrate(competency)));
    }
}
