import { Service, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { SystemHealthOverview } from 'app/admin/health/health.model';
import { Observable } from 'rxjs';

@Service()
export class HealthService {
    private http = inject(HttpClient);

    /** Returns the latest stored check at once, with its age and the history of the last 30 minutes. If nothing is stored, the server checks every service now. */
    getLatestHealth(): Observable<SystemHealthOverview> {
        return this.http.get<SystemHealthOverview>('api/core/admin/health');
    }

    /** Checks every service now and returns the result together with the history of the last 30 minutes. */
    checkHealth(): Observable<SystemHealthOverview> {
        return this.http.get<SystemHealthOverview>('api/core/admin/health', { params: { live: true } });
    }
}
