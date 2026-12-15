import { Route, Routes } from '@angular/router';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { IS_AT_LEAST_STUDENT } from 'app/foundation/constants/authority.constants';
import { DataGuard } from 'app/account/user/settings/ai-experience/data-guard.service';
import { learnerProfileGuard } from 'app/account/user/settings/learning/learner-profile.guard';

type SettingsPage = 'profile' | 'credentials' | 'ai-experience';

const legacySettingsAliases: readonly (readonly [alias: string, target: SettingsPage])[] = [
    ['account', 'profile'],
    ['notifications', 'profile'],
    ['science', 'profile'],
    ['passkeys', 'credentials'],
    ['ssh', 'credentials'],
    ['ssh/add', 'credentials'],
    ['credentials/ssh/add', 'credentials'],
    ['ssh/fingerprints', 'credentials'],
    ['credentials/ssh/fingerprints', 'credentials'],
    ['ssh/view/:keyId', 'credentials'],
    ['credentials/ssh/view/:keyId', 'credentials'],
    ['vcs-token', 'credentials'],
    ['access-tokens', 'credentials'],
    ['agent-access', 'credentials'],
    ['llm-usage', 'ai-experience'],
    ['ide-preferences', 'profile'],
    ['quiz-training', 'profile'],
    ['exercises', 'profile'],
];

function settingsRedirect([path, redirectTo]: readonly [string, SettingsPage]): Route {
    return { path, pathMatch: 'full', redirectTo };
}

export const routes: Routes = [
    {
        path: 'user-settings',
        loadComponent: () => import('./navigation/container/user-settings-container.component').then((m) => m.UserSettingsContainerComponent),
        canActivate: [UserRouteAccessService],
        data: {
            authorities: IS_AT_LEAST_STUDENT,
            usesModuleBackground: false,
        },
        children: [
            {
                path: '',
                pathMatch: 'full',
                redirectTo: 'profile',
            },
            {
                path: 'profile',
                loadComponent: () => import('./profile/profile-settings.component').then((m) => m.ProfileSettingsComponent),
                data: {
                    pageTitle: 'artemisApp.userSettings.navigation.profile',
                },
            },
            {
                path: 'credentials',
                loadComponent: () => import('./credentials/credentials-settings.component').then((m) => m.CredentialsSettingsComponent),
                data: {
                    pageTitle: 'artemisApp.userSettings.navigation.credentials',
                },
            },
            {
                path: 'learning',
                loadComponent: () => import('app/account/user/settings/learning/learner-profile.component').then((m) => m.LearnerProfileComponent),
                data: {
                    pageTitle: 'artemisApp.userSettings.navigation.learning',
                },
                canActivate: [learnerProfileGuard],
            },
            {
                path: 'ai-experience',
                loadComponent: () =>
                    import('app/account/user/settings/ai-experience/ai-experience-settings/ai-experience-settings.component').then((m) => m.AiExperienceSettingsComponent),
                data: {
                    pageTitle: 'artemisApp.userSettings.navigation.aiExperience',
                },
                canActivate: [DataGuard],
            },
            ...legacySettingsAliases.map(settingsRedirect),
        ],
    },
];
