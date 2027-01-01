import { IAuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { Login } from 'app/openapi/model/login';
import { EMPTY } from 'rxjs';
import { of } from 'rxjs';

export class MockAuthServerProviderService implements IAuthServerProvider {
    login = (credentials: Login) => of(EMPTY);
    loginSAML2 = (rememberMe: boolean) => of(undefined);
    loginOIDC = (rememberMe: boolean) => of(EMPTY);
    logout = () => of(undefined);
    clearCaches = () => of(undefined);
}
