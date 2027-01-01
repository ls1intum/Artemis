import { of } from 'rxjs';

export class MockHttpService {
    get = (url: string) => of();
    post = () => of();
    request = () => of();
    put = () => of();
    patch = () => of();
}
