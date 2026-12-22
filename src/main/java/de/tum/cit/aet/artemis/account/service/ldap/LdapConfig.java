package de.tum.cit.aet.artemis.account.service.ldap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.ldap.repository.config.EnableLdapRepositories;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.core.support.LdapContextSource;

import de.tum.cit.aet.artemis.account.config.LdapEnabled;

@Configuration
@Conditional(LdapEnabled.class)
@EnableLdapRepositories(basePackages = "de.tum.cit.aet.artemis.account.repository.ldap")
@Lazy
public class LdapConfig {

    @Value("${artemis.user-management.ldap.url}")
    private String ldapUrl;

    @Value("${artemis.user-management.ldap.user-dn}")
    private String ldapUserDn;

    @Value("${artemis.user-management.ldap.password}")
    private String ldapPassword;

    /**
     * @return configure the ldap repository using the values from the yml file
     */
    @Bean
    public LdapContextSource contextSource() {
        LdapContextSource contextSource = new LdapContextSource();
        contextSource.setUrl(ldapUrl);
        contextSource.setUserDn(ldapUserDn);
        // NOTE: we should note call setBase() here, it is not needed and would not work anymore
        contextSource.setPassword(ldapPassword);
        return contextSource;
    }

    /**
     * The template the LDAP repository reads the user details with. The repository looks it up by its name, so the bean has to be called {@code ldapTemplate}.
     *
     * @return a template that uses the configured context source
     */
    @Bean("ldapTemplate")
    public LdapTemplate ldapTemplate() {
        return new LdapTemplate(contextSource());
    }
}
