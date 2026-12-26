import { Service, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { ModuleFeature, PROFILE_DEV, PROFILE_PROD, ProfileFeature } from 'app/app.constants';
import { ProfileInfo } from '../profile-info.model';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { BrowserFingerprintService } from 'app/account/fingerprint/browser-fingerprint.service';
import { firstValueFrom } from 'rxjs';
import { setAllowedImageHosts } from 'app/foundation/util/image-host-policy.util';

@Service()
export class ProfileService {
    private http = inject(HttpClient);
    private featureToggleService = inject(FeatureToggleService);
    private browserFingerprintService = inject(BrowserFingerprintService);

    /** Internal mutable reference */
    private profileInfo!: ProfileInfo; // set in loadProfileInfo(), called once by the app initializer before any read

    // Should only be called once by the app initializer
    public async loadProfileInfo(): Promise<void> {
        this.profileInfo = await firstValueFrom(this.http.get<ProfileInfo>('management/info'));
        this.featureToggleService.initializeFeatureToggles(this.profileInfo.features);
        this.browserFingerprintService.initialize(this.profileInfo.studentExamStoreSessionData);
        setAllowedImageHosts(this.profileInfo.allowedImageHosts);
    }

    /** Public readonly getter */
    public getProfileInfo(): ProfileInfo {
        return this.profileInfo;
    }

    public isProfileActive(profile: ProfileFeature) {
        return this.profileInfo.activeProfiles?.includes(profile) ?? false;
    }

    // TODO: rename to isFeatureActive
    public isModuleFeatureActive(feature: ModuleFeature) {
        return this.profileInfo.activeModuleFeatures?.includes(feature) ?? false;
    }

    public isDevelopment(): boolean {
        return this.isProfileActive(PROFILE_DEV) ?? false;
    }

    public isLLMDeploymentEnabled(): boolean {
        // Only the administrator's global confirmation offers local inference for the shared preference. A Home provider does not establish that the connected services support it.
        return this.profileInfo.localLLMDeploymentEnabled ?? false;
    }

    public isCourseHomeAiAvailable(): boolean {
        return this.profileInfo.courseHomeAiAvailable === true;
    }

    public isGocastEnabled(): boolean {
        return this.profileInfo.gocastEnabled ?? false;
    }

    public isProduction(): boolean {
        return this.isProfileActive(PROFILE_PROD) ?? false;
    }

    public isTestServer(): boolean {
        return this.profileInfo.testServer ?? false;
    }

    public isSeasonalFeaturesEnabled(): boolean {
        // An `INFO_SEASONALFEATURESENABLED` environment variable arrives as a string, so the string 'false' must not count as enabled.
        const enabled = this.profileInfo.seasonalFeaturesEnabled;
        return enabled === true || enabled === 'true';
    }
}
