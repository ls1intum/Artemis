package de.tum.cit.aet.artemis.account.test_repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.account.config.PasskeyEnabled;
import de.tum.cit.aet.artemis.account.domain.PasskeyCredential;
import de.tum.cit.aet.artemis.account.repository.PasskeyCredentialsRepository;

@Conditional(PasskeyEnabled.class)
@Lazy
@Repository
@Primary
public interface PasskeyCredentialsTestRepository extends PasskeyCredentialsRepository {

    @Query("""
            SELECT credential
            FROM PasskeyCredential credential
            WHERE credential.user.id = :userId
            """)
    List<PasskeyCredential> findByUser(@Param("userId") long userId);
}
