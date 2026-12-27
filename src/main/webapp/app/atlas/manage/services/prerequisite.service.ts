import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map, tap } from 'rxjs/operators';
import { toCompetencyWithTailRelation, toCourseCompetencyRequestDTO, toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CompetencyWithTailRelationDTO, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { PrerequisiteApi } from 'app/openapi/api/prerequisite-api';
import { CompetencyImportOptions } from 'app/openapi/model/competency-import-options';
import { CompetencyWithTailRelation } from 'app/openapi/model/competency-with-tail-relation';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

@Service()
export class PrerequisiteService {
    private readonly prerequisiteApi = inject(PrerequisiteApi);
    private readonly courseCompetencyService = inject(CourseCompetencyService);

    getAllForCourse(courseId: number): Observable<Prerequisite[]> {
        return this.prerequisiteApi.getPrerequisitesWithProgress(courseId).pipe(
            map((dtos) => dtos.map((dto) => this.hydrate(dto))),
            tap((prerequisites) => prerequisites.forEach((prerequisite) => this.courseCompetencyService.sendTitlesToEntityTitleService(prerequisite))),
        );
    }

    findById(prerequisiteId: number, courseId: number): Observable<Prerequisite> {
        return this.prerequisiteApi.getPrerequisite(prerequisiteId, courseId).pipe(
            map((dto) => this.hydrate(dto)),
            tap((prerequisite) => this.courseCompetencyService.sendTitlesToEntityTitleService(prerequisite)),
        );
    }

    create(prerequisite: Prerequisite, courseId: number): Observable<Prerequisite> {
        return this.prerequisiteApi.createPrerequisite(courseId, toCourseCompetencyRequestDTO(prerequisite)).pipe(map((dto) => this.hydrate(dto)));
    }

    importBulk(courseCompetencies: CourseCompetency[], courseId: number, importRelations: boolean): Observable<CompetencyWithTailRelationDTO[]> {
        const payload: CompetencyImportOptions = {
            competencyIds: courseCompetencies.map((competency) => competency.id).filter((id): id is number => id !== undefined),
            importRelations,
            importExercises: false,
            importLectures: false,
        };
        return this.prerequisiteApi.importPrerequisites(courseId, payload).pipe(map((dtos) => this.hydrateImported(dtos)));
    }

    importAll(courseId: number, sourceCourseId: number, importRelations: boolean): Observable<CompetencyWithTailRelationDTO[]> {
        const payload: CompetencyImportOptions = {
            competencyIds: [],
            sourceCourseId,
            importRelations,
            importExercises: false,
            importLectures: false,
        };
        return this.prerequisiteApi.importAllPrerequisitesFromCourse(courseId, payload).pipe(map((dtos) => this.hydrateImported(dtos)));
    }

    importStandardizedCompetencies(competencyIdsToImport: number[], courseId: number) {
        return this.prerequisiteApi.importStandardizedPrerequisites(courseId, competencyIdsToImport);
    }

    update(prerequisite: Prerequisite, courseId: number): Observable<Prerequisite> {
        return this.prerequisiteApi.updatePrerequisite(courseId, toCourseCompetencyRequestDTO(prerequisite)).pipe(map((dto) => this.hydrate(dto)));
    }

    delete(prerequisiteId: number, courseId: number) {
        return this.prerequisiteApi.deletePrerequisite(prerequisiteId, courseId);
    }

    private hydrate(dto: CourseCompetencyResponse): Prerequisite {
        const prerequisite = toPrerequisite(dto);
        this.courseCompetencyService.postProcessCompetency(prerequisite);
        return prerequisite;
    }

    private hydrateImported(dtos: CompetencyWithTailRelation[]): CompetencyWithTailRelationDTO[] {
        return dtos.map((dto) => toCompetencyWithTailRelation(dto, (competency) => this.hydrate(competency)));
    }
}
