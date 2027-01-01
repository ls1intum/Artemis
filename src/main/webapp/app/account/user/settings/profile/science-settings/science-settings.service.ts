import { Service, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Observable, of } from 'rxjs';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { ScienceApi } from 'app/openapi/api/science-api';
import { ScienceCourseConsent } from 'app/openapi/model/science-course-consent';
import { ScienceCourseConsentSettings } from 'app/openapi/model/science-course-consent-settings';

/**
 * Loads the science consents, but only while the Atlas module is active. It keeps no state: every page loads what it
 * shows and owns the result, so nothing outlives the page or the session of the user who loaded it.
 */
@Service()
export class ScienceSettingsService {
    private readonly scienceApi = inject(ScienceApi);
    private readonly profileService = inject(ProfileService);

    /**
     * Loads the consent history of every course the user may decide for, for the settings page. Each caller handles a
     * failure itself, so the global error alert is skipped.
     */
    getConsents(): Observable<ScienceCourseConsentSettings[]> {
        if (!this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS)) {
            return of([]);
        }
        const context = new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
        return this.scienceApi.getConsentsForCurrentUser({ context });
    }

    /**
     * Loads the consent state of one course, on course entry. A failure is the caller's to handle, so the global error
     * alert is skipped: the student cannot act on it.
     */
    getConsentForCourse(courseId: number): Observable<ScienceCourseConsent | undefined> {
        if (!this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS)) {
            return of(undefined);
        }
        const context = new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
        return this.scienceApi.getConsentForCurrentUser(courseId, { context });
    }
}
