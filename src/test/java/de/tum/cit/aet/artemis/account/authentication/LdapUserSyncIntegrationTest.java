package de.tum.cit.aet.artemis.account.authentication;

import static de.tum.cit.aet.artemis.account.util.UserFactory.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Optional;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.AuthorityRepository;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserDto;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.core.dto.vm.LoginVM;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

/**
 * The directory is only read, never asked to check a password: it provides the details of users that are imported or synchronized, and the login that belongs to an email address.
 */
class LdapUserSyncIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "ldapusersync";

    @Autowired
    protected UserTestRepository userRepository;

    @Autowired
    protected AuthorityRepository authorityRepository;

    private static final String NON_EXISTING_LOGIN = TEST_PREFIX + "na";

    private static final String EMAIL = TEST_PREFIX + "student1@test.de";

    private static final String LOGIN = TEST_PREFIX + "student1";

    @BeforeEach
    void setUp() throws InvalidNameException {
        final var userAuthority = new Authority(Role.STUDENT.getAuthority());
        final var adminAuthority = new Authority(Role.ADMIN.getAuthority());
        authorityRepository.saveAll(List.of(userAuthority, adminAuthority));

        // The admin endpoints resolve the authenticated login against the database, so the account the tests
        // authenticate as has to exist there with the admin authority rather than only in the mock security context.
        userUtilService.addAdmin(TEST_PREFIX);

        userRepository.findOneByLogin(LOGIN).ifPresent(userRepository::delete);
        userRepository.findOneByLogin(TEST_PREFIX + "emailowner").ifPresent(userRepository::delete);

        var ldapUserDTO = new LdapUserDto().login(LOGIN).firstName("Test").lastName("User").email(EMAIL).registrationNumber("12345678");
        ldapUserDTO.setUid(new LdapName("cn=student1,ou=test,o=lab"));

        doReturn(Optional.of(ldapUserDTO)).when(ldapUserService).findByLogin(LOGIN);
        doReturn(Optional.of(ldapUserDTO)).when(ldapUserService).findByAnyEmail(EMAIL);
        doReturn(Optional.empty()).when(ldapUserService).findByAnyEmail("nonexistent@test.de");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = { "ADMIN" })
    void testImportUsers() throws Exception {
        StudentDTO existingUser = new StudentDTO(new User((long) 1, LOGIN, "", "", "de", ""));
        StudentDTO nonExistingUser = new StudentDTO(new User((long) 1, NON_EXISTING_LOGIN, "", "", "de", ""));
        var output = request.postListWithResponseBody("/api/account/admin/users/import", List.of(existingUser, nonExistingUser), StudentDTO.class, HttpStatus.OK);
        assertThat(output).hasSize(1);
        assertThat(output.getFirst().login()).isEqualTo(NON_EXISTING_LOGIN);
    }

    /**
     * The directory knows the login and the email address, and a password that would be right in it is refused: Artemis never asks the directory to check a password, and a login
     * does not create an account.
     */
    @Test
    @WithAnonymousUser
    void testDirectoryUserCannotSignInWithAPassword() throws Exception {
        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");
        for (String identifier : List.of(LOGIN, EMAIL)) {
            LoginVM loginVM = new LoginVM();
            loginVM.setUsername(identifier);
            loginVM.setPassword(USER_PASSWORD);

            MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate", loginVM, HttpStatus.UNAUTHORIZED, httpHeaders);
            assertThat(response.getCookie("jwt")).isNull();
        }

        assertThat(userRepository.findOneByLogin(LOGIN)).isEmpty();
        verify(ldapUserService, never()).findByLogin(LOGIN);
        verify(ldapUserService, never()).findByAnyEmail(EMAIL);
    }

    @Test
    void testSyncUserDetailsKeepsTheRegistrationNumberWhenTheDirectoryHasNone() {
        User user = userUtilService.createAndSaveUser(LOGIN);
        user.setRegistrationNumber("12345678");

        ldapUserService.syncUserDetails(user, new LdapUserDto().login(LOGIN).firstName("Synced").lastName("Name").email(EMAIL).registrationNumber(""));

        assertThat(user.getFirstName()).isEqualTo("Synced");
        assertThat(user.getLastName()).isEqualTo("Name");
        assertThat(user.getRegistrationNumber()).isEqualTo("12345678");
    }

    @Test
    void testSyncUserDetailsTakesTheRegistrationNumberOfTheDirectory() {
        User user = userUtilService.createAndSaveUser(LOGIN);
        user.setRegistrationNumber("12345678");

        ldapUserService.syncUserDetails(user, new LdapUserDto().login(LOGIN).firstName("Synced").lastName("Name").email(EMAIL).registrationNumber("87654321"));

        assertThat(user.getRegistrationNumber()).isEqualTo("87654321");
    }

    @Test
    void testFindLoginByAnyEmail() {
        assertThat(ldapUserService.findLoginByAnyEmail(EMAIL)).contains(LOGIN);
    }

    @Test
    void testFindLoginByAnyEmailForUnknownEmail() {
        assertThat(ldapUserService.findLoginByAnyEmail("nonexistent@test.de")).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = { "ADMIN" })
    void testManualLdapSyncRejectsEmailUsedByAnotherAccount() throws Exception {
        String originalEmail = TEST_PREFIX + "original@test.de";
        User user = userUtilService.createAndSaveUser(LOGIN);
        user.setEmail(originalEmail);
        user = userRepository.save(user);

        User emailOwner = userUtilService.createAndSaveUser(TEST_PREFIX + "emailowner");
        emailOwner.setEmail(EMAIL);
        userRepository.save(emailOwner);

        request.put("/api/account/admin/users/" + user.getId() + "/sync-ldap", null, HttpStatus.BAD_REQUEST);

        assertThat(userRepository.findById(user.getId()).orElseThrow().getEmail()).isEqualTo(originalEmail);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = { "ADMIN" })
    void testManualLdapSyncClearsEmailWhenDirectoryEmailIsNull() throws Exception {
        User user = userUtilService.createAndSaveUser(LOGIN);
        user.setEmail(TEST_PREFIX + "stale@test.de");
        user = userRepository.save(user);

        var ldapUserWithoutEmail = new LdapUserDto().login(LOGIN).firstName("Test").lastName("User").registrationNumber("12345678");
        doReturn(Optional.of(ldapUserWithoutEmail)).when(ldapUserService).findByLogin(LOGIN);

        request.put("/api/account/admin/users/" + user.getId() + "/sync-ldap", null, HttpStatus.OK);

        assertThat(userRepository.findById(user.getId()).orElseThrow().getEmail()).isNull();
    }
}
