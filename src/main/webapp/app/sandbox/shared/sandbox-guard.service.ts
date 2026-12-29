import { Service, inject } from '@angular/core';
import { CanActivate, Router, UrlTree } from '@angular/router';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_SANDBOX } from 'app/app.constants';

@Service()
export class SandboxGuard implements CanActivate {
    private readonly profileService = inject(ProfileService);
    private readonly router = inject(Router);

    /**
     * Check if the client can activate a route.
     * @return true if the sandbox module is enabled for this instance, otherwise a redirect to the start page
     */
    canActivate(): true | UrlTree {
        if (!this.profileService.isModuleFeatureActive(MODULE_FEATURE_SANDBOX)) {
            return this.router.createUrlTree(['/']);
        }
        return true;
    }
}
