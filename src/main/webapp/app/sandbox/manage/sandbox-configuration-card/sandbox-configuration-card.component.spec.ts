import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpHeaders, provideHttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { SandboxFrameworkVersions } from 'app/openapi/model/sandbox-framework-versions';
import { SandboxPolicyFileProblemEnum } from 'app/openapi/model/sandbox-policy-file';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { SandboxCardStatus } from 'app/sandbox/shared/entities/sandbox-card-state.model';
import { AccountService } from 'app/core/auth/account.service';
import { SandboxPolicyEditorComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.component';
import { SandboxConfigurationCardComponent } from 'app/sandbox/manage/sandbox-configuration-card/sandbox-configuration-card.component';

const VERSIONS: SandboxFrameworkVersions = {
    selectableVersions: ['3.4.1', '3.3.0', '3.2.2'],
    templateVersions: { [ProjectType.PLAIN_GRADLE]: '3.2.2', [ProjectType.PLAIN_MAVEN]: '3.3.0', [ProjectType.MAVEN_MAVEN]: '3.4.1' },
};

/** The parts of Ares that both confirmations list, in this order. */
const POLICY_PART_KEYS = [
    'artemisApp.sandbox.policyParts.codeExecutionSandbox',
    'artemisApp.sandbox.policyParts.resourceAccessControl',
    'artemisApp.sandbox.policyParts.testBehaviourControl',
];

const inactiveConfig = (): SandboxConfiguration => ({ status: 'INACTIVE', frameworkVersion: '3.4.1' });
const configuredConfig = (version = '3.4.1'): SandboxConfiguration => ({ status: 'CONFIGURED', frameworkVersion: version });
const misconfiguredConfig = (problem: SandboxPolicyFileProblemEnum = 'MISSING'): SandboxConfiguration => ({
    status: 'MISCONFIGURED',
    frameworkVersion: '3.3.0',
    policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.ATest', 'de.x.BTest'], problem }],
});
const unsupportedConfig = (): SandboxConfiguration => ({
    status: 'UNSUPPORTED',
    unsupportedReasons: [
        { location: 'build.gradle', type: 'ARES_1' },
        { location: 'build.gradle', type: 'NO_ARES_VERSION_PINNED' },
    ],
});

type SandboxApiMock = {
    getFrameworkVersions: ReturnType<typeof vi.fn>;
    getConfiguration: ReturnType<typeof vi.fn>;
    activate: ReturnType<typeof vi.fn>;
    deactivate: ReturnType<typeof vi.fn>;
    updateFrameworkVersion: ReturnType<typeof vi.fn>;
    addMissingTestClasses: ReturnType<typeof vi.fn>;
    resumeProcessing: ReturnType<typeof vi.fn>;
};

const createApiMock = (): SandboxApiMock => ({
    getFrameworkVersions: vi.fn().mockReturnValue(of(VERSIONS)),
    getConfiguration: vi.fn().mockReturnValue(of(inactiveConfig())),
    activate: vi.fn(),
    deactivate: vi.fn(),
    updateFrameworkVersion: vi.fn(),
    addMissingTestClasses: vi.fn(),
    resumeProcessing: vi.fn(),
});

const javaExercise = (id?: number, projectType = ProjectType.PLAIN_GRADLE): ProgrammingExercise => {
    const exercise = new ProgrammingExercise(undefined, undefined);
    exercise.id = id;
    exercise.programmingLanguage = ProgrammingLanguage.JAVA;
    exercise.projectType = projectType;
    return exercise;
};

/** An exercise the card hides, because it cannot load a configuration for another language. */
const nonJavaExercise = (id: number): ProgrammingExercise => {
    const exercise = javaExercise(id);
    exercise.programmingLanguage = ProgrammingLanguage.C;
    return exercise;
};

/**
 * Logic-focused spec: the card's status machine and its server contract (getConfiguration, activate, deactivate, updateFrameworkVersion,
 * addMissingTestClasses), driven through a mocked generated {@link SandboxApi}. The template is overridden to empty so the transitions are asserted on the
 * card's own signals, independent of the design-system child components.
 */
describe('SandboxConfigurationCardComponent', () => {
    let fixture: ComponentFixture<SandboxConfigurationCardComponent>;
    let comp: SandboxConfigurationCardComponent;
    let api: SandboxApiMock;

    beforeEach(() => {
        api = createApiMock();
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), { provide: TranslateService, useClass: MockTranslateService }, { provide: SandboxApi, useValue: api }],
        });
        TestBed.overrideComponent(SandboxConfigurationCardComponent, { set: { template: '<div></div>' } });
        createComponent();
    });

    function createComponent(): void {
        fixture = TestBed.createComponent(SandboxConfigurationCardComponent);
        comp = fixture.componentInstance;
    }

    /** The confirmation service the card provides for its own dialog. */
    function confirmationService(): TumAetUiConfirmationService {
        return fixture.debugElement.injector.get(TumAetUiConfirmationService);
    }

    /** Captures the next confirmation request instead of opening the dialog. */
    function captureConfirmation(): () => TumAetUiConfirmationRequest {
        let request: TumAetUiConfirmationRequest | undefined;
        vi.spyOn(confirmationService(), 'confirm').mockImplementation((value) => (request = value));
        return () => {
            expect(request).toBeDefined();
            return request!;
        };
    }

    /** The error of a change that the server committed, but whose builds it could not start. */
    function processingFailed(): HttpErrorResponse {
        return new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } });
    }

    /** Activates and confirms the dialog. */
    function activateConfirmed(): void {
        const request = captureConfirmation();
        comp.onActivate();
        request().accept();
    }

    /** Deactivates and confirms the dialog. */
    function deactivateConfirmed(): void {
        const request = captureConfirmation();
        comp.onDeactivate();
        request().accept();
    }

    function initEdit(initial: SandboxConfiguration, language = ProgrammingLanguage.JAVA): void {
        api.getConfiguration.mockReturnValue(of(initial));
        const exercise = javaExercise(42);
        exercise.programmingLanguage = language;
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.detectChanges();
    }

    it('hides the card for the black-box project type, which runs its tests without Ares, and for other languages', () => {
        fixture.componentRef.setInput('programmingExercise', javaExercise(42, ProjectType.MAVEN_BLACKBOX));
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(false);

        const exercise = javaExercise(42);
        exercise.programmingLanguage = ProgrammingLanguage.C;
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(false);
        expect(api.getConfiguration).not.toHaveBeenCalled();
        expect(api.getFrameworkVersions).not.toHaveBeenCalled();

        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(true);
        expect(api.getConfiguration).toHaveBeenCalledExactlyOnceWith(42);
        expect(api.getFrameworkVersions).toHaveBeenCalledExactlyOnceWith(42);
    });

    it('reads nothing for an exercise that has not been saved yet', () => {
        fixture.componentRef.setInput('programmingExercise', javaExercise());
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(false);
        expect(api.getConfiguration).not.toHaveBeenCalled();
    });

    it('loads the persisted config from the server in edit mode', () => {
        initEdit(configuredConfig('3.3.0'));
        expect(api.getConfiguration).toHaveBeenCalledWith(42);
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.state().frameworkVersion).toBe('3.3.0');
    });

    it('activates with the pinned version while the versions are unknown', () => {
        api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
        // The versions are requested on construction, so re-create the component with the failing request.
        fixture.destroy();
        createComponent();
        initEdit({ status: 'INACTIVE', frameworkVersion: '2.0.0' });
        api.activate.mockReturnValue(of(configuredConfig('2.0.0')));

        activateConfirmed();

        expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '2.0.0' });
    });

    it('ignores choosing a version that is not selectable', () => {
        initEdit(configuredConfig('2.0.0'));
        comp.onFrameworkVersionChanged('2.0.0');
        expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
    });

    it('activates an exercise that pins a no longer selectable version with the template version', () => {
        initEdit({ status: 'INACTIVE', frameworkVersion: '2.0.0' });
        api.activate.mockReturnValue(of(configuredConfig('3.2.2')));
        activateConfirmed();
        expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '3.2.2' });
    });

    it('activates with the newest selectable version when the exercise and the template both pin unsupported versions', () => {
        api.getFrameworkVersions.mockReturnValue(of({ selectableVersions: ['3.4.1', '3.3.0'], templateVersions: { [ProjectType.PLAIN_GRADLE]: '2.0.0' } }));
        fixture.destroy();
        createComponent();
        initEdit({ status: 'INACTIVE', frameworkVersion: '1.9.0' });
        api.activate.mockReturnValue(of(configuredConfig('3.4.1')));

        activateConfirmed();

        expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '3.4.1' });
    });

    it('labels the newest version and marks a no longer supported version the exercise pins', () => {
        initEdit(configuredConfig('2.0.0'));
        expect(comp.frameworkVersions().map((option) => option.version)).toEqual(['3.4.1', '3.3.0', '3.2.2', '2.0.0']);
        expect(comp.frameworkVersions()[0].label).toBe('3.4.1 artemisApp.sandbox.latestSuffix');
        expect(comp.frameworkVersions()[1].label).toBe('3.3.0');
        expect(comp.frameworkVersions()[3].label).toBe('2.0.0 artemisApp.sandbox.noLongerSupportedSuffix');
    });

    it('translates the suffixes of the version labels again when the language changes', () => {
        initEdit(configuredConfig());
        const translateService = TestBed.inject(TranslateService) as unknown as MockTranslateService;
        const instant = vi.spyOn(translateService, 'instant').mockReturnValue('(neueste)');
        translateService.use('de');

        expect(comp.frameworkVersions()[0].label).toBe(`${comp.latestVersion()} (neueste)`);

        instant.mockReturnValue('(latest)');
        translateService.use('en');

        expect(comp.frameworkVersions()[0].label).toBe(`${comp.latestVersion()} (latest)`);
    });

    describe('versions that do not accept the policy (B10)', () => {
        const INCOMPATIBILITY = 'SecurityPolicy.yaml: regardingTheSupervisedCode.theFollowingTestBehaviorIsConfigured.regardingStrictTimeouts';
        const withCompatibilities = (): SandboxConfiguration => ({
            ...configuredConfig('3.4.1'),
            versionCompatibilities: [
                { version: '3.4.1', verdict: 'COMPATIBLE' },
                { version: '3.3.0', verdict: 'INCOMPATIBLE', incompatibilities: [INCOMPATIBILITY] },
                { version: '3.2.2', verdict: 'UNVERIFIED' },
            ],
        });

        it('marks incompatible and unverified versions in the dropdown', () => {
            initEdit(withCompatibilities());
            expect(comp.frameworkVersions().map((option) => option.label)).toEqual([
                '3.4.1 artemisApp.sandbox.latestSuffix',
                '3.3.0 artemisApp.sandbox.incompatibleSuffix',
                '3.2.2 artemisApp.sandbox.unverifiedSuffix',
            ]);
            expect(comp.incompatibleVersions().map((compatibility) => compatibility.version)).toEqual(['3.3.0']);
        });

        it('does not request a version that does not accept the policy, but still allows the others', () => {
            initEdit(withCompatibilities());
            api.updateFrameworkVersion.mockReturnValue(of(configuredConfig('3.2.2')));

            comp.onFrameworkVersionChanged('3.3.0');
            expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);

            comp.onFrameworkVersionChanged('3.2.2');
            expect(api.updateFrameworkVersion).toHaveBeenCalledWith(42, { frameworkVersion: '3.2.2' });
        });

        it('marks nothing when the server checked no policy file', () => {
            initEdit(configuredConfig('3.4.1'));
            expect(comp.frameworkVersions()[1].label).toBe('3.3.0');
            expect(comp.incompatibleVersions()).toEqual([]);
        });

        it('passes the parameters of a refused version to the translation of the error', () => {
            initEdit(configuredConfig('3.4.1'));
            const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant').mockReturnValue('Ares 3.3.0 does not accept it');
            const params = { version: '3.3.0', details: INCOMPATIBILITY };
            api.updateFrameworkVersion.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxVersionIncompatible', params } })));

            comp.onFrameworkVersionChanged('3.3.0');

            expect(instant).toHaveBeenCalledWith('error.sandboxVersionIncompatible', params);
            expect(comp.state().errorDetail).toBe('Ares 3.3.0 does not accept it');
        });
    });

    it('disables the version selector when no versions are known', () => {
        api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
        // The versions are requested on construction, so re-create the component with the failing request.
        fixture.destroy();
        createComponent();
        initEdit({ status: 'CONFIGURED' });
        expect(comp.isVersionSelectDisabled()).toBe(true);
    });

    it('edit mode activation goes GENERATING then CONFIGURED', () => {
        initEdit(inactiveConfig());
        const activate$ = new Subject<SandboxConfiguration>();
        api.activate.mockReturnValue(activate$.asObservable());
        activateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
        expect(comp.isBusy()).toBe(true);
        expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '3.4.1' });
        activate$.next(configuredConfig());
        activate$.complete();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('edit mode activation asks for confirmation with a success button, then activates with the version', () => {
        initEdit(inactiveConfig());
        api.activate.mockReturnValue(of(configuredConfig()));
        const request = captureConfirmation();

        comp.onActivate();
        expect(api.activate).not.toHaveBeenCalled();
        expect(comp.isToggleOn()).toBe(true);
        expect(request().key).toBe('sandboxActivateConfirmation');
        expect(request().header).toBe('artemisApp.sandbox.activateConfirmation.header');
        expect(request().message).toBe('artemisApp.sandbox.activateConfirmation.message');
        expect(request().acceptLabel).toBe('artemisApp.sandbox.activateConfirmation.confirm');
        expect(request().acceptSeverity).toBe('success');

        request().accept();
        expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.4.1' });
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('cancelling the activation confirmation sends no request and turns the switch back off', () => {
        initEdit(inactiveConfig());
        const request = captureConfirmation();

        comp.onActivate();
        expect(comp.isToggleOn()).toBe(true);
        request().reject!();

        expect(api.activate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        expect(comp.isToggleOn()).toBe(false);
    });

    it('closes an open activation confirmation and never activates the next exercise when the card is reused for another one', () => {
        initEdit(inactiveConfig());
        const request = captureConfirmation();
        const close = vi.spyOn(confirmationService(), 'close');
        comp.onActivate();

        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();

        expect(close).toHaveBeenCalledExactlyOnceWith('sandboxActivateConfirmation');
        expect(comp.isToggleOn()).toBe(false);
        request().accept();
        expect(api.activate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
    });

    it('closes an open activation confirmation and never activates when the card returns to the exercise through one it hides', () => {
        initEdit(inactiveConfig());
        comp.onActivate();
        const request = confirmationService().request('sandboxActivateConfirmation')!;
        expect(request).toBeDefined();

        fixture.componentRef.setInput('programmingExercise', nonJavaExercise(43));
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(false);
        expect(confirmationService().request('sandboxActivateConfirmation')).toBeUndefined();

        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();

        expect(confirmationService().request('sandboxActivateConfirmation')).toBeUndefined();
        expect(api.getConfiguration).toHaveBeenCalledTimes(2);
        expect(api.getConfiguration).toHaveBeenLastCalledWith(42);
        expect(comp.isToggleOn()).toBe(false);
        request.accept();
        expect(api.activate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
    });

    it('closes an open deactivation confirmation and never deactivates when the card returns to the exercise through one it hides', () => {
        initEdit(configuredConfig());
        comp.onDeactivate();
        const request = confirmationService().request('sandboxDeactivateConfirmation')!;
        expect(request).toBeDefined();

        fixture.componentRef.setInput('programmingExercise', nonJavaExercise(43));
        fixture.detectChanges();
        expect(comp.isAvailable()).toBe(false);
        expect(confirmationService().request('sandboxDeactivateConfirmation')).toBeUndefined();

        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();

        expect(confirmationService().request('sandboxDeactivateConfirmation')).toBeUndefined();
        expect(api.getConfiguration).toHaveBeenCalledTimes(2);
        expect(api.getConfiguration).toHaveBeenLastCalledWith(42);
        expect(comp.isToggleOn()).toBe(true);
        request.accept();
        expect(api.deactivate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('reloads an exercise on return when a change of it settled while the card was hidden for another exercise', () => {
        initEdit(configuredConfig());
        const deactivation$ = new Subject<SandboxConfiguration>();
        api.deactivate.mockReturnValue(deactivation$);
        deactivateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.DELETING);

        fixture.componentRef.setInput('programmingExercise', nonJavaExercise(43));
        fixture.detectChanges();
        deactivation$.next(inactiveConfig());
        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();

        expect(api.getConfiguration).toHaveBeenLastCalledWith(42);
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
    });

    it('edit mode deactivation asks for confirmation, then goes DELETING then INACTIVE', () => {
        initEdit(configuredConfig());
        const deactivate$ = new Subject<SandboxConfiguration>();
        api.deactivate.mockReturnValue(deactivate$.asObservable());
        const request = captureConfirmation();

        comp.onDeactivate();
        expect(api.deactivate).not.toHaveBeenCalled();
        expect(comp.isToggleOn()).toBe(false);

        request().accept();
        expect(comp.status()).toBe(SandboxCardStatus.DELETING);
        expect(api.deactivate).toHaveBeenCalledOnce();
        expect(api.deactivate).toHaveBeenCalledWith(42);
        deactivate$.next(inactiveConfig());
        deactivate$.complete();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
    });

    it('keeps the confirmation message to the lead, even when the tests use other parts of Ares (B4)', () => {
        initEdit({
            ...configuredConfig(),
            aresApiUses: [{ location: 'test/test/ClassTest.java', api: 'structural.ClassTestProvider' }],
        });
        const request = captureConfirmation();

        comp.onDeactivate();

        expect(request().message).toBe('artemisApp.sandbox.deactivateConfirmation.message');
    });

    it('cancelling the deactivation confirmation sends no request and turns the switch back on', () => {
        initEdit(configuredConfig());
        const request = captureConfirmation();

        comp.onDeactivate();
        expect(comp.isToggleOn()).toBe(false);
        request().reject!();

        expect(api.deactivate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.isToggleOn()).toBe(true);
    });

    it('drops to ERROR on activation failure, then retry re-runs it to CONFIGURED', () => {
        initEdit(inactiveConfig());
        api.activate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        activateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        api.activate.mockReturnValueOnce(of(configuredConfig()));
        comp.onRetry();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(api.activate).toHaveBeenCalledTimes(2);
    });

    it('disables the version selector in ERROR so the shown version cannot diverge from the retried operation', () => {
        initEdit(configuredConfig());
        expect(comp.isVersionSelectDisabled()).toBe(false);
        api.updateFrameworkVersion.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        comp.onFrameworkVersionChanged('3.3.0');
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.isVersionSelectDisabled()).toBe(true);
    });

    it('retry re-runs the operation that actually failed (deactivation, not activation)', () => {
        initEdit(configuredConfig());
        api.deactivate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        deactivateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        api.deactivate.mockReturnValueOnce(of(inactiveConfig()));
        comp.onRetry();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        expect(api.deactivate).toHaveBeenCalledTimes(2);
        expect(api.activate).not.toHaveBeenCalled();
    });

    it.each([
        ['no answer', new HttpErrorResponse({ status: 0 })],
        ['a gateway failure', new HttpErrorResponse({ status: 502, error: 'Bad Gateway' })],
        ['a push whose acknowledgment may be lost', new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPushFailed' } })],
    ])('does not send a change again after %s, but reads the repository, so another change needs a new confirmation', (_, error) => {
        initEdit(configuredConfig());
        api.deactivate.mockReturnValueOnce(throwError(() => error));
        deactivateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.state().errorDetail).toContain('artemisApp.sandbox.outcomeUnknown');

        // Another editor switched the sandbox on again meanwhile, which a repeated deactivation would undo.
        api.getConfiguration.mockReturnValue(of(configuredConfig('3.3.0')));
        comp.onRetry();

        expect(api.deactivate).toHaveBeenCalledOnce();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.state().frameworkVersion).toBe('3.3.0');
        expect(comp.hasFailedOperation()).toBe(false);
        // Deactivating again asks again.
        const confirm = vi.spyOn(confirmationService(), 'confirm');
        confirm.mockClear();
        comp.onDeactivate();
        expect(confirm).toHaveBeenCalledOnce();
        expect(api.deactivate).toHaveBeenCalledOnce();
    });

    it('drops the failed operation of the previous exercise and loads the new one when the card is reused for another exercise', () => {
        initEdit(configuredConfig());
        api.deactivate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        deactivateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);

        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();

        expect(api.getConfiguration).toHaveBeenLastCalledWith(43);
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        comp.onRetry();
        expect(api.deactivate).toHaveBeenCalledOnce();
        expect(api.deactivate).toHaveBeenCalledWith(42);
    });

    it('closes an open deactivation confirmation and never deactivates the previous exercise when the card is reused for another one', () => {
        initEdit(configuredConfig());
        const request = captureConfirmation();
        const close = vi.spyOn(confirmationService(), 'close');
        comp.onDeactivate();

        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();

        expect(close).toHaveBeenCalledOnce();
        expect(comp.isToggleOn()).toBe(true);
        request().accept();
        expect(api.deactivate).not.toHaveBeenCalled();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('ignores a late result of an earlier visit after returning to the same exercise', () => {
        initEdit(configuredConfig());
        const lateDeactivation = new Subject<SandboxConfiguration>();
        api.deactivate.mockReturnValueOnce(lateDeactivation);
        deactivateConfirmed();

        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);

        lateDeactivation.next(inactiveConfig());

        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('never lets a late load overwrite a newer one', () => {
        const firstLoad = new Subject<SandboxConfiguration>();
        api.getConfiguration.mockReturnValueOnce(firstLoad);
        const exercise = javaExercise(42);
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.detectChanges();

        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);

        firstLoad.next(configuredConfig());

        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
    });

    it('ignores a late result of an operation on the previous exercise', () => {
        initEdit(configuredConfig());
        const result = new Subject<SandboxConfiguration>();
        api.deactivate.mockReturnValueOnce(result);
        deactivateConfirmed();

        api.getConfiguration.mockReturnValue(of(configuredConfig('3.3.0')));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();
        result.next(inactiveConfig());

        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.state().frameworkVersion).toBe('3.3.0');
    });

    it('re-syncs when the framework version changes on an active exercise', () => {
        initEdit(configuredConfig('3.4.1'));
        const update$ = new Subject<SandboxConfiguration>();
        api.updateFrameworkVersion.mockReturnValue(update$.asObservable());
        comp.onFrameworkVersionChanged('3.3.0');
        expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
        expect(api.updateFrameworkVersion).toHaveBeenCalledWith(42, { frameworkVersion: '3.3.0' });
        update$.next(configuredConfig('3.3.0'));
        update$.complete();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.state().frameworkVersion).toBe('3.3.0');
    });

    it('locks the version selector of an inactive exercise, whose version can only change while active, and shows the version the repository pins', () => {
        initEdit(inactiveConfig());
        expect(comp.isVersionSelectDisabled()).toBe(true);

        comp.onFrameworkVersionChanged('3.3.0');

        expect(comp.state().frameworkVersion).toBe('3.4.1');
        expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
    });

    it('on ERROR keeps the toggle off after a failed activation', () => {
        initEdit(inactiveConfig());
        api.activate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        activateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.isToggleOn()).toBe(false);
    });

    it('on ERROR keeps the toggle on after a failed deactivation', () => {
        initEdit(configuredConfig());
        api.deactivate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
        deactivateConfirmed();
        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.isToggleOn()).toBe(true);
    });

    it('moves the switch off when a deactivation was committed and only its builds did not start, and keeps Retry', () => {
        initEdit(configuredConfig());
        api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        deactivateConfirmed();

        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.isToggleOn()).toBe(false);
        expect(comp.hasFailedOperation()).toBe(true);
    });

    it('moves the switch on when an activation was committed and only its builds did not start, and no longer offers another version to activate', () => {
        initEdit(inactiveConfig());
        api.activate.mockReturnValueOnce(throwError(() => processingFailed()));
        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        activateConfirmed();

        expect(comp.status()).toBe(SandboxCardStatus.ERROR);
        expect(comp.isToggleOn()).toBe(true);
        expect(comp.isVersionSelectDisabled()).toBe(true);
        expect(comp.hasFailedOperation()).toBe(true);
    });

    it('surfaces a load error instead of a misleading INACTIVE, and recovers on retry', () => {
        api.getConfiguration.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        expect(comp.loadFailed()).toBe(true);

        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        comp.retryLoadConfiguration();
        expect(comp.loadFailed()).toBe(false);
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    describe('when the edit form shows it again after the simple mode hid it', () => {
        function hideAndShow(): void {
            fixture.componentRef.setInput('visible', false);
            fixture.detectChanges();
            fixture.componentRef.setInput('visible', true);
            fixture.detectChanges();
        }

        it('loads the configuration again, as a new card would, and shows a load error if that fails', () => {
            initEdit(configuredConfig());
            api.getConfiguration.mockReturnValue(of(misconfiguredConfig()));

            hideAndShow();

            expect(api.getConfiguration).toHaveBeenCalledTimes(2);
            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);

            api.getConfiguration.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
            hideAndShow();

            expect(comp.loadFailed()).toBe(true);
        });

        it('loads nothing while it stays visible or hidden', () => {
            initEdit(configuredConfig());
            fixture.componentRef.setInput('visible', true);
            fixture.detectChanges();
            fixture.componentRef.setInput('visible', false);
            fixture.detectChanges();

            expect(api.getConfiguration).toHaveBeenCalledOnce();
            expect(api.getFrameworkVersions).toHaveBeenCalledOnce();
        });

        it('loads a card that starts hidden, and loads it again when it is shown', () => {
            api.getConfiguration.mockReturnValue(of(configuredConfig()));
            fixture.componentRef.setInput('visible', false);
            fixture.componentRef.setInput('programmingExercise', javaExercise(42));
            fixture.detectChanges();
            expect(api.getConfiguration).toHaveBeenCalledOnce();

            fixture.componentRef.setInput('visible', true);
            fixture.detectChanges();

            expect(api.getConfiguration).toHaveBeenCalledTimes(2);
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });

        it('keeps a change that is still running, which settles the card when it completes', () => {
            initEdit(inactiveConfig());
            const activate$ = new Subject<SandboxConfiguration>();
            api.activate.mockReturnValue(activate$.asObservable());
            activateConfirmed();

            hideAndShow();

            expect(api.getConfiguration).toHaveBeenCalledOnce();
            expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
            activate$.next(configuredConfig());
            activate$.complete();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });

        it('keeps the failure and Retry of a committed change whose builds did not start, and shows the switch as the repository has it', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();

            hideAndShow();

            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.hasFailedOperation()).toBe(true);
            expect(comp.isToggleOn()).toBe(false);

            api.resumeProcessing.mockReturnValue(of(inactiveConfig()));
            comp.onRetry();

            // The saved deactivation is not sent again; only its builds are started.
            expect(api.deactivate).toHaveBeenCalledOnce();
            expect(api.resumeProcessing).toHaveBeenCalledExactlyOnceWith(42);
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
            expect(comp.hasFailedOperation()).toBe(false);
        });

        it.each([
            ['refuses it', new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })],
            ['does not answer', new HttpErrorResponse({ status: 0 })],
        ])('keeps resuming the builds of a saved change when the server %s for a later change, also when the card is shown again', (_, laterFailure) => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();
            expect(comp.isToggleOn()).toBe(false);

            // The instructor activates again before resuming the builds; the request fails before anything is committed.
            api.activate.mockReturnValueOnce(throwError(() => laterFailure));
            activateConfirmed();
            hideAndShow();

            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.hasFailedOperation()).toBe(true);
            api.resumeProcessing.mockReturnValue(of(inactiveConfig()));
            comp.onRetry();

            // Retry starts the builds of the saved deactivation exactly once and sends neither change again.
            expect(api.resumeProcessing).toHaveBeenCalledExactlyOnceWith(42);
            expect(api.activate).toHaveBeenCalledOnce();
            expect(api.deactivate).toHaveBeenCalledOnce();
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
            expect(comp.hasFailedOperation()).toBe(false);

            // Once the builds started, a later refused change is retried as itself again.
            api.activate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
            activateConfirmed();
            api.activate.mockReturnValueOnce(of(configuredConfig()));
            comp.onRetry();
            expect(api.activate).toHaveBeenCalledTimes(3);
            expect(api.resumeProcessing).toHaveBeenCalledOnce();
        });

        it('ends the wait for the builds of a saved change when a later change succeeds, which builds the head', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();
            api.activate.mockReturnValueOnce(of(configuredConfig()));
            activateConfirmed();

            // A refused change after that is retried as itself.
            api.deactivate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
            deactivateConfirmed();
            api.deactivate.mockReturnValueOnce(of(inactiveConfig()));
            comp.onRetry();

            expect(api.deactivate).toHaveBeenCalledTimes(3);
            expect(api.resumeProcessing).not.toHaveBeenCalled();
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        });

        it('keeps resuming the builds of a saved change after a resume was refused, also when the card is shown again', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();
            // Another change of the exercise is running, so the resume is refused; the builds of the saved deactivation are still outstanding.
            api.resumeProcessing.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
            comp.onRetry();

            hideAndShow();

            expect(comp.hasFailedOperation()).toBe(true);
            api.resumeProcessing.mockReturnValue(of(inactiveConfig()));
            comp.onRetry();
            expect(api.deactivate).toHaveBeenCalledOnce();
            expect(api.resumeProcessing).toHaveBeenCalledTimes(2);
            expect(comp.hasFailedOperation()).toBe(false);
        });

        it('does not undo the activation of another editor when it retries a saved deactivation whose builds did not start', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();
            // Another editor activates the sandbox again before Retry; resuming the processing changes nothing in the repository and answers with it.
            api.resumeProcessing.mockReturnValue(of(configuredConfig()));

            comp.onRetry();

            expect(api.deactivate).toHaveBeenCalledOnce();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.isToggleOn()).toBe(true);
        });

        it('retries a change that failed before it was saved by sending it again', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => new Error('SYNC_FAILED')));
            deactivateConfirmed();

            api.deactivate.mockReturnValue(of(inactiveConfig()));
            comp.onRetry();

            expect(api.deactivate).toHaveBeenCalledTimes(2);
            expect(api.resumeProcessing).not.toHaveBeenCalled();
        });

        it('keeps a newer load when the read after a failure arrives after it', () => {
            initEdit(configuredConfig());
            const afterFailure$ = new Subject<SandboxConfiguration>();
            api.deactivate.mockReturnValueOnce(throwError(() => processingFailed()));
            api.getConfiguration.mockReturnValueOnce(afterFailure$.asObservable());
            deactivateConfirmed();
            // The instructor fixed the repository through Git, and the card loads it again before the read after the failure answers.
            api.getConfiguration.mockReturnValue(of(misconfiguredConfig()));
            hideAndShow();
            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);

            afterFailure$.next(inactiveConfig());

            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);
            expect(comp.hasFailedOperation()).toBe(true);
        });

        it('ignores a load error once a change started while it loaded, and shows the result of the change', () => {
            initEdit(configuredConfig());
            const load$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValue(load$.asObservable());
            hideAndShow();
            api.deactivate.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();

            load$.error(new Error('LOAD_FAILED'));

            expect(comp.loading()).toBe(false);
            expect(comp.loadFailed()).toBe(false);
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        });

        it('shows the repository as it is after a failed change was fixed through Git', () => {
            initEdit(misconfiguredConfig());
            api.deactivate.mockReturnValueOnce(throwError(() => new Error('DEACTIVATE_FAILED')));
            deactivateConfirmed();
            expect(comp.hasFailedOperation()).toBe(true);
            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);

            api.getConfiguration.mockReturnValue(of(configuredConfig()));
            hideAndShow();

            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.hasFailedOperation()).toBe(false);
            expect(comp.isMisconfigured()).toBe(false);
            expect(comp.isToggleDisabled()).toBe(false);
            expect(comp.isVersionSelectDisabled()).toBe(false);
        });

        it('keeps the version of a newer load when the version read after the failure arrives later', () => {
            initEdit(misconfiguredConfig());
            const pinnedVersionRead$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValueOnce(pinnedVersionRead$.asObservable());
            api.deactivate.mockReturnValueOnce(throwError(() => new Error('DEACTIVATE_FAILED')));
            deactivateConfirmed();

            api.getConfiguration.mockReturnValue(of(configuredConfig('3.5.0')));
            hideAndShow();
            expect(comp.state().frameworkVersion).toBe('3.5.0');

            pinnedVersionRead$.next(configuredConfig('3.4.1'));
            pinnedVersionRead$.complete();

            expect(comp.state().frameworkVersion).toBe('3.5.0');
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });

        it('still discards a load that started before a change failed', () => {
            initEdit(configuredConfig());
            const deactivate$ = new Subject<SandboxConfiguration>();
            api.deactivate.mockReturnValueOnce(deactivate$.asObservable());
            deactivateConfirmed();
            const lateLoad$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValueOnce(lateLoad$.asObservable());
            comp.retryLoadConfiguration();

            deactivate$.error(new Error('DEACTIVATE_FAILED'));
            lateLoad$.next(inactiveConfig());

            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.hasFailedOperation()).toBe(true);
        });

        it('loads the versions again only if loading them failed', () => {
            api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
            initEdit(configuredConfig());
            expect(comp.versionsLoadFailed()).toBe(true);
            api.getFrameworkVersions.mockReturnValue(of(VERSIONS));

            hideAndShow();

            expect(api.getFrameworkVersions).toHaveBeenCalledTimes(2);
            expect(comp.versionsLoadFailed()).toBe(false);
            expect(comp.selectableVersions()).toEqual(VERSIONS.selectableVersions);

            hideAndShow();

            expect(api.getFrameworkVersions).toHaveBeenCalledTimes(2);
        });

        it('reads nothing for a card that is not available', () => {
            fixture.componentRef.setInput('programmingExercise', javaExercise(42, ProjectType.MAVEN_BLACKBOX));
            fixture.detectChanges();

            hideAndShow();

            expect(api.getConfiguration).not.toHaveBeenCalled();
            expect(api.getFrameworkVersions).not.toHaveBeenCalled();
        });
    });

    it('blocks the toggle and version selector while the edit-mode config is loading', () => {
        const load$ = new Subject<SandboxConfiguration>();
        api.getConfiguration.mockReturnValue(load$.asObservable());
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        expect(comp.isBusy()).toBe(true);
        expect(comp.isVersionSelectDisabled()).toBe(true);

        load$.next(configuredConfig());
        load$.complete();
        expect(comp.isBusy()).toBe(false);
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('ignores a late config load while an operation is in flight so it cannot overwrite the result', () => {
        const load$ = new Subject<SandboxConfiguration>();
        api.getConfiguration.mockReturnValue(load$.asObservable());
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();

        const activate$ = new Subject<SandboxConfiguration>();
        api.activate.mockReturnValue(activate$.asObservable());
        activateConfirmed();

        load$.next(inactiveConfig());
        load$.complete();
        expect(comp.status()).toBe(SandboxCardStatus.GENERATING);

        activate$.next(configuredConfig());
        activate$.complete();
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    describe('notes of a newer Ares version', () => {
        const NOTE = 'Ares 3.4.1 permits only java.lang implicitly.';
        const withNotes = (config: SandboxConfiguration): SandboxConfiguration => ({ ...config, upgradeNotes: { '3.4.1': [NOTE] } });

        it('asks before an active exercise moves to a version with notes and shows them', () => {
            initEdit(withNotes(configuredConfig('3.3.0')));
            api.updateFrameworkVersion.mockReturnValue(of(configuredConfig('3.4.1')));
            const request = captureConfirmation();

            comp.onFrameworkVersionChanged('3.4.1');

            expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
            expect(request().key).toBe('sandboxUpgradeConfirmation');
            expect(request().header).toBe('artemisApp.sandbox.upgradeConfirmation.header');
            expect(request().acceptSeverity).toBe('warn');
            expect(comp.selectedVersion()).toBe('3.4.1');
            expect(comp['pendingUpgradeNotes']()).toEqual([NOTE]);

            request().accept();
            expect(api.updateFrameworkVersion).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.4.1' });
            expect(comp.state().frameworkVersion).toBe('3.4.1');
        });

        it('keeps the pinned version when the move is cancelled', () => {
            initEdit(withNotes(configuredConfig('3.3.0')));
            const request = captureConfirmation();

            comp.onFrameworkVersionChanged('3.4.1');
            request().reject!();

            expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
            expect(comp.selectedVersion()).toBe('3.3.0');
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });

        it('moves to a version without notes right away', () => {
            initEdit(withNotes(configuredConfig('3.4.1')));
            const confirm = vi.spyOn(confirmationService(), 'confirm');
            api.updateFrameworkVersion.mockReturnValue(of(configuredConfig('3.2.2')));

            comp.onFrameworkVersionChanged('3.2.2');

            expect(confirm).not.toHaveBeenCalled();
            expect(api.updateFrameworkVersion).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.2.2' });
        });

        it('asks before a repair with a newer version', () => {
            initEdit(withNotes(misconfiguredConfig('UNPARSEABLE')));
            api.activate.mockReturnValue(of(configuredConfig('3.4.1')));
            const request = captureConfirmation();

            comp.onFrameworkVersionChanged('3.4.1');
            expect(api.activate).not.toHaveBeenCalled();

            request().accept();
            expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.4.1' });
        });

        it('repairs with the version the confirmation named, also if the card read another state while it was open', () => {
            initEdit({ ...misconfiguredConfig('MISSING'), upgradeNotes: { '3.3.0': [NOTE] } });
            api.activate.mockReturnValue(of(configuredConfig('3.3.0')));
            const request = captureConfirmation();

            comp.onRepair();
            expect(request().key).toBe('sandboxUpgradeConfirmation');
            // A late read of the repository pins another version now.
            comp.state.set({ ...comp.state(), frameworkVersion: '3.2.2' });
            request().accept();

            expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.3.0' });
        });

        it('shows the notes of the version an activation pins in the activation confirmation, without asking twice', () => {
            initEdit({ ...inactiveConfig(), upgradeNotes: { '3.4.1': [NOTE] } });
            api.activate.mockReturnValue(of(configuredConfig('3.4.1')));
            const confirm = vi.spyOn(confirmationService(), 'confirm');

            comp.onActivate();

            expect(confirm).toHaveBeenCalledOnce();
            expect(confirm.mock.calls[0][0].key).toBe('sandboxActivateConfirmation');
            expect(comp['pendingUpgradeNotes']()).toEqual([NOTE]);
        });
    });

    describe('MISCONFIGURED in edit mode', () => {
        it('repairs by activating with the current version, without asking for confirmation', () => {
            initEdit(misconfiguredConfig());
            const confirm = vi.spyOn(confirmationService(), 'confirm');
            api.activate.mockReturnValue(of(configuredConfig('3.3.0')));
            expect(comp.showToggle()).toBe(false);
            expect(comp.isBusy()).toBe(false);

            comp.onRepair();

            expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.3.0' });
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(confirm).not.toHaveBeenCalled();
        });

        it('deactivates only after confirmation', () => {
            initEdit(misconfiguredConfig());
            api.deactivate.mockReturnValue(of(inactiveConfig()));
            const request = captureConfirmation();

            comp.onDeactivate();
            expect(api.deactivate).not.toHaveBeenCalled();
            request().accept();

            expect(api.deactivate).toHaveBeenCalledExactlyOnceWith(42);
        });

        it('explains which policy file breaks which tests and whether it can be repaired', () => {
            initEdit(misconfiguredConfig('UNPARSEABLE'));
            expect(comp.problemMessages()).toEqual([
                { key: 'artemisApp.sandbox.misconfigured.UNPARSEABLE', params: { path: 'SecurityPolicy.yaml', classes: 'de.x.ATest, de.x.BTest' } },
            ]);
            expect(comp.hasUnrepairableProblem()).toBe(true);
        });

        it('treats a missing policy file as repairable', () => {
            initEdit(misconfiguredConfig('MISSING'));
            expect(comp.hasUnrepairableProblem()).toBe(false);
        });

        it('repairs with a newly chosen version, because that version may accept a policy the pinned one refuses', () => {
            initEdit(misconfiguredConfig('UNPARSEABLE'));
            const activate$ = new Subject<SandboxConfiguration>();
            api.activate.mockReturnValue(activate$.asObservable());

            comp.onFrameworkVersionChanged('3.4.1');

            expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.4.1' });
            expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
            activate$.next(configuredConfig('3.4.1'));
            activate$.complete();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.state().frameworkVersion).toBe('3.4.1');
        });

        it('keeps the pinned version when the chosen one cannot repair the policy either', () => {
            initEdit(misconfiguredConfig('UNPARSEABLE'));
            api.activate.mockReturnValue(throwError(() => new Error('STILL_INVALID')));

            comp.onFrameworkVersionChanged('3.4.1');

            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);
            expect(comp.state().frameworkVersion).toBe('3.3.0');
            expect(comp.state().errorDetail).toBe('STILL_INVALID');
        });

        it('stays MISCONFIGURED after a failed repair, so Deactivate remains available', () => {
            initEdit(misconfiguredConfig('MISSING'));
            api.activate.mockReturnValue(throwError(() => new Error('REPAIR_FAILED')));

            comp.onRepair();

            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);
            expect(comp.state().errorDetail).toBe('REPAIR_FAILED');
            expect(comp.isBusy()).toBe(false);
        });

        it('stays MISCONFIGURED after a failed deactivation', () => {
            initEdit(misconfiguredConfig('UNPARSEABLE'));
            api.deactivate.mockReturnValue(throwError(() => new Error('DEACTIVATE_FAILED')));
            const request = captureConfirmation();

            comp.onDeactivate();
            request().accept();

            expect(comp.status()).toBe(SandboxCardStatus.MISCONFIGURED);
            expect(comp.state().errorDetail).toBe('DEACTIVATE_FAILED');
        });

        it('clears the error of a failed repair when the next attempt succeeds', () => {
            initEdit(misconfiguredConfig('MISSING'));
            api.activate.mockReturnValueOnce(throwError(() => new Error('REPAIR_FAILED')));
            comp.onRepair();
            api.activate.mockReturnValueOnce(of(configuredConfig('3.3.0')));

            comp.onRepair();

            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.state().errorDetail).toBeUndefined();
        });

        describe('error detail of a refused request', () => {
            const refusal = (message: unknown) =>
                new HttpErrorResponse({ status: 400, error: { message }, headers: new HttpHeaders({ 'X-artemisApp-message': 'English text of the server' }) });

            it('shows the translation the server names', () => {
                initEdit(misconfiguredConfig('MISSING'));
                vi.spyOn(TestBed.inject(TranslateService), 'instant').mockReturnValue('Übersetzter Text');
                api.activate.mockReturnValue(throwError(() => refusal('error.sandboxPolicyNotRepairable')));

                comp.onRepair();

                expect(comp.state().errorDetail).toBe('Übersetzter Text');
            });

            it('falls back to the English text if the translation is missing', () => {
                initEdit(misconfiguredConfig('MISSING'));
                vi.spyOn(TestBed.inject(TranslateService), 'instant').mockReturnValue('translation-not-found[error.unknown]');
                api.activate.mockReturnValue(throwError(() => refusal('error.unknown')));

                comp.onRepair();

                expect(comp.state().errorDetail).toBe('English text of the server');
            });

            it('falls back to the English text if the server names no translation', () => {
                initEdit(misconfiguredConfig('MISSING'));
                api.activate.mockReturnValue(throwError(() => refusal(undefined)));

                comp.onRepair();

                expect(comp.state().errorDetail).toBe('English text of the server');
            });
        });
    });

    it('lists the test classes missing in an active policy and the policy files that could not be checked', () => {
        initEdit({
            status: 'CONFIGURED',
            frameworkVersion: '3.4.1',
            disabledTestClasses: ['de.x.OffTest'],
            policyFiles: [
                { policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A'], missingTestClasses: ['de.x.New'] },
                { policyPath: 'Other.yaml', referencedBy: ['de.x.B'], problem: 'TEST_CLASS_LIST_NOT_FOUND' },
            ],
        });
        expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(comp.missingTestClasses()).toEqual(['de.x.New']);
        expect(comp.uncheckedPolicyFiles()).toEqual(['Other.yaml']);
        expect(comp.problemMessages()).toEqual([]);
    });

    describe('adding the discovered test classes (B5)', () => {
        const withMissingClass = (): SandboxConfiguration => ({
            ...configuredConfig(),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        });

        it('commits the missing test classes through the server and settles on the returned config', () => {
            initEdit(withMissingClass());
            const add$ = new Subject<SandboxConfiguration>();
            api.addMissingTestClasses.mockReturnValue(add$.asObservable());
            const confirm = vi.spyOn(confirmationService(), 'confirm');

            comp.onAddMissingTestClasses();

            expect(confirm).not.toHaveBeenCalled();
            expect(api.addMissingTestClasses).toHaveBeenCalledWith(42);
            expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
            add$.next({ ...configuredConfig(), policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'] }] });
            add$.complete();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.missingTestClasses()).toEqual([]);
        });

        it('drops to ERROR if the server refuses, and retry runs the same operation again', () => {
            initEdit(withMissingClass());
            api.addMissingTestClasses.mockReturnValueOnce(throwError(() => new Error('PUSH_FAILED')));

            comp.onAddMissingTestClasses();
            expect(comp.status()).toBe(SandboxCardStatus.ERROR);

            api.addMissingTestClasses.mockReturnValueOnce(of(configuredConfig()));
            comp.onRetry();
            expect(api.addMissingTestClasses).toHaveBeenCalledTimes(2);
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });
    });

    describe('defaults and fallbacks', () => {
        it('activates with the first template version without a project type, and with the newest version without template versions', () => {
            const exercise = javaExercise(42);
            exercise.projectType = undefined;
            api.getConfiguration.mockReturnValue(of({ status: 'INACTIVE' }));
            api.activate.mockReturnValue(of(configuredConfig('3.2.2')));
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.detectChanges();
            activateConfirmed();
            expect(api.activate).toHaveBeenLastCalledWith(42, { frameworkVersion: '3.2.2' });

            api.getFrameworkVersions.mockReturnValue(of({ selectableVersions: ['3.4.1'] }));
            fixture.destroy();
            createComponent();
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.detectChanges();
            activateConfirmed();
            expect(api.activate).toHaveBeenLastCalledWith(42, { frameworkVersion: '3.4.1' });
        });

        it('activates nothing in edit mode while neither the exercise nor the server names a version', () => {
            api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('VERSIONS_FAILED')));
            fixture.destroy();
            createComponent();
            initEdit({ status: 'INACTIVE' });
            const confirm = vi.spyOn(confirmationService(), 'confirm');

            comp.onActivate();

            expect(confirm).not.toHaveBeenCalled();
            expect(api.activate).not.toHaveBeenCalled();
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        });

        it('treats a policy file without a problem as repairable', () => {
            initEdit({ status: 'CONFIGURED', frameworkVersion: '3.4.1', policyFiles: [{ policyPath: 'SecurityPolicy.yaml' }] });

            expect(comp.hasUnrepairableProblem()).toBe(false);
        });

        it('keeps the switch on while an activation is in flight', () => {
            initEdit(inactiveConfig());
            api.activate.mockReturnValue(new Subject<SandboxConfiguration>());

            activateConfirmed();

            expect(comp.status()).toBe(SandboxCardStatus.GENERATING);
            expect(comp.isToggleOn()).toBe(true);
        });

        it('ignores a version picked in ERROR after a failed deactivation, so Retry runs exactly what failed', () => {
            initEdit(configuredConfig());
            api.deactivate.mockReturnValue(throwError(() => new Error('DEACTIVATION_FAILED')));
            deactivateConfirmed();
            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.isVersionSelectDisabled()).toBe(true);

            comp.onFrameworkVersionChanged('3.3.0');

            expect(comp.state().frameworkVersion).toBe('3.4.1');
            expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
            expect(api.activate).not.toHaveBeenCalled();
        });

        it('activates with another version after the activation with the pinned one failed, and pins it only through that activation', () => {
            initEdit(inactiveConfig());
            api.activate.mockReturnValueOnce(throwError(() => new Error('ACTIVATION_FAILED'))).mockReturnValueOnce(of(configuredConfig('3.3.0')));
            activateConfirmed();
            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.isVersionSelectDisabled()).toBe(false);

            // The sandbox is still off, so picking a version activates it only after the same confirmation as the switch.
            const request = captureConfirmation();
            comp.onFrameworkVersionChanged('3.3.0');

            expect(api.activate).toHaveBeenCalledOnce();
            expect(comp.isToggleOn()).toBe(true);
            expect(comp.selectedVersion()).toBe('3.3.0');

            request().accept();

            expect(api.activate).toHaveBeenLastCalledWith(42, { frameworkVersion: '3.3.0' });
            expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.state().frameworkVersion).toBe('3.3.0');
            expect(comp.isVersionSelectDisabled()).toBe(false);
        });

        it('keeps the sandbox off and the version when the activation with another version is cancelled after a failed activation', () => {
            initEdit(inactiveConfig());
            api.activate.mockReturnValueOnce(throwError(() => new Error('ACTIVATION_FAILED')));
            activateConfirmed();
            const versionBefore = comp.selectedVersion();
            const request = captureConfirmation();

            comp.onFrameworkVersionChanged('3.3.0');
            request().reject?.();

            expect(api.activate).toHaveBeenCalledOnce();
            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.isToggleOn()).toBe(false);
            expect(comp.selectedVersion()).toBe(versionBefore);
        });

        it('repairs with a version that accepts the policy files when the pinned and the template version refuse them', () => {
            const incompatible = (version: string) => ({ version, verdict: 'INCOMPATIBLE' as const, incompatibilities: ['regardingTheSupervisedCode.unknown'] });
            initEdit({ ...misconfiguredConfig(), frameworkVersion: '3.4.1', versionCompatibilities: [incompatible('3.4.1'), incompatible('3.2.2')] });
            api.activate.mockReturnValue(of(configuredConfig('3.3.0')));

            comp.onRepair();

            expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '3.3.0' });
        });

        it('does not repair with a pinned version that refuses the policy files while the versions are unknown', () => {
            api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
            fixture.destroy();
            createComponent();
            initEdit({ ...misconfiguredConfig(), versionCompatibilities: [{ version: '3.3.0', verdict: 'INCOMPATIBLE', incompatibilities: ['a'] }] });

            comp.onRepair();

            expect(comp.activationVersion()).toBeUndefined();
            expect(api.activate).not.toHaveBeenCalled();
        });

        it('neither repairs nor activates when no version accepts the policy files', () => {
            const incompatibilities = ['3.4.1', '3.3.0', '3.2.2'].map((version) => ({ version, verdict: 'INCOMPATIBLE' as const, incompatibilities: ['a'] }));
            initEdit({ ...misconfiguredConfig(), versionCompatibilities: incompatibilities });

            comp.onRepair();

            expect(comp.activationVersion()).toBeUndefined();
            expect(api.activate).not.toHaveBeenCalled();
        });

        it('locks the switch while it is off and no version can be activated, and keeps a pinned exercise activatable while the versions are unknown', () => {
            api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
            fixture.destroy();
            createComponent();
            initEdit({ status: 'INACTIVE' });

            expect(comp.activationVersion()).toBeUndefined();
            expect(comp.isToggleDisabled()).toBe(true);
            comp.onActivate();
            expect(api.activate).not.toHaveBeenCalled();

            fixture.destroy();
            createComponent();
            initEdit(inactiveConfig());

            expect(comp.activationVersion()).toBe('3.4.1');
            expect(comp.isToggleDisabled()).toBe(false);
        });

        it('offers to load the versions again after loading them failed, and does not call the pinned version unsupported meanwhile', () => {
            api.getFrameworkVersions.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
            fixture.destroy();
            createComponent();
            initEdit(configuredConfig('3.3.0'));

            expect(comp.versionsLoadFailed()).toBe(true);
            expect(comp.frameworkVersions()).toEqual([{ version: '3.3.0', label: '3.3.0' }]);
            expect(comp.isVersionSelectDisabled()).toBe(true);

            api.getFrameworkVersions.mockReturnValue(of(VERSIONS));
            comp.retryLoadVersions();

            expect(comp.versionsLoadFailed()).toBe(false);
            expect(comp.selectableVersions()).toEqual(['3.4.1', '3.3.0', '3.2.2']);
            expect(comp.isVersionSelectDisabled()).toBe(false);
        });
    });

    describe('the policy editor', () => {
        beforeEach(() => {
            vi.spyOn(TestBed.inject(AccountService), 'isAtLeastEditorForExercise').mockReturnValue(true);
        });

        it('shows the policy editor once a configured sandbox is loaded and follows the configuration the card settles on', () => {
            initEdit(inactiveConfig());
            expect(comp.showPolicyEditor()).toBe(false);

            api.getConfiguration.mockReturnValue(of(configuredConfig('3.3.0')));
            fixture.componentRef.setInput('programmingExercise', javaExercise(43));
            fixture.detectChanges();

            expect(comp.showPolicyEditor()).toBe(true);
            expect(comp.configuration()).toEqual(configuredConfig('3.3.0'));
        });

        it('keeps the policy editor, with its unsaved changes, while the card changes the version or loads again', () => {
            initEdit(configuredConfig('3.3.0'));
            const versionChange = new Subject<SandboxConfiguration>();
            api.updateFrameworkVersion.mockReturnValue(versionChange);

            comp.onFrameworkVersionChanged('3.4.1');
            expect(comp.isBusy()).toBe(true);
            expect(comp.showPolicyEditor()).toBe(true);
            versionChange.next(configuredConfig('3.4.1'));
            expect(comp.configuration()).toEqual(configuredConfig('3.4.1'));

            const reload = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValue(reload);
            (comp as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();
            expect(comp.loading()).toBe(true);
            expect(comp.showPolicyEditor()).toBe(true);
        });

        it('drops the policy editor of the previous exercise and hides it once the sandbox is switched off', () => {
            initEdit(configuredConfig('3.3.0'));
            api.getConfiguration.mockReturnValue(new Subject<SandboxConfiguration>());
            fixture.componentRef.setInput('programmingExercise', javaExercise(43));
            fixture.detectChanges();
            expect(comp.showPolicyEditor()).toBe(false);

            api.getConfiguration.mockReturnValue(of(configuredConfig('3.3.0')));
            fixture.componentRef.setInput('programmingExercise', javaExercise(44));
            fixture.detectChanges();
            expect(comp.showPolicyEditor()).toBe(true);
            api.deactivate.mockReturnValue(of(inactiveConfig()));
            deactivateConfirmed();
            expect(comp.showPolicyEditor()).toBe(false);
        });

        it('locks the card while the policy editor saves and settles on the configuration the save committed', () => {
            initEdit(configuredConfig('3.3.0'));
            expect(comp.isBusy()).toBe(false);

            comp.policySaving.set(true);
            expect(comp.isBusy()).toBe(true);
            comp.policySaving.set(false);

            const saved: SandboxConfiguration = { ...configuredConfig('3.3.0'), policyFiles: [{ policyPath: 'Stress.yaml', referencedBy: ['de.x.StressTest'] }] };
            (comp as unknown as { onPoliciesSaved(configuration: SandboxConfiguration): void }).onPoliciesSaved(saved);

            expect(comp.configuration()).toBe(saved);
            expect(comp.isActive()).toBe(true);
            expect(comp.isBusy()).toBe(false);
        });
    });

    describe('loading', () => {
        it('never lets a load that began before a change overwrite the state the change committed', () => {
            const load$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValue(load$);
            fixture.componentRef.setInput('programmingExercise', javaExercise(42));
            fixture.detectChanges();
            api.activate.mockReturnValue(of(configuredConfig()));
            activateConfirmed();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);

            load$.next(inactiveConfig());

            expect(comp.loading()).toBe(false);
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });

        it('never lets a load that began while a change ran overwrite the state the change committed', () => {
            initEdit(configuredConfig());
            const deactivation$ = new Subject<SandboxConfiguration>();
            api.deactivate.mockReturnValue(deactivation$);
            deactivateConfirmed();
            const load$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValue(load$);
            comp.retryLoadConfiguration();

            deactivation$.next(inactiveConfig());
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
            // The load read the repository before the deactivation committed.
            load$.next(configuredConfig());

            expect(comp.loading()).toBe(false);
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        });

        it('reloads an exercise when a change started before leaving it settles after returning to it', () => {
            initEdit(configuredConfig());
            const deactivation$ = new Subject<SandboxConfiguration>();
            api.deactivate.mockReturnValue(deactivation$);
            deactivateConfirmed();
            fixture.componentRef.setInput('programmingExercise', javaExercise(43));
            fixture.detectChanges();
            // On return, the load reads the repository before the deactivation committed.
            fixture.componentRef.setInput('programmingExercise', javaExercise(42));
            fixture.detectChanges();
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);

            api.getConfiguration.mockReturnValue(of(inactiveConfig()));
            deactivation$.next(inactiveConfig());

            expect(api.getConfiguration).toHaveBeenLastCalledWith(42);
            expect(comp.status()).toBe(SandboxCardStatus.INACTIVE);
        });

        it('shows the confirmed version after a failed version change, also one the change committed before it failed, and keeps Retry', () => {
            initEdit(configuredConfig('3.4.1'));
            api.updateFrameworkVersion.mockReturnValue(throwError(() => new Error('BUILDS_NOT_STARTED')));
            api.getConfiguration.mockReturnValue(of(configuredConfig('3.4.1')));

            comp.onFrameworkVersionChanged('3.3.0');

            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.state().frameworkVersion).toBe('3.4.1');

            api.getConfiguration.mockReturnValue(of(configuredConfig('3.3.0')));
            comp.onRetry();

            expect(api.updateFrameworkVersion).toHaveBeenLastCalledWith(42, { frameworkVersion: '3.3.0' });
            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.state().frameworkVersion).toBe('3.3.0');
            expect(comp.hasFailedOperation()).toBe(true);
        });

        it('loads nothing in edit mode for an exercise without id, also on retry', () => {
            fixture.componentRef.setInput('programmingExercise', javaExercise());
            fixture.detectChanges();

            comp.retryLoadConfiguration();

            expect(api.getConfiguration).not.toHaveBeenCalled();
        });

        it('ignores a late load error of the previous exercise', () => {
            const firstLoad$ = new Subject<SandboxConfiguration>();
            api.getConfiguration.mockReturnValueOnce(firstLoad$.asObservable());
            fixture.componentRef.setInput('programmingExercise', javaExercise(42));
            fixture.detectChanges();

            api.getConfiguration.mockReturnValueOnce(of(configuredConfig()));
            fixture.componentRef.setInput('programmingExercise', javaExercise(43));
            fixture.detectChanges();
            firstLoad$.error(new Error('LATE_FAILURE'));

            expect(comp.loadFailed()).toBe(false);
            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
        });
    });

    describe('the message of a failed operation', () => {
        it.each([
            ['the message header', new HttpErrorResponse({ status: 400, headers: new HttpHeaders({ 'X-artemisApp-message': 'From the header' }) }), 'From the header'],
            ['the title', new HttpErrorResponse({ status: 400, error: { title: 'The title' } }), 'The title'],
            ['the detail', new HttpErrorResponse({ status: 400, error: { detail: 'The detail' } }), 'The detail'],
            ['a message that names no translation', new HttpErrorResponse({ status: 400, error: { message: 'Plain text' } }), 'Plain text'],
            ['an error', new Error('Something broke'), 'Something broke'],
            ['anything else', 'just text', 'just text'],
        ])('uses %s', (_description, error, expected) => {
            initEdit(inactiveConfig());
            api.activate.mockReturnValue(throwError(() => error));

            activateConfirmed();

            expect(comp.status()).toBe(SandboxCardStatus.ERROR);
            expect(comp.state().errorDetail).toBe(expected);
        });

        it('falls back to the message of the HTTP error', () => {
            initEdit(inactiveConfig());
            // A refusal: a failure without an answer of Artemis leaves open whether the change was saved, which the message says instead.
            const error = new HttpErrorResponse({ status: 400, url: 'api/x' });
            api.activate.mockReturnValue(throwError(() => error));

            activateConfirmed();

            expect(comp.state().errorDetail).toBe(error.message);
        });

        it('ignores a late failure of an operation on the previous exercise', () => {
            initEdit(inactiveConfig());
            const activation$ = new Subject<SandboxConfiguration>();
            api.activate.mockReturnValue(activation$.asObservable());
            activateConfirmed();

            api.getConfiguration.mockReturnValue(of(configuredConfig()));
            fixture.componentRef.setInput('programmingExercise', javaExercise(43));
            fixture.detectChanges();
            activation$.error(new Error('LATE_FAILURE'));

            expect(comp.status()).toBe(SandboxCardStatus.CONFIGURED);
            expect(comp.state().errorDetail).toBeUndefined();
        });
    });
});

