import { CanDeactivateFn, Routes } from '@angular/router';
import { RecordingLeaveComponent } from './tum-live-upload/tum-live-creation';
import { IS_AT_LEAST_EDITOR } from 'app/foundation/constants/authority.constants';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { AttachmentVideoUnitResolve } from 'app/lecture/manage/lecture-units/services/lecture-unit-management-resolve.service';

const canLeaveRecordingEditor: CanDeactivateFn<RecordingLeaveComponent> = (component, _currentRoute, _currentState, nextState) => component.confirmRecordingLeave(nextState.url);

export const lectureUnitRoute: Routes = [
    {
        path: 'unit-management',
        loadComponent: () => import('app/lecture/manage/lecture-units/management/lecture-unit-management.component').then((m) => m.LectureUnitManagementComponent),
        data: {
            authorities: IS_AT_LEAST_EDITOR,
            pageTitle: 'artemisApp.lectureUnit.home.title',
        },
        canActivate: [UserRouteAccessService],
    },
    {
        // Create a new path without a component defined to prevent the LectureUnitManagementComponent from being always rendered
        path: 'unit-management',
        data: {
            pageTitle: 'artemisApp.lectureUnit.home.title',
        },
        children: [
            {
                path: 'attachment-video-units/process',
                loadComponent: () =>
                    import('app/lecture/manage/lecture-units/attachment-video-units/attachment-video-units.component').then((m) => m.AttachmentVideoUnitsComponent),
                data: {
                    authorities: IS_AT_LEAST_EDITOR,
                    pageTitle: 'artemisApp.attachmentVideoUnit.createAttachmentVideoUnits.pageTitle',
                },
            },
            {
                path: 'attachment-video-units/create',
                canDeactivate: [canLeaveRecordingEditor],
                loadComponent: () =>
                    import('app/lecture/manage/lecture-units/create-attachment-video-unit/create-attachment-video-unit.component').then(
                        (m) => m.CreateAttachmentVideoUnitComponent,
                    ),
                data: {
                    authorities: IS_AT_LEAST_EDITOR,
                    pageTitle: 'artemisApp.attachmentVideoUnit.createAttachmentVideoUnit.title',
                },
            },
            {
                path: 'attachment-video-units/:attachmentVideoUnitId/edit',
                canDeactivate: [canLeaveRecordingEditor],
                loadComponent: () =>
                    import('app/lecture/manage/lecture-units/edit-attachment-video-unit/edit-attachment-video-unit.component').then((m) => m.EditAttachmentVideoUnitComponent),
                data: {
                    authorities: IS_AT_LEAST_EDITOR,
                    pageTitle: 'artemisApp.attachmentVideoUnit.editAttachmentVideoUnit.title',
                },
            },
            {
                path: 'attachment-video-units/:attachmentVideoUnitId/view',
                loadComponent: () => import('app/lecture/manage/pdf-preview/pdf-preview.component').then((m) => m.PdfPreviewComponent),
                resolve: {
                    attachmentVideoUnit: AttachmentVideoUnitResolve,
                },
            },
        ],
    },
];
