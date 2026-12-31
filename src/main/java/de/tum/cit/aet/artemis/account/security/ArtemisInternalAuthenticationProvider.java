package de.tum.cit.aet.artemis.account.security;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.exception.UserNotActivatedException;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.repository.UserRepository.InternalAccountRow;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;

@Profile(PROFILE_CORE)
@Component
@Lazy
public class ArtemisInternalAuthenticationProvider implements AuthenticationProvider {

    private static final Logger log = LoggerFactory.getLogger(ArtemisInternalAuthenticationProvider.class);

    private final PasswordService passwordService;

    private final UserRepository userRepository;

    public ArtemisInternalAuthenticationProvider(PasswordService passwordService, UserRepository userRepository) {
        this.passwordService = passwordService;
        this.userRepository = userRepository;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        log.info("Trying to authenticate user {} with internal authentication provider", authentication.getName());
        String lowercaseLoginOrEmail = authentication.getName().toLowerCase(Locale.ENGLISH);

        List<InternalAccountRow> accountRows;
        if (SecurityUtils.isEmail(lowercaseLoginOrEmail)) {
            // It's an email, try to find the user based on the email
            accountRows = userRepository.findInternalAccountByEmail(lowercaseLoginOrEmail);
        }
        else {
            // It's a login, try to find the user based on the login
            accountRows = userRepository.findInternalAccountByLogin(lowercaseLoginOrEmail);
        }
        if (accountRows.isEmpty()) {
            log.warn("No internal account for {}. An account that is managed by an external identity provider cannot sign in with a password.", lowercaseLoginOrEmail);
            // No internal account: nothing here can authenticate the request.
            return null;
        }
        final var account = accountRows.getFirst();
        if (User.IRIS_BOT_LOGIN.equals(account.login())) {
            // A refusal, not a system problem: AuthenticationServiceException means the request could not be processed, and
            // the login endpoint would answer that as a server error.
            throw new BadCredentialsException("Bot users cannot authenticate interactively");
        }
        if (!account.activated()) {
            throw new UserNotActivatedException("User " + account.login() + " was not activated");
        }
        if (!passwordService.checkPasswordMatch(authentication.getCredentials().toString(), account.passwordHash())) {
            // BadCredentialsException rather than AuthenticationServiceException: the request is rejected, nothing failed.
            // The distinction decides the status code the caller sees, and it keeps the login out of the message, which
            // callers are free to propagate. The attempt is logged by the caller - PublicUserJwtResource for the web login
            // and LocalVCFetchFilter for a git fetch, which also writes a VCS access log entry. LocalVCPushFilter does not
            // log it, which is unchanged by this class and left as it is here.
            throw new BadCredentialsException("Invalid credentials");
        }
        var grantedAuthorities = accountRows.stream().map(InternalAccountRow::authority).filter(Objects::nonNull).map(SimpleGrantedAuthority::new).toList();
        return new UsernamePasswordAuthenticationToken(account.login(), account.passwordHash(), grantedAuthorities);
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
