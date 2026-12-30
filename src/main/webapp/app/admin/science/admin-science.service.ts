import { HttpClient } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { ScienceResearchExportAudit } from 'app/admin/science/admin-science.model';

/** Loads the export audits, which the generated `AdminScienceApi` lacks because their filter is not a DTO on the server. */
@Service()
export class AdminScienceService {
    private readonly http = inject(HttpClient);
    private readonly resourceUrl = 'api/atlas/admin/science';

    getExportAudits(): Observable<ScienceResearchExportAudit[]> {
        return this.http.get<ScienceResearchExportAudit[]>(`${this.resourceUrl}/export-audits`);
    }
}