/** Rendering spec: the real template, for the states whose text is derived from the configuration rather than only the status. */
describe('SandboxConfigurationCardComponent rendering', () => {
    let fixture: ComponentFixture<SandboxConfigurationCardComponent>;
    let api: SandboxApiMock;
    let policyApi: { getPolicies: ReturnType<typeof vi.fn>; getTestStructure: ReturnType<typeof vi.fn>; savePolicies: ReturnType<typeof vi.fn> };
    let editor: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        api = createApiMock();
        policyApi = { getPolicies: vi.fn().mockReturnValue(of({ baseCommitHash: 'a'.repeat(40), policies: [] })), getTestStructure: vi.fn(), savePolicies: vi.fn() };
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxApi, useValue: api },
                { provide: SandboxPolicyApi, useValue: policyApi },
            ],
        });
        editor = vi.spyOn(TestBed.inject(AccountService), 'isAtLeastEditorForExercise').mockReturnValue(true);
        fixture = TestBed.createComponent(SandboxConfigurationCardComponent);
    });

    it('shows the policy editor to editors and instructors only, and the rest of the card without it to anyone else', () => {
        editor.mockReturnValue(false);
        const element = renderEdit(configuredConfig());

        expect(query(element, 'sandbox-policy-editor')).toBeNull();
        expect(policyApi.getPolicies).not.toHaveBeenCalled();
        expect(element.textContent).not.toBe('');
    });

    function renderEdit(config: SandboxConfiguration): HTMLElement {
        api.getConfiguration.mockReturnValue(of(config));
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    const query = (element: HTMLElement, testId: string) => element.querySelector(`[data-testid="${testId}"]`);

    it('renders a configured sandbox as CONFIGURED, never as confirmed ready, because no Ares build result confirms it yet (B11)', () => {
        const element = renderEdit(configuredConfig('3.3.0'));
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--configured');
        expect(query(element, 'sandbox-status-pill')?.classList).toContain('sf-pill--configured');
        expect(element.querySelector('[class*="--active"]')).toBeNull();
    });

    it('lists what each version that does not accept the policy does not accept, and nothing without a checked policy (B10)', () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            versionCompatibilities: [
                { version: '3.4.1', verdict: 'COMPATIBLE' },
                { version: '3.3.0', verdict: 'INCOMPATIBLE', incompatibilities: ['SecurityPolicy.yaml: a.b'] },
            ],
        });
        const items = query(element, 'sandbox-incompatible-versions')?.querySelectorAll('li');
        expect(items).toHaveLength(1);
        expect(items?.[0].textContent).toContain('artemisApp.sandbox.versionIncompatible');
    });

    it('offers to add the missing test classes in edit mode only while some are missing (B5)', () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        });
        expect(query(element, 'sandbox-add-test-classes')).not.toBeNull();
    });

    it('keeps showing the missing test classes of an active sandbox while a failed change shows its error and Retry', () => {
        const missing = {
            ...configuredConfig('3.4.1'),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        };
        const element = renderEdit(missing);
        // The change is committed, but its builds do not start; reading the repository afterwards still reports the missing class.
        api.addMissingTestClasses.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getConfiguration.mockReturnValue(of(missing));

        fixture.componentInstance.onAddMissingTestClasses();
        fixture.detectChanges();

        expect(fixture.componentInstance.status()).toBe(SandboxCardStatus.ERROR);
        expect(query(element, 'sandbox-retry')).not.toBeNull();
        expect(query(element, 'sandbox-missing-test-classes')).not.toBeNull();
        expect(query(element, 'sandbox-add-test-classes')).not.toBeNull();
    });

    it('keeps a saved change whose builds did not start and its Retry when loading the security status fails afterwards', () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        });
        api.addMissingTestClasses.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getConfiguration.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));

        fixture.componentInstance.onAddMissingTestClasses();
        fixture.componentInstance.retryLoadConfiguration();
        fixture.detectChanges();

        expect(query(element, 'sandbox-load-error')).not.toBeNull();
        expect(query(element, 'sandbox-card')).not.toBeNull();
        expect(query(element, 'sandbox-retry')).not.toBeNull();

        api.resumeProcessing.mockReturnValue(of(configuredConfig('3.4.1')));
        (query(element, 'sandbox-retry') as HTMLButtonElement).click();
        expect(api.resumeProcessing).toHaveBeenCalledExactlyOnceWith(42);
    });

    it('shows the load error alone when no change failed', () => {
        api.getConfiguration.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;

        expect(query(element, 'sandbox-load-error')).not.toBeNull();
        expect(query(element, 'sandbox-card')).toBeNull();
    });

    it('keeps the error and Retry of a saved change whose builds did not start when the repository is unsupported now', () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        });
        api.addMissingTestClasses.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        // Someone changed the build file meanwhile, so the card cannot manage the sandbox any more.
        api.getConfiguration.mockReturnValue(of(unsupportedConfig()));

        fixture.componentInstance.onAddMissingTestClasses();
        fixture.detectChanges();

        expect(fixture.componentInstance.status()).toBe(SandboxCardStatus.UNSUPPORTED);
        expect(query(element, 'sandbox-error-detail')).not.toBeNull();
        expect(query(element, 'sandbox-retry')).not.toBeNull();
    });

    it('disables adding the missing test classes while the list of another policy file cannot be found, and says why', () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            policyFiles: [
                { policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] },
                { policyPath: 'test/Other.yaml', referencedBy: ['de.x.Other'], problem: 'TEST_CLASS_LIST_NOT_FOUND' },
            ],
        });

        expect((query(element, 'sandbox-add-test-classes') as HTMLButtonElement).disabled).toBe(true);
        expect(query(element, 'sandbox-add-test-classes-blocked')).not.toBeNull();
        expect(query(element, 'sandbox-test-class-list-not-found')).not.toBeNull();
    });

    it('shows only what deactivating switches off and how activating again works, even when the tests use other parts of Ares (B4)', () => {
        renderEdit({
            ...configuredConfig('3.4.1'),
            aresApiUses: [
                { location: 'test/test/ClassTest.java', api: 'structural.ClassTestProvider' },
                { location: 'test/test/ClassTest.java', api: 'StrictTimeout' },
            ],
        });
        fixture.componentInstance.onDeactivate();
        fixture.detectChanges();

        const dialog = document.querySelector('.tumaet-ui-dialog')!;
        expect(dialog.querySelector('.tumaet-ui-confirm-dialog-message')?.textContent).toBe('artemisApp.sandbox.deactivateConfirmation.message');
        const details = query(dialog as HTMLElement, 'sandbox-deactivate-details')!;
        expect(details.textContent).toContain('artemisApp.sandbox.deactivateConfirmation.switchedOff');
        const bullets = Array.from(details.querySelectorAll('li')).map((item) => item.textContent?.trim());
        expect(bullets).toEqual(POLICY_PART_KEYS);
        expect(details.textContent).toContain('artemisApp.sandbox.deactivateConfirmation.reactivate');
        expect(details.textContent).not.toContain('keepsWorking');
        expect(details.textContent).not.toContain('StrictTimeout');
        expect(details.querySelector('tumaet-ui-chip')).toBeNull();
    });

    it('shows what activating switches on and how the policy is restored, with a success confirm button', () => {
        renderEdit(inactiveConfig());
        fixture.componentInstance.onActivate();
        fixture.detectChanges();

        const dialog = document.querySelector('.tumaet-ui-dialog')!;
        expect(dialog.querySelector('.tumaet-ui-confirm-dialog-message')?.textContent).toBe('artemisApp.sandbox.activateConfirmation.message');
        const details = query(dialog as HTMLElement, 'sandbox-activate-details')!;
        expect(details.textContent).toContain('artemisApp.sandbox.activateConfirmation.switchedOn');
        expect(details.querySelector('.text-state-success')).not.toBeNull();
        const bullets = Array.from(details.querySelectorAll('li')).map((item) => item.textContent?.trim());
        expect(bullets).toEqual(POLICY_PART_KEYS);
        expect(details.textContent).toContain('artemisApp.sandbox.activateConfirmation.restore');
        expect(query(dialog as HTMLElement, 'sandbox-deactivate-details')).toBeNull();
        const buttons = Array.from(dialog.querySelectorAll('tumaet-ui-button'));
        expect(buttons.map((button) => button.textContent?.trim())).toEqual(['entity.action.cancel', 'artemisApp.sandbox.activateConfirmation.confirm']);
    });

    it('does not offer to add test classes when every test class is listed', () => {
        const element = renderEdit(configuredConfig('3.4.1'));
        expect(query(element, 'sandbox-add-test-classes')).toBeNull();
    });

    it('does not let the real select choose a version that does not accept the policy, so the shown version stays the saved one (B10)', async () => {
        const element = renderEdit({
            ...configuredConfig('3.4.1'),
            versionCompatibilities: [
                { version: '3.4.1', verdict: 'COMPATIBLE' },
                { version: '3.3.0', verdict: 'INCOMPATIBLE', incompatibilities: ['SecurityPolicy.yaml: a.b'] },
                { version: '3.2.2', verdict: 'COMPATIBLE' },
            ],
        });
        // ngModel writes its value to the select asynchronously.
        await fixture.whenStable();
        fixture.detectChanges();
        const trigger = query(element, 'sandbox-framework-version-select')?.querySelector('button[aria-haspopup="listbox"]') as HTMLButtonElement;
        const shownVersion = () => trigger.textContent?.trim();
        expect(shownVersion()).toBe('3.4.1 artemisApp.sandbox.latestSuffix');

        trigger.click();
        fixture.detectChanges();
        const options = Array.from(document.querySelectorAll('[role="option"]')) as HTMLElement[];
        const incompatible = options.find((option) => option.textContent?.includes('3.3.0'))!;
        expect(incompatible.getAttribute('aria-disabled')).toBe('true');
        incompatible.click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
        expect(shownVersion()).toBe('3.4.1 artemisApp.sandbox.latestSuffix');
        expect(fixture.componentInstance.state().frameworkVersion).toBe('3.4.1');
    });

    it('shows no list of incompatible versions when the server checked no policy file', () => {
        const element = renderEdit(configuredConfig('3.4.1'));
        expect(query(element, 'sandbox-incompatible-versions')).toBeNull();
    });

    it('renders MISCONFIGURED with the broken policy file, Repair and Deactivate, and no switch', () => {
        const element = renderEdit(misconfiguredConfig('TOO_LARGE'));
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--misconfigured');
        expect(query(element, 'sandbox-misconfigured-problems')?.textContent).toContain('artemisApp.sandbox.misconfigured.TOO_LARGE');
        expect(query(element, 'sandbox-not-repairable')).not.toBeNull();
        expect(query(element, 'sandbox-repair')).not.toBeNull();
        expect(query(element, 'sandbox-deactivate')).not.toBeNull();
        expect(query(element, 'sandbox-activate-toggle')).toBeNull();
        expect(query(element, 'sandbox-framework-version-select')).not.toBeNull();
    });

    it('disables Repair for a policy file it cannot repair and keeps Deactivate enabled', () => {
        const element = renderEdit(misconfiguredConfig('UNPARSEABLE'));
        expect((query(element, 'sandbox-repair') as HTMLButtonElement).disabled).toBe(true);
        expect((query(element, 'sandbox-deactivate') as HTMLButtonElement).disabled).toBe(false);
    });

    it('explains that Repair restores a missing policy file, and only then', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        expect(query(element, 'sandbox-repairable')).not.toBeNull();
        expect(query(element, 'sandbox-not-repairable')).toBeNull();
    });

    it('explains that an unreadable policy file cannot be repaired instead of offering Repair', () => {
        const element = renderEdit(misconfiguredConfig('UNPARSEABLE'));
        expect(query(element, 'sandbox-not-repairable')).not.toBeNull();
        expect(query(element, 'sandbox-repairable')).toBeNull();
    });

    it('says the versions cannot be checked while the policy file is missing and the server checked none', () => {
        const element = renderEdit({ ...misconfiguredConfig('MISSING'), versionCompatibilities: undefined });
        expect(query(element, 'sandbox-versions-unchecked')?.textContent).toContain('artemisApp.sandbox.versionsUnchecked');
    });

    it('does not say the versions are unchecked when the server checked them', () => {
        const element = renderEdit({
            ...misconfiguredConfig('UNPARSEABLE'),
            versionCompatibilities: [{ version: '3.3.0', verdict: 'INCOMPATIBLE', incompatibilities: ['SecurityPolicy.yaml: a.b'] }],
        });
        expect(query(element, 'sandbox-versions-unchecked')).toBeNull();
        expect(query(element, 'sandbox-incompatible-versions')).not.toBeNull();
    });

    it('does not say the versions are unchecked for a configured sandbox', () => {
        const element = renderEdit(configuredConfig('3.4.1'));
        expect(query(element, 'sandbox-versions-unchecked')).toBeNull();
    });

    it('enables Repair for a missing policy file', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        expect((query(element, 'sandbox-repair') as HTMLButtonElement).disabled).toBe(false);
    });

    it('sends the version chosen in the real select of a misconfigured exercise to the server, even though Repair is disabled', async () => {
        const element = renderEdit(misconfiguredConfig('UNPARSEABLE'));
        api.activate.mockReturnValue(of(configuredConfig('3.4.1')));
        await fixture.whenStable();
        fixture.detectChanges();
        expect((query(element, 'sandbox-repair') as HTMLButtonElement).disabled).toBe(true);

        (query(element, 'sandbox-framework-version-select')!.querySelector('button[aria-haspopup="listbox"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        const option = (Array.from(document.querySelectorAll('[role="option"]')) as HTMLElement[]).find((candidate) => candidate.textContent?.includes('3.4.1'))!;
        option.click();
        fixture.detectChanges();

        expect(api.activate).toHaveBeenCalledExactlyOnceWith(42, { frameworkVersion: '3.4.1' });
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--configured');
    });

    it('shows why a repair failed and keeps Repair and Deactivate', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        api.activate.mockReturnValue(throwError(() => new Error('REPAIR_FAILED')));

        (query(element, 'sandbox-repair') as HTMLButtonElement).click();
        fixture.detectChanges();

        expect(query(element, 'sandbox-error-detail')?.textContent).toContain('REPAIR_FAILED');
        expect(query(element, 'sandbox-repair')).not.toBeNull();
        expect(query(element, 'sandbox-deactivate')).not.toBeNull();
        // Retry re-runs the failed repair, which the server may already have pushed before it failed.
        expect(query(element, 'sandbox-retry')).not.toBeNull();
    });

    it('retries a failed repair with its own version, not with the restored one', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        expect(query(element, 'sandbox-retry')).toBeNull();
        api.activate.mockReturnValueOnce(throwError(() => new Error('PROCESSING_FAILED')));
        fixture.componentInstance.onFrameworkVersionChanged('3.4.1');
        fixture.detectChanges();
        expect(fixture.componentInstance.state().frameworkVersion).toBe('3.3.0');

        api.activate.mockReturnValueOnce(of(configuredConfig('3.4.1')));
        (query(element, 'sandbox-retry') as HTMLButtonElement).click();
        fixture.detectChanges();

        expect(api.activate).toHaveBeenLastCalledWith(42, { frameworkVersion: '3.4.1' });
        expect(fixture.componentInstance.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(query(element, 'sandbox-retry')).toBeNull();
    });

    it('drops a failed change and its Retry once the policy editor saved on top of it', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        api.activate.mockReturnValueOnce(throwError(() => new Error('PROCESSING_FAILED')));
        fixture.componentInstance.onFrameworkVersionChanged('3.4.1');
        fixture.detectChanges();
        expect(query(element, 'sandbox-retry')).not.toBeNull();

        (fixture.componentInstance as unknown as { onPoliciesSaved(configuration: SandboxConfiguration): void }).onPoliciesSaved(configuredConfig('3.4.1'));
        fixture.detectChanges();

        expect(fixture.componentInstance.hasFailedOperation()).toBe(false);
        expect(fixture.componentInstance.status()).toBe(SandboxCardStatus.CONFIGURED);
        expect(query(element, 'sandbox-retry')).toBeNull();
    });

    it('announces the sync line to screen readers, so they hear when a change completes or fails', () => {
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        const syncLine = query(fixture.nativeElement as HTMLElement, 'sandbox-sync-line');

        // An output element is a live region with the implicit role "status".
        expect(syncLine).toBeInstanceOf(HTMLOutputElement);
        expect(syncLine?.textContent).toContain('sync.inactive');
    });

    it('shows that the config is loading instead of the placeholder status', () => {
        const load$ = new Subject<SandboxConfiguration>();
        api.getConfiguration.mockReturnValue(load$);
        fixture.componentRef.setInput('programmingExercise', javaExercise(42));
        fixture.detectChanges();
        const element = fixture.nativeElement as HTMLElement;

        expect(query(element, 'sandbox-loading')).not.toBeNull();
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--loading');
        // The card starts as CONFIGURED until the load settles, so the configured text must not show before it does.
        expect(query(element, 'sandbox-status-text')?.textContent).not.toContain('artemisApp.sandbox.desc.configured');
        expect(query(element, 'sandbox-sync-line')?.textContent).toContain('sync.loading');

        load$.next(inactiveConfig());
        fixture.detectChanges();

        expect(query(element, 'sandbox-loading')).toBeNull();
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--inactive');
    });

    it('renders UNSUPPORTED with its reasons and neither a switch nor a version select', () => {
        const element = renderEdit(unsupportedConfig());
        expect(query(element, 'sandbox-card')?.classList).toContain('sf-card--unsupported');
        const reasons = query(element, 'sandbox-unsupported-reasons')?.querySelectorAll('li');
        expect(reasons).toHaveLength(2);
        expect(reasons?.[0].textContent).toContain('artemisApp.sandbox.unsupportedReason.ARES_1');
        expect(query(element, 'sandbox-activate-toggle')).toBeNull();
        expect(query(element, 'sandbox-framework-version-select')).toBeNull();
        expect(query(element, 'sandbox-repair')).toBeNull();
    });

    it('shows the translated title as the content of the heading, so screen readers can read it', () => {
        const element = renderEdit(configuredConfig());
        const heading = element.querySelector('h3');
        expect(heading?.id).toBe('artemisApp.sandbox.title');
        expect(heading?.textContent).toContain('artemisApp.sandbox.title');
    });

    it('asks for confirmation before activating when the switch is turned on and before deactivating when it is turned off', () => {
        renderEdit(inactiveConfig());
        api.activate.mockReturnValue(of(configuredConfig()));
        const toggle = () => fixture.debugElement.query(By.css('[data-testid="sandbox-activate-toggle"]'));
        let request: TumAetUiConfirmationRequest | undefined;
        const confirm = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm').mockImplementation((value) => (request = value));

        toggle().triggerEventHandler('changed', true);
        expect(confirm).toHaveBeenCalledOnce();
        expect(api.activate).not.toHaveBeenCalled();
        request!.accept();
        expect(api.activate).toHaveBeenCalledWith(42, { frameworkVersion: '3.4.1' });

        fixture.detectChanges();
        toggle().triggerEventHandler('changed', false);
        expect(confirm).toHaveBeenCalledTimes(2);
        expect(api.deactivate).not.toHaveBeenCalled();
    });

    /** The native checkbox of the real switch. */
    const switchInput = () => query(fixture.nativeElement as HTMLElement, 'sandbox-activate-toggle')!.querySelector('input[role="switch"]') as HTMLInputElement;

    /** Clicks a button of the rendered confirmation dialog by its label. */
    function clickDialogButton(label: string): void {
        const buttons = Array.from(document.querySelectorAll('.tumaet-ui-dialog tumaet-ui-button button')) as HTMLButtonElement[];
        const button = buttons.find((candidate) => candidate.textContent?.trim() === label);
        expect(button).toBeDefined();
        button!.click();
    }

    /** Renders, then lets ngModel write the switch's value, which it does asynchronously. */
    async function settle(): Promise<void> {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    }

    it('turns the real switch back off and sends nothing when the activation is cancelled in the dialog', async () => {
        renderEdit(inactiveConfig());
        await settle();
        expect(switchInput().checked).toBe(false);

        switchInput().click();
        await settle();
        expect(switchInput().checked).toBe(true);
        expect(document.querySelector('[data-testid="sandbox-activate-details"]')).not.toBeNull();

        clickDialogButton('entity.action.cancel');
        await settle();

        expect(document.querySelector('[data-testid="sandbox-activate-details"]')).toBeNull();
        expect(switchInput().checked).toBe(false);
        expect(api.activate).not.toHaveBeenCalled();
        expect(api.deactivate).not.toHaveBeenCalled();
    });

    it('turns the real switch back on and sends nothing when the deactivation is cancelled in the dialog', async () => {
        renderEdit(configuredConfig());
        await settle();
        expect(switchInput().checked).toBe(true);

        switchInput().click();
        await settle();
        expect(switchInput().checked).toBe(false);
        expect(document.querySelector('[data-testid="sandbox-deactivate-details"]')).not.toBeNull();

        clickDialogButton('entity.action.cancel');
        await settle();

        expect(document.querySelector('[data-testid="sandbox-deactivate-details"]')).toBeNull();
        expect(switchInput().checked).toBe(true);
        expect(api.activate).not.toHaveBeenCalled();
        expect(api.deactivate).not.toHaveBeenCalled();
    });

    it('offers the help of the framework version as a button that keyboard users can focus', () => {
        const element = renderEdit(configuredConfig());
        const help = query(element, 'sandbox-framework-version-help') as HTMLButtonElement;
        expect(help.tagName).toBe('BUTTON');
        expect(help.type).toBe('button');
        expect(help.getAttribute('aria-label')).toBe('artemisApp.sandbox.frameworkVersionHelp');
    });

    it('shows a load error with Retry for the versions, and disables Repair when no version accepts the policy files', () => {
        api.getFrameworkVersions.mockReturnValueOnce(throwError(() => new Error('LOAD_FAILED')));
        const element = renderEdit(configuredConfig());
        expect(query(element, 'sandbox-versions-load-error')).not.toBeNull();

        (query(element, 'sandbox-versions-retry') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(api.getFrameworkVersions).toHaveBeenCalledTimes(2);
        expect(query(element, 'sandbox-versions-load-error')).toBeNull();

        const incompatibilities = ['3.4.1', '3.3.0', '3.2.2'].map((version) => ({ version, verdict: 'INCOMPATIBLE' as const, incompatibilities: ['a'] }));
        api.getConfiguration.mockReturnValue(of({ ...misconfiguredConfig(), versionCompatibilities: incompatibilities }));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();
        expect((query(element, 'sandbox-repair') as HTMLButtonElement).disabled).toBe(true);
    });

    it('shows the policy editor below a configured sandbox only', () => {
        const inactive = renderEdit(inactiveConfig());
        expect(query(inactive, 'sandbox-policy-editor')).toBeNull();
        expect(policyApi.getPolicies).not.toHaveBeenCalled();

        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        fixture.componentRef.setInput('programmingExercise', javaExercise(43));
        fixture.detectChanges();

        expect(query(fixture.nativeElement, 'sandbox-policy-editor')).not.toBeNull();
        expect(policyApi.getPolicies).toHaveBeenCalledExactlyOnceWith(43, expect.objectContaining({ context: expect.anything() }));
    });

    it('keeps the policy editor, locked, while loading the configuration again failed', () => {
        renderEdit(configuredConfig());
        const editor = () => fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent))?.componentInstance as SandboxPolicyEditorComponent | undefined;
        const shown = editor();
        expect(shown?.locked()).toBe(false);

        api.getConfiguration.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
        (fixture.componentInstance as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();
        fixture.detectChanges();
        expect(query(fixture.nativeElement, 'sandbox-load-error')).not.toBeNull();
        // The same editor, with its unsaved changes, stays until the configuration is loaded again.
        expect(editor()).toBe(shown);
        expect(shown?.locked()).toBe(true);

        api.getConfiguration.mockReturnValue(of(configuredConfig()));
        (query(fixture.nativeElement, 'sandbox-load-retry') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(editor()).toBe(shown);
        expect(shown?.locked()).toBe(false);
    });

    it('tells whether the policy editor has unsaved changes, which the exercise page asks about before it is left', () => {
        renderEdit(configuredConfig());
        const card = fixture.componentInstance;
        expect(card.hasUnsavedPolicyChanges()).toBe(false);

        const editor = fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        (editor as unknown as { addPolicy(): void }).addPolicy();
        expect(card.hasUnsavedPolicyChanges()).toBe(true);

        // Once the sandbox is switched off in the repository, the editor stays, locked, with its unsaved changes, until they are discarded.
        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        (card as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();
        fixture.detectChanges();
        expect(card.keepsPolicyDraft()).toBe(true);
        expect(card.hasUnsavedPolicyChanges()).toBe(true);
        expect(fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance).toBe(editor);
        expect(editor.locked()).toBe(true);

        (query(fixture.nativeElement, 'sandbox-policy-draft-discard') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(card.keepsPolicyDraft()).toBe(false);
        expect(fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent))).toBeNull();
        expect(card.hasUnsavedPolicyChanges()).toBe(false);
    });

    it('locks the version while the policy editor has unsaved changes, which the server would refuse to save at another version', () => {
        renderEdit(configuredConfig('3.4.1'));
        const card = fixture.componentInstance;
        api.updateFrameworkVersion.mockReturnValue(of(configuredConfig('3.2.2')));
        expect(card.isVersionSelectDisabled()).toBe(false);

        const editor = fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        (editor as unknown as { addPolicy(): void }).addPolicy();
        fixture.detectChanges();

        expect(card.isVersionSelectDisabled()).toBe(true);
        expect(query(fixture.nativeElement, 'sandbox-version-locked-by-draft')).not.toBeNull();
        card.onFrameworkVersionChanged('3.2.2');
        expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
    });

    it('holds back adding test classes and a Retry that runs a failed version change again while the policy editor has unsaved changes', () => {
        renderEdit({
            ...configuredConfig('3.4.1'),
            policyFiles: [{ policyPath: 'SecurityPolicy.yaml', referencedBy: ['de.x.A', 'de.x.New'], missingTestClasses: ['de.x.New'] }],
        });
        const card = fixture.componentInstance;
        // A version change fails before it commits anything, so Retry would run it again.
        api.updateFrameworkVersion.mockReturnValue(throwError(() => new Error('VERSION_CHANGE_FAILED')));
        api.getConfiguration.mockReturnValue(of({ ...configuredConfig('3.4.1'), policyFiles: card.state().policyFiles }));
        card.onFrameworkVersionChanged('3.2.2');
        fixture.detectChanges();
        expect(card.status()).toBe(SandboxCardStatus.ERROR);
        expect((query(fixture.nativeElement, 'sandbox-retry') as HTMLButtonElement).disabled).toBe(false);

        const editor = fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        (editor as unknown as { addPolicy(): void }).addPolicy();
        fixture.detectChanges();

        expect((query(fixture.nativeElement, 'sandbox-retry') as HTMLButtonElement).disabled).toBe(true);
        expect(query(fixture.nativeElement, 'sandbox-locked-by-draft')).not.toBeNull();
        api.updateFrameworkVersion.mockClear();
        card.onRetry();
        expect(api.updateFrameworkVersion).not.toHaveBeenCalled();
        card.onAddMissingTestClasses();
        expect(api.addMissingTestClasses).not.toHaveBeenCalled();
    });

    it('keeps what a policy save committed when a load that started before the save answers after it', () => {
        renderEdit(configuredConfig('3.4.1'));
        const card = fixture.componentInstance;
        const load$ = new Subject<SandboxConfiguration>();
        api.getConfiguration.mockReturnValue(load$.asObservable());
        (card as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();

        (card as unknown as { onPoliciesSaved(configuration: SandboxConfiguration): void }).onPoliciesSaved(configuredConfig('3.3.0'));
        load$.next(configuredConfig('3.4.1'));

        expect(card.state().frameworkVersion).toBe('3.3.0');
    });

    it('reads the configuration again after the policy editor recovered a save', () => {
        renderEdit(configuredConfig());
        const card = fixture.componentInstance;
        const calls = api.getConfiguration.mock.calls.length;
        api.getConfiguration.mockReturnValue(of(misconfiguredConfig()));

        fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance.configurationStale.emit(false);

        expect(api.getConfiguration.mock.calls.length).toBe(calls + 1);
        expect(card.status()).toBe(SandboxCardStatus.MISCONFIGURED);
    });

    it('drops a failed change of the card once a policy save on top of it was processed, although its answer did not bring the configuration', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        api.activate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getConfiguration.mockReturnValue(of(configuredConfig('3.4.1')));
        fixture.componentInstance.onFrameworkVersionChanged('3.4.1');
        fixture.detectChanges();
        expect(query(element, 'sandbox-retry')).not.toBeNull();

        const editor = () => fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        // The policy save starts after the change of the card failed.
        editor().savingChange.emit(true);
        editor().savingChange.emit(false);
        // A save whose processing failed as well keeps the failure of the card.
        editor().configurationStale.emit(false);
        fixture.detectChanges();
        expect(query(element, 'sandbox-retry')).not.toBeNull();

        editor().configurationStale.emit(true);
        fixture.detectChanges();
        expect(query(element, 'sandbox-retry')).toBeNull();
        expect(fixture.componentInstance.status()).toBe(SandboxCardStatus.CONFIGURED);
    });

    it('keeps the failure of a change of the card that failed after the processed policy save started', () => {
        const element = renderEdit(misconfiguredConfig('MISSING'));
        const card = fixture.componentInstance as unknown as { onPolicySavingChange(saving: boolean): void };
        card.onPolicySavingChange(true);
        card.onPolicySavingChange(false);
        api.activate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getConfiguration.mockReturnValue(of(configuredConfig('3.4.1')));
        fixture.componentInstance.onFrameworkVersionChanged('3.4.1');
        fixture.detectChanges();

        const editor = fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        editor.configurationStale.emit(true);
        fixture.detectChanges();

        expect(query(element, 'sandbox-retry')).not.toBeNull();
    });

    it('reads the configuration a policy save changed once a change of the card that ran meanwhile failed to read it', () => {
        renderEdit(configuredConfig('3.3.0'));
        const card = fixture.componentInstance;
        const change$ = new Subject<SandboxConfiguration>();
        api.updateFrameworkVersion.mockReturnValueOnce(change$);
        card.onFrameworkVersionChanged('3.4.1');
        const editor = fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent)).componentInstance as SandboxPolicyEditorComponent;
        editor.configurationStale.emit(true);
        const calls = api.getConfiguration.mock.calls.length;

        // The change fails and so does the read that reconciles it; the refresh of the save is not lost.
        api.getConfiguration.mockReturnValueOnce(throwError(() => new Error('offline'))).mockReturnValue(of(configuredConfig('3.3.0')));
        change$.error(new Error('PROCESSING_FAILED'));

        expect(api.getConfiguration.mock.calls.length).toBe(calls + 2);
    });

    it('drops the error of a failed load once a policy save brings the configuration', () => {
        renderEdit(configuredConfig('3.3.0'));
        const card = fixture.componentInstance;
        api.getConfiguration.mockReturnValue(throwError(() => new Error('offline')));
        (card as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();
        expect(card.loadFailed()).toBe(true);

        (card as unknown as { onPoliciesSaved(configuration: SandboxConfiguration): void }).onPoliciesSaved(configuredConfig('3.3.0'));

        expect(card.loadFailed()).toBe(false);
    });

    it('lets an editor without unsaved changes go once the sandbox is no longer configured, and ends the lock of a save it ran', () => {
        renderEdit(configuredConfig());
        const card = fixture.componentInstance;
        card.policySaving.set(true);

        api.getConfiguration.mockReturnValue(of(inactiveConfig()));
        (card as unknown as { reloadWhenVisibleAgain(): void }).reloadWhenVisibleAgain();
        fixture.detectChanges();

        expect(card.keepsPolicyDraft()).toBe(false);
        expect(fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent))).toBeNull();
        // The editor never reports the end of its save, so the card stops waiting for it.
        expect(card.policySaving()).toBe(false);
    });

    it('lets the policy editor follow a deactivation that was committed although its builds did not start', () => {
        renderEdit(configuredConfig());
        const card = fixture.componentInstance;
        expect(fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent))).not.toBeNull();
        let request: TumAetUiConfirmationRequest | undefined;
        vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm').mockImplementation((value) => (request = value));
        api.deactivate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getConfiguration.mockReturnValue(of(inactiveConfig()));

        card.onDeactivate();
        request!.accept();
        fixture.detectChanges();

        // The card keeps the failure and its Retry, but the editor no longer shows policies the repository does not use.
        expect(card.status()).toBe(SandboxCardStatus.ERROR);
        expect(card.configuration()).toEqual(inactiveConfig());
        expect(fixture.debugElement.query(By.directive(SandboxPolicyEditorComponent))).toBeNull();
    });
});
