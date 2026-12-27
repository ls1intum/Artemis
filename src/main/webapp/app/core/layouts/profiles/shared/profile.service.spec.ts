import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_EXAM, PROFILE_DEV, PROFILE_PROD } from 'app/app.constants';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { BrowserFingerprintService } from 'app/account/fingerprint/browser-fingerprint.service';
import { DataGuard } from 'app/account/user/settings/ai-experience/data-guard.service';
import { isImageSourceAllowed, setAllowedImageHosts } from 'app/foundation/util/image-host-policy.util';
import { expectedProfileInfo } from 'test/helpers/sample/profile-info-sample-data';

describe('ProfileService', () => {
    let service: ProfileService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                LocalStorageService,
                SessionStorageService,
                { provide: Router, useClass: MockRouter },
                { provide: BrowserFingerprintService, useValue: { initialize: vi.fn() } },
            ],
        });
        service = TestBed.inject(ProfileService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    describe('Service methods', () => {
        it('should call correct URL', async () => {
            const loaded = service.loadProfileInfo();

            const req = httpMock.expectOne({ method: 'GET' });
            const infoUrl = 'management/info';
            expect(req.request.url).toEqual(infoUrl);

            req.flush({ activeProfiles: [] });
            await loaded;
        });

        it('should hand the allowed image hosts to the markdown rendering', async () => {
            const promise = service.loadProfileInfo();
            httpMock.expectOne('management/info').flush({ ...expectedProfileInfo, allowedImageHosts: 'images.example.net' });
            await promise;

            expect(isImageSourceAllowed('https://images.example.net/a.png')).toBe(true);
            expect(isImageSourceAllowed('https://other.example.org/a.png')).toBe(false);
            setAllowedImageHosts(undefined);
        });

        it('should get the profile info', async () => {
            const featureSpy = vi.spyOn(service['featureToggleService'], 'initializeFeatureToggles');
            const fingerprintSpy = vi.spyOn(service['browserFingerprintService'], 'initialize');

            const promise = service.loadProfileInfo();
            const req = httpMock.expectOne('management/info');
            expect(req.request.method).toBe('GET');

            req.flush(expectedProfileInfo);

            await promise; // wait for the async method to complete

            expect(service.getProfileInfo()).toEqual(expectedProfileInfo);
            expect(featureSpy).toHaveBeenCalledWith(expectedProfileInfo.features);
            expect(fingerprintSpy).toHaveBeenCalledWith(expectedProfileInfo.studentExamStoreSessionData);
        });

        it('should return true if the profile is active', () => {
            // @ts-ignore
            service.profileInfo = { activeProfiles: [PROFILE_DEV, PROFILE_PROD] };
            expect(service.isProfileActive(PROFILE_DEV)).toBe(true);
            expect(service.isProfileActive(PROFILE_PROD)).toBe(true);
        });

        it('should return false if the profile is not active', () => {
            // @ts-ignore
            service.profileInfo = { activeProfiles: [PROFILE_PROD] };
            expect(service.isProfileActive(PROFILE_DEV)).toBe(false);
        });

        it('should return false if activeProfiles is undefined', () => {
            // @ts-ignore
            service.profileInfo = {};
            expect(service.isProfileActive(PROFILE_DEV)).toBe(false);
        });

        describe('isModuleFeatureActive', () => {
            it('should return true if the module feature is active', () => {
                // @ts-ignore
                service.profileInfo = { activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_EXAM] };
                expect(service.isModuleFeatureActive(MODULE_FEATURE_ATLAS)).toBe(true);
                expect(service.isModuleFeatureActive(MODULE_FEATURE_EXAM)).toBe(true);
            });

            it('should return false if the module feature is not active', () => {
                // @ts-ignore
                service.profileInfo = { activeModuleFeatures: [MODULE_FEATURE_ATLAS] };
                expect(service.isModuleFeatureActive(MODULE_FEATURE_EXAM)).toBe(false);
            });

            it('should return false if activeModuleFeatures is undefined', () => {
                // @ts-ignore
                service.profileInfo = {};
                expect(service.isModuleFeatureActive(MODULE_FEATURE_ATLAS)).toBe(false);
            });
        });

        describe('isGocastEnabled', () => {
            it('should expose the published Gocast availability', () => {
                // @ts-ignore
                service.profileInfo = { gocastEnabled: true };
                expect(service.isGocastEnabled()).toBe(true);
            });

            it('should default to unavailable when the server does not publish Gocast availability', () => {
                // @ts-ignore
                service.profileInfo = {};
                expect(service.isGocastEnabled()).toBe(false);
            });
        });

        describe('isDevelopment', () => {
            it('should return true when dev profile is active', () => {
                // @ts-ignore
                service.profileInfo = { activeProfiles: [PROFILE_DEV] };
                expect(service.isDevelopment()).toBe(true);
            });

            it('should return false when dev profile is not active', () => {
                // @ts-ignore
                service.profileInfo = { activeProfiles: [PROFILE_PROD] };
                expect(service.isDevelopment()).toBe(false);
            });

            it('should return false when activeProfiles is undefined', () => {
                // @ts-ignore
                service.profileInfo = {};
                expect(service.isDevelopment()).toBe(false);
            });
        });

        describe('isProduction', () => {
            it('should return true when prod profile is active', () => {
                // @ts-ignore
                service.profileInfo = { activeProfiles: [PROFILE_PROD] };
                expect(service.isProduction()).toBe(true);
            });

            it('should return false when prod profile is not active', () => {
                // @ts-ignore
                service.profileInfo = { activeProfiles: [PROFILE_DEV] };
                expect(service.isProduction()).toBe(false);
            });

            it('should return false when activeProfiles is undefined', () => {
                // @ts-ignore
                service.profileInfo = {};
                expect(service.isProduction()).toBe(false);
            });
        });

        describe('isTestServer', () => {
            it('should return true when testServer is true', () => {
                // @ts-ignore
                service.profileInfo = { testServer: true };
                expect(service.isTestServer()).toBe(true);
            });

            it('should return false when testServer is false', () => {
                // @ts-ignore
                service.profileInfo = { testServer: false };
                expect(service.isTestServer()).toBe(false);
            });

            it('should return false when testServer is undefined', () => {
                // @ts-ignore
                service.profileInfo = {};
                expect(service.isTestServer()).toBe(false);
            });
        });

        describe('isSeasonalFeaturesEnabled', () => {
            it.each([
                { value: true, expected: true },
                { value: 'true', expected: true },
                { value: false, expected: false },
                { value: 'false', expected: false },
                { value: undefined, expected: false },
            ])('should return $expected for $value', ({ value, expected }) => {
                // @ts-ignore
                service.profileInfo = { seasonalFeaturesEnabled: value };
                expect(service.isSeasonalFeaturesEnabled()).toBe(expected);
            });
        });
    });
    it.each([
        { name: 'a configured local Home provider', localLLMDeploymentEnabled: false, courseHomeAiAvailable: true, courseHomeAiLocation: 'LOCAL', expected: false },
        { name: 'a configured cloud Home provider', localLLMDeploymentEnabled: false, courseHomeAiAvailable: true, courseHomeAiLocation: 'CLOUD', expected: false },
        { name: 'no Home provider', localLLMDeploymentEnabled: false, courseHomeAiAvailable: false, courseHomeAiLocation: undefined, expected: false },
        { name: 'the global flag and a cloud Home provider', localLLMDeploymentEnabled: true, courseHomeAiAvailable: true, courseHomeAiLocation: 'CLOUD', expected: true },
        { name: 'the global flag without a Home provider', localLLMDeploymentEnabled: true, courseHomeAiAvailable: false, courseHomeAiLocation: undefined, expected: true },
    ])('offers the shared local option only by the global flag with $name', async ({ localLLMDeploymentEnabled, courseHomeAiAvailable, courseHomeAiLocation, expected }) => {
        const loading = service.loadProfileInfo();
        httpMock.expectOne('management/info').flush({ ...expectedProfileInfo, activeModuleFeatures: [], localLLMDeploymentEnabled, courseHomeAiAvailable, courseHomeAiLocation });
        await loading;
        expect(service.isLLMDeploymentEnabled()).toBe(expected);
    });
    it('still opens the AI preferences page for a standalone Home provider', async () => {
        const loading = service.loadProfileInfo();
        httpMock
            .expectOne('management/info')
            .flush({ ...expectedProfileInfo, activeModuleFeatures: [], localLLMDeploymentEnabled: false, courseHomeAiAvailable: true, courseHomeAiLocation: 'LOCAL' });
        await loading;
        expect(TestBed.inject(DataGuard).canActivate()).toBe(true);
    });
});
