package de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise;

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
public class EnforceRoleInExerciseAspect extends EnforceRoleInResourceAspect {

    public EnforceRoleInExerciseAspect(ObjectFactory<AuthorizationCheckService> authorizationCheckService) {
        super(authorizationCheckService, EnforceRoleInExercise.class, EnforceAtLeastStudentInExercise.class, EnforceAtLeastTutorInExercise.class,
                EnforceAtLeastEditorInExercise.class, EnforceAtLeastInstructorInExercise.class);
    }

    @Override
    protected void authorizationCheck(Role role, long resourceId) {
        authorizationCheckService.getObject().checkIsAtLeastRoleInExerciseElseThrow(role, resourceId);
    }
}
