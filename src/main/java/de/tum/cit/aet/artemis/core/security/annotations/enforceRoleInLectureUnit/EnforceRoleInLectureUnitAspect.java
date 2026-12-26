package de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit;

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
public class EnforceRoleInLectureUnitAspect extends EnforceRoleInResourceAspect {

    public EnforceRoleInLectureUnitAspect(ObjectFactory<AuthorizationCheckService> authorizationCheckService) {
        super(authorizationCheckService, EnforceRoleInLectureUnit.class, EnforceAtLeastStudentInLectureUnit.class, EnforceAtLeastTutorInLectureUnit.class,
                EnforceAtLeastEditorInLectureUnit.class, EnforceAtLeastInstructorInLectureUnit.class);
    }

    @Override
    protected void authorizationCheck(Role role, long resourceId) {
        authorizationCheckService.getObject().checkIsAtLeastRoleInLectureUnitElseThrow(role, resourceId);
    }
}
