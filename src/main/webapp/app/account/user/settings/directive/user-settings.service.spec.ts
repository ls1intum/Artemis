import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { UserSettingsService } from './user-settings.service';
import { User } from 'app/openapi/model/user';

describe('UserSettingsService', () => {
    let service: UserSettingsService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(UserSettingsService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('uploads the picture as the only part and leaves the multipart boundary to the browser', async () => {
        const bytes = new Uint8Array([255, 216, 255, 224]);
        const user: User = { login: 'testuser', imageUrl: 'profile.jpeg' };
        const next = vi.fn();

        service.updateProfilePicture(new Blob([bytes], { type: 'image/jpeg' })).subscribe(next);

        const upload = httpMock.expectOne({ method: 'PUT', url: '/api/account/profile-picture' });
        expect(upload.request.headers.has('Content-Type')).toBe(false);
        const body: FormData = upload.request.body;
        expect(Array.from(body.keys())).toEqual(['file']);
        const file = body.get('file') as File;
        expect(file.name).toBe('placeholderName.jpeg');
        expect(file.type).toBe('image/jpeg');
        expect(await readBytes(file)).toEqual(bytes);
        upload.flush(user);
        expect(next).toHaveBeenCalledExactlyOnceWith(user);
    });

    function readBytes(file: File): Promise<Uint8Array> {
        return new Promise((resolve, reject) => {
            const reader = new FileReader();
            reader.onload = () => resolve(new Uint8Array(reader.result as ArrayBuffer));
            reader.onerror = () => reject(reader.error);
            reader.readAsArrayBuffer(file);
        });
    }
});
