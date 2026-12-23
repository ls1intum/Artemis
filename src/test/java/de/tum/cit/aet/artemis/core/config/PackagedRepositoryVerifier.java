package de.tum.cit.aet.artemis.core.config;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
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
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.ldap.repository.LdapRepository;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.RepositoryDefinition;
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
        Set<String> expected = expectedRepositories(Path.of(args[0]));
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
                expected.remove(factory.getRepositoryInformation().getRepositoryInterface().getName());
                queries += factory.getQueryMethods().size();
            }
            if (!expected.isEmpty() || queries == 0) {
                throw new IllegalStateException("Verified %d query methods. Missing JPA repositories %s".formatted(queries, expected));
            }
            log.info("Verified {} JPA repositories with {} query methods", factories.size(), queries);
        }
    }

    private static Set<String> expectedRepositories(Path classes) throws IOException {
        // Spring resolves composed annotations through the metadata reader's class loader. Keep this
        // fallback isolated from the application context so only packaged classes can satisfy verification.
        try (var loader = new URLClassLoader(new URL[] { classes.toUri().toURL() }, PackagedRepositoryVerifier.class.getClassLoader())) {
            return scanRepositories(classes, loader);
        }
    }

    static Set<String> scanRepositories(Path classes, ClassLoader loader) throws IOException {
        // Follow application interfaces in the compilation output even if a whole hierarchy is absent from the WAR.
        // Resolve external superinterfaces from the packaged libraries. Never load a compiled application class into Spring.
        var readers = new SimpleMetadataReaderFactory(loader) {

            @Override
            public MetadataReader getMetadataReader(String className) throws IOException {
                Path file = classes.resolve(className.replace('.', File.separatorChar) + ".class");
                return Files.isRegularFile(file) ? getMetadataReader(new FileSystemResource(file)) : super.getMetadataReader(className);
            }
        };
        var repository = new AssignableTypeFilter(Repository.class);
        var definition = new AnnotationTypeFilter(RepositoryDefinition.class);
        var noRepositoryBean = new AnnotationTypeFilter(NoRepositoryBean.class);
        var ldap = new AssignableTypeFilter(LdapRepository.class);
        Set<String> expected = new HashSet<>();
        Set<String> resolved = new HashSet<>();
        try (var paths = Files.walk(classes)) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".class")).toList()) {
                var reader = readers.getMetadataReader(new FileSystemResource(path));
                var metadata = reader.getAnnotationMetadata();
                if (!metadata.isInterface() || metadata.isAnnotation()) {
                    continue;
                }
                // Spring's type filters treat an unreadable superinterface as a non-match. Fail before that can hide a repository.
                requireSuperinterfaces(reader, readers, resolved);
                if (!noRepositoryBean.match(reader, readers) && (repository.match(reader, readers) || definition.match(reader, readers)) && !ldap.match(reader, readers)) {
                    expected.add(metadata.getClassName());
                }
            }
        }
        if (expected.isEmpty()) {
            throw new IllegalStateException("No repositories found in " + classes);
        }
        return expected;
    }

    private static void requireSuperinterfaces(MetadataReader reader, MetadataReaderFactory readers, Set<String> resolved) throws IOException {
        for (String parent : reader.getClassMetadata().getInterfaceNames()) {
            if (resolved.add(parent)) {
                requireSuperinterfaces(readers.getMetadataReader(parent), readers, resolved);
            }
        }
    }

    private static void enableModules(AnnotationConfigApplicationContext context) {
        context.getEnvironment().setActiveProfiles("prod", "core", "localci", "localvc", "artemis");
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("modules",
                        Map.ofEntries(Map.entry(Constants.ATLAS_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.DEIMOS_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.EXAM_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.FILEUPLOAD_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.HYPERION_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.IRIS_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.LECTURE_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.LTI_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.METIS_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.MODELING_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.PASSKEY_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.PLAGIARISM_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.TEXT_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.TUTORIAL_GROUP_ENABLED_PROPERTY_NAME, true),
                                Map.entry(Constants.WEAVIATE_ENABLED_PROPERTY_NAME, true), Map.entry(Constants.LDAP_ENABLED_PROPERTY_NAME, false))));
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
