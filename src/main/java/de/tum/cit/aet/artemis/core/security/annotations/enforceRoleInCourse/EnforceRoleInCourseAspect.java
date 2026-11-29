package de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.beans.factory.ObjectFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceRoleInResourceAspect;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;

@Profile(PROFILE_CORE)
@Component
@Lazy
public class EnforceRoleInCourseAspect extends EnforceRoleInResourceAspect {

    public EnforceRoleInCourseAspect(ObjectFactory<AuthorizationCheckService> authorizationCheckService) {
        super(authorizationCheckService, EnforceRoleInCourse.class, EnforceAtLeastStudentInCourse.class, EnforceAtLeastTutorInCourse.class, EnforceAtLeastEditorInCourse.class,
                EnforceAtLeastInstructorInCourse.class);
    }

    @Override
    protected void authorizationCheck(Role role, long resourceId) {
        authorizationCheckService.getObject().checkIsAtLeastRoleInCourseElseThrow(role, resourceId);
    }
}
