import { PROFILE_DEV, PROFILE_PROD } from 'app/app.constants';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';

export class MockProfileService {
    public getProfileInfo = (): ProfileInfo =>
        ({
            programmingLanguageFeatures: [],
            activeProfiles: [],
            activeModuleFeatures: [],
            gocastEnabled: false,
            testServer: false,
            packageNamePrefix: 'de.tum.cit.aet',
            git: {
                branch: 'develop',
                commit: {
                    id: { abbrev: 'abc1234' },
                    time: new Date().toISOString(),
                    user: { name: 'Test User' },
                },
            },
        }) as unknown as ProfileInfo;

    public isCourseHomeAiAvailable = (): boolean => this.getProfileInfo().courseHomeAiAvailable === true;

    public isLLMDeploymentEnabled = (): boolean => false;

    public isGocastEnabled = (): boolean => this.getProfileInfo().gocastEnabled ?? false;

    public isProfileActive = (profile: string): boolean => this.getProfileInfo().activeProfiles?.includes(profile) ?? false;

    public isModuleFeatureActive = (feature: string): boolean => this.getProfileInfo().activeModuleFeatures?.includes(feature) ?? false;

    public isDevelopment = (): boolean => this.isProfileActive(PROFILE_DEV) ?? false;

    public isProduction = (): boolean => this.isProfileActive(PROFILE_PROD) ?? false;

    public isTestServer = (): boolean => this.getProfileInfo().testServer ?? false;

    public isSeasonalFeaturesEnabled = (): boolean => this.getProfileInfo().seasonalFeaturesEnabled === true;
}
