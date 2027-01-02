package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.mapping.BasicValue;
import org.hibernate.mapping.Collection;
import org.hibernate.mapping.Column;
import org.hibernate.mapping.Component;
import org.hibernate.mapping.ForeignKey;
import org.hibernate.mapping.Table;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * Holds what the entities claim about their columns against the schema that the migrations produced.
 * <p>
 * {@code nullable = false}, {@code unique = true}, an owning {@code @OneToOne} and every association are statements about
 * the database, but Hibernate only acts on them when it creates the schema itself. Artemis creates it with Liquibase, so a
 * claim without a matching changeset stays unnoticed: Hibernate does not check it either, and the row that contradicts it
 * is stored.
 * <p>
 * The same goes for the length of a text, for primary keys and for indexes. This test also checks that every table has a primary key, that
 * every foreign key has an index and that no index repeats another one.
 *
 * @see EntityOwnershipDatabaseTest
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EntityMappingDatabaseTest extends AbstractSpringIntegrationIndependentTest {

    /** #15435 adds the index for this key together with the rule that the database deletes the session of a deleted post. */
    private static final Set<String> FOREIGN_KEYS_WITHOUT_AN_INDEX = Set.of("iris_session.post_id");

    /** #15496 replaces both tables by categories that a course defines once. Until then, a duplicate has no effect, because the entities read a set. */
    private static final Set<String> TABLES_WITHOUT_A_PRIMARY_KEY = Set.of("exercise_categories", "faq_category");

    /** The defaults of {@code @Column} and {@code @DiscriminatorColumn}. An entity that states the same length cannot be told apart from one that states none. */
    private static final Set<Long> DEFAULT_LENGTHS = Set.of(255L, 31L);

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Table> mappedTables = new ArrayList<>();

    /**
     * The tables of collections of plain values, such as the categories of an exercise. Hibernate derives a key over all their columns on
     * its own, which is not a claim that anybody made in an entity.
     */
    private final Set<Table> valueCollectionTables = new HashSet<>();

    private final Map<String, MigratedTable> migratedTables = new HashMap<>();

    /**
     * What the database enforces for one table, with all names in lower case.
     *
     * @param requiredColumns   the columns that are {@code NOT NULL}
     * @param columnSizes       the size of each column, for a text the number of characters that it holds
     * @param hasPrimaryKey     whether the table has a primary key
     * @param uniqueColumns     the column sets of the primary key and the unique indexes that cover all rows
     * @param foreignKeys       the foreign keys, as {@link #describe(Set, String)} writes them
     * @param foreignKeyColumns the first column of each foreign key, also of those that the entity maps as a plain id
     * @param indexes           the indexes that cover all rows
     */
    private record MigratedTable(Set<String> requiredColumns, Map<String, Integer> columnSizes, boolean hasPrimaryKey, Set<Set<String>> uniqueColumns, Set<String> foreignKeys,
            Set<String> foreignKeyColumns, List<Index> indexes) {
    }

    private record Index(String name, boolean unique, List<String> columns) {

        boolean startsWith(List<String> otherColumns) {
            return columns.size() >= otherColumns.size() && columns.subList(0, otherColumns.size()).equals(otherColumns);
        }
    }

    @BeforeAll
    void readMappingAndSchema() {
        readMappedTables();
        assertThat(mappedTables).as("the tables of the entities").hasSizeGreaterThan(100);
        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
            for (Table table : mappedTables) {
                migratedTables.put(nameOf(table), readMigratedTable(connection, nameOf(table)));
            }
            return null;
        });
    }

    @Test
    void everyRequiredColumnIsNotNullInTheDatabase() {
        Set<String> missing = new TreeSet<>();
        for (Table table : mappedTables) {
            for (Column column : table.getColumns()) {
                if (!column.isNullable() && !migrated(table).requiredColumns().contains(nameOf(column))) {
                    missing.add(nameOf(table) + "." + nameOf(column));
                }
            }
        }

        assertThat(missing).as("""
                The mapping requires these columns, and the database accepts a row without them. Fill in the missing \
                values and add the NOT NULL constraint in a Liquibase changelog, or declare the column as nullable.""").isEmpty();
    }

    @Test
    void everyTextColumnIsAsLongAsTheMappingStates() {
        Set<String> tooShort = new TreeSet<>();
        for (Table table : mappedTables) {
            for (Column column : table.getColumns()) {
                Long length = column.getLength();
                Integer size = migrated(table).columnSizes().get(nameOf(column));
                if (length != null && !DEFAULT_LENGTHS.contains(length) && size != null && size < length) {
                    tooShort.add(nameOf(table) + "." + nameOf(column) + ": " + size + " instead of " + length);
                }
            }
        }

        assertThat(tooShort).as("""
                The mapping allows longer texts in these columns than the database, which refuses them. Extend the column in a \
                Liquibase changelog, or state the shorter length in the entity.""").isEmpty();
    }

    @Test
    void everyTableHasAPrimaryKeyInTheDatabase() {
        Set<String> missing = mappedTables.stream().filter(table -> !migrated(table).hasPrimaryKey()).map(EntityMappingDatabaseTest::nameOf)
                .filter(table -> !TABLES_WITHOUT_A_PRIMARY_KEY.contains(table)).collect(Collectors.toCollection(TreeSet::new));

        assertThat(missing).as("""
                Without a primary key, these tables can store the same row twice. Add one in a Liquibase changelog. For the \
                table of a collection, it consists of the key of the owner and of the columns that identify an element.""").isEmpty();
    }

    @Test
    void everyUniqueColumnIsUniqueInTheDatabase() {
        Set<String> missing = new TreeSet<>();
        for (Table table : mappedTables) {
            if (valueCollectionTables.contains(table)) {
                continue;
            }
            uniqueColumnsOf(table).filter(columns -> !migrated(table).uniqueColumns().contains(columns)).forEach(columns -> missing.add(nameOf(table) + columns));
        }

        assertThat(missing).as("""
                The mapping says that no two rows share these values, and the database accepts two. An owning @OneToOne \
                says so as well: use @ManyToOne if several rows may point at the same one. Otherwise add the unique \
                constraint in a Liquibase changelog.""").isEmpty();
    }

    @Test
    void everyAssociationHasAForeignKeyInTheDatabase() {
        Set<String> missing = new TreeSet<>();
        for (Table table : mappedTables) {
            for (ForeignKey key : table.getForeignKeyCollection()) {
                if (key.isCreationEnabled() && key.isPhysicalConstraint() && !migrated(table).foreignKeys().contains(describe(key))) {
                    missing.add(nameOf(table) + describe(key));
                }
            }
        }

        assertThat(missing).as("""
                These associations have no foreign key, so the row they point at can disappear. Add the foreign key in a \
                Liquibase changelog, or state the reason with @ForeignKey(ConstraintMode.NO_CONSTRAINT).""").isEmpty();
    }

    /**
     * PostgreSQL does not create an index for a foreign key. Without one, it reads the whole table whenever a referenced row is deleted.
     */
    @Test
    void everyForeignKeyHasAnIndexInTheDatabase() {
        Set<String> missing = new TreeSet<>();
        for (Table table : mappedTables) {
            for (String column : migrated(table).foreignKeyColumns()) {
                if (migrated(table).indexes().stream().noneMatch(index -> index.startsWith(List.of(column)))) {
                    missing.add(nameOf(table) + "." + column);
                }
            }
        }
        missing.removeAll(FOREIGN_KEYS_WITHOUT_AN_INDEX);

        assertThat(missing).as("""
                No index starts with these foreign keys. Add one in a Liquibase changelog.""").isEmpty();
    }

    @Test
    void noIndexRepeatsTheStartOfAnotherOne() {
        Set<String> repeated = new TreeSet<>();
        for (Table table : mappedTables) {
            List<Index> indexes = migrated(table).indexes();
            for (Index index : indexes) {
                indexes.stream().filter(other -> !index.unique() && !other.equals(index) && other.startsWith(index.columns()))
                        .forEach(other -> repeated.add(nameOf(table) + "." + index.name() + " by " + other.name()));
            }
        }

        assertThat(repeated).as("""
                Another index starts with the same columns and serves the same queries, so these only cost time on every \
                write. Drop them in a Liquibase changelog.""").isEmpty();
    }

    /**
     * Reads the mapping the way Hibernate reads it to create a schema. The running session factory no longer knows the tables.
     */
    private void readMappedTables() {
        SessionFactoryImplementor sessionFactory = entityManagerFactory.unwrap(SessionFactoryImplementor.class);
        StandardServiceRegistryBuilder settings = new StandardServiceRegistryBuilder().applySetting(AvailableSettings.DIALECT, sessionFactory.getJdbcServices().getDialect())
                .applySetting(AvailableSettings.ALLOW_METADATA_ON_BOOT, false);
        for (String namingStrategy : List.of(AvailableSettings.PHYSICAL_NAMING_STRATEGY, AvailableSettings.IMPLICIT_NAMING_STRATEGY)) {
            Object configured = sessionFactory.getProperties().get(namingStrategy);
            if (configured != null) {
                settings.applySetting(namingStrategy, configured);
            }
        }
        StandardServiceRegistry registry = settings.build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            sessionFactory.getMetamodel().getManagedTypes().forEach(type -> sources.addAnnotatedClass(type.getJavaType()));
            Metadata metadata = sources.buildMetadata();
            metadata.collectTableMappings().stream().filter(Table::isPhysicalTable).forEach(mappedTables::add);
            metadata.getCollectionBindings().stream().filter(collection -> collection.getElement() instanceof BasicValue || collection.getElement() instanceof Component)
                    .map(Collection::getCollectionTable).forEach(valueCollectionTables::add);
        }
        finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private MigratedTable migrated(Table table) {
        return migratedTables.get(nameOf(table));
    }

    private static MigratedTable readMigratedTable(Connection connection, String table) throws SQLException {
        DatabaseMetaData database = connection.getMetaData();
        Set<String> requiredColumns = new HashSet<>();
        Map<String, Integer> columnSizes = new HashMap<>();
        try (ResultSet columns = database.getColumns(connection.getCatalog(), connection.getSchema(), table, null)) {
            while (columns.next()) {
                columnSizes.put(lower(columns.getString("COLUMN_NAME")), columns.getInt("COLUMN_SIZE"));
                if (columns.getInt("NULLABLE") == DatabaseMetaData.columnNoNulls) {
                    requiredColumns.add(lower(columns.getString("COLUMN_NAME")));
                }
            }
        }
        boolean hasPrimaryKey;
        try (ResultSet keyColumns = database.getPrimaryKeys(connection.getCatalog(), connection.getSchema(), table)) {
            hasPrimaryKey = keyColumns.next();
        }
        Map<String, Index> indexes = new HashMap<>();
        // the rows are ordered by index and by the position of the column in it
        try (ResultSet indexColumns = database.getIndexInfo(connection.getCatalog(), connection.getSchema(), table, false, true)) {
            while (indexColumns.next()) {
                String name = indexColumns.getString("INDEX_NAME");
                // an index with a condition does not cover all rows
                if (name != null && indexColumns.getString("FILTER_CONDITION") == null) {
                    boolean unique = !indexColumns.getBoolean("NON_UNIQUE");
                    // MySQL has no name for an expression
                    String column = Objects.requireNonNullElse(indexColumns.getString("COLUMN_NAME"), "(expression)");
                    indexes.computeIfAbsent(name, _ -> new Index(name, unique, new ArrayList<>())).columns().add(lower(column));
                }
            }
        }
        Set<Set<String>> uniqueColumns = indexes.values().stream().filter(Index::unique).map(index -> Set.copyOf(index.columns())).collect(Collectors.toSet());
        Map<String, Set<String>> keyColumns = new HashMap<>();
        Map<String, String> keyTargets = new HashMap<>();
        Set<String> foreignKeyColumns = new HashSet<>();
        try (ResultSet keys = database.getImportedKeys(connection.getCatalog(), connection.getSchema(), table)) {
            while (keys.next()) {
                keyColumns.computeIfAbsent(keys.getString("FK_NAME"), _ -> new TreeSet<>()).add(lower(keys.getString("FKCOLUMN_NAME")));
                keyTargets.put(keys.getString("FK_NAME"), lower(keys.getString("PKTABLE_NAME")));
                if (keys.getShort("KEY_SEQ") == 1) {
                    foreignKeyColumns.add(lower(keys.getString("FKCOLUMN_NAME")));
                }
            }
        }
        Set<String> foreignKeys = keyColumns.entrySet().stream().map(key -> describe(key.getValue(), keyTargets.get(key.getKey()))).collect(Collectors.toSet());
        return new MigratedTable(requiredColumns, columnSizes, hasPrimaryKey, uniqueColumns, foreignKeys, foreignKeyColumns, List.copyOf(indexes.values()));
    }

    private static Stream<Set<String>> uniqueColumnsOf(Table table) {
        Stream<Set<String>> singleColumns = table.getColumns().stream().filter(Column::isUnique).map(column -> Set.of(nameOf(column)));
        Stream<Set<String>> uniqueKeys = table.getUniqueKeys().values().stream()
                .map(key -> key.getColumns().stream().map(EntityMappingDatabaseTest::nameOf).collect(Collectors.toCollection(TreeSet::new)));
        return Stream.concat(singleColumns, uniqueKeys);
    }

    private static String describe(ForeignKey key) {
        return describe(key.getColumns().stream().map(EntityMappingDatabaseTest::nameOf).collect(Collectors.toCollection(TreeSet::new)), nameOf(key.getReferencedTable()));
    }

    private static String describe(Set<String> columns, String referencedTable) {
        return columns + " -> " + referencedTable;
    }

    private static String nameOf(Table table) {
        return lower(table.getName());
    }

    private static String nameOf(Column column) {
        return lower(column.getName());
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
