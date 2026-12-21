package de.tum.cit.aet.artemis.core.config;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.ldap.repository.LdapRepository;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.core.support.RepositoryFactoryInformation;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import de.tum.cit.aet.artemis.core.security.SpringSecurityAuditorAware;

/** Runs in a separate JVM with only the packaged Artemis classes and libraries. */
public class PackagedRepositoryVerifier {

    private static final Logger log = LoggerFactory.getLogger(PackagedRepositoryVerifier.class);

    /**
     * Force every JPA repository through Spring Data's validation path, including lazy and optional repositories.
     *
     * @param args the main compilation output, used only to enumerate the expected repository names
     * @throws Exception if a repository is missing or fails to initialize
     */
    public static void main(String[] args) throws Exception {
        Set<Class<?>> expected = expectedRepositories(Path.of(args[0]));
        try (var context = new AnnotationConfigApplicationContext()) {
            enableModules(context);
            context.register(DatabaseConfiguration.class, SpringSecurityAuditorAware.class, PackagedRepositoryVerifier.class);
            Set<String> factories = new HashSet<>();
            context.addBeanFactoryPostProcessor(factory -> {
                for (String name : factory.getBeanDefinitionNames()) {
                    var definition = factory.getBeanDefinition(name);
                    if (JpaRepositoryFactoryBean.class.getName().equals(definition.getBeanClassName())) {
                        // CI always validates, even if a future runtime configuration changes the default.
                        definition.getPropertyValues().add("validateQueries", true);
                        factories.add(name);
                    }
                }
            });
            context.refresh();
            int queries = 0;
            for (String name : factories.stream().sorted().toList()) {
                context.getBean(name);
                var factory = context.getBean("&" + name, RepositoryFactoryInformation.class);
                expected.remove(factory.getRepositoryInformation().getRepositoryInterface());
                queries += factory.getQueryMethods().size();
            }
            if (!expected.isEmpty() || queries == 0) {
                throw new IllegalStateException("Verified %d query methods. Missing JPA repositories %s".formatted(queries, expected));
            }
            log.info("Verified {} JPA repositories with {} query methods", factories.size(), queries);
        }
    }

    private static Set<Class<?>> expectedRepositories(Path classes) throws Exception {
        Set<Class<?>> expected = new HashSet<>();
        try (var paths = Files.walk(classes)) {
            for (Path path : paths.filter(p -> p.toString().endsWith("Repository.class")).toList()) {
                String name = classes.relativize(path).toString().replace(File.separatorChar, '.');
                // Resolve each class from the WAR. A packaging omission must also fail the check.
                Class<?> type = Class.forName(name.substring(0, name.length() - ".class".length()), false, PackagedRepositoryVerifier.class.getClassLoader());
                if (type.isInterface() && Repository.class.isAssignableFrom(type) && !type.isAnnotationPresent(NoRepositoryBean.class)
                        && !LdapRepository.class.isAssignableFrom(type)) {
                    expected.add(type);
                }
            }
        }
        if (expected.isEmpty()) {
            throw new IllegalStateException("No repositories found in " + classes);
        }
        return expected;
    }

    private static void enableModules(AnnotationConfigApplicationContext context) {
        context.getEnvironment().setActiveProfiles("prod", "core", "localci", "localvc", "artemis");
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("modules",
                        Map.ofEntries(Map.entry(Constants.ATLAS_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.DEIMOS_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.EXAM_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.FILEUPLOAD_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.HYPERION_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.IRIS_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.LECTURE_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.LTI_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.MODELING_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.PASSKEY_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.PLAGIARISM_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.TEXT_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.TUTORIAL_GROUP_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.WEAVIATE_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.LDAP_ENABLED_PROPERTY_NAME, false))));
    }

    // Only the Hibernate metamodel is needed. Avoid connections, schema changes and application entity listeners.
    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory() {
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:no-database-required"));
        factory.setPackagesToScan("de.tum.cit.aet.artemis");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect", "hibernate.boot.allow_jdbc_metadata_access", false,
                "hibernate.hbm2ddl.auto", "none", "hibernate.jpa_callbacks.enabled", false, "jakarta.persistence.validation.mode", "none", "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy", "hibernate.implicit_naming_strategy",
                "org.springframework.boot.hibernate.SpringImplicitNamingStrategy"));
        return factory;
    }
}
