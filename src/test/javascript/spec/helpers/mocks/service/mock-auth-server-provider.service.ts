import { IAuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { of } from 'rxjs';

export class MockAuthServerProviderService implements IAuthServerProvider {
    loginSAML2 = (rememberMe: boolean) => of(undefined);
    logout = () => of(undefined);
    clearCaches = () => of(undefined);
}
