package de.tum.cit.aet.artemis.core.repository.base;

import java.util.Optional;

import jakarta.persistence.EntityManager;

import org.jspecify.annotations.NonNull;
import org.springframework.data.jpa.repository.support.JpaEntityInformation;
import org.springframework.data.jpa.repository.support.JpaEntityInformationSupport;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;

public class RepositoryImpl<T, ID> extends SimpleJpaRepository<T, ID> implements ArtemisJpaRepositoryCustom<T, ID> {

    private final JpaEntityInformation<T, ?> entityInformation;

    /**
     * Creates a new {@link SimpleJpaRepository} to manage objects of the given {@link JpaEntityInformation}.
     *
     * @param entityInformation the information of the entity
     * @param entityManager     the {@link EntityManager} to be used
     */
    public RepositoryImpl(JpaEntityInformation<T, ?> entityInformation, EntityManager entityManager) {
        super(entityInformation, entityManager);
        this.entityInformation = entityInformation;
    }

    /**
     * Creates a new {@link SimpleJpaRepository} to manage objects of the given domain type.
     *
     * @param domainClass   the class of the domain type to manage
     * @param entityManager the {@link EntityManager} to be used
     */
    public RepositoryImpl(Class<T> domainClass, EntityManager entityManager) {
        this(JpaEntityInformationSupport.getEntityInformation(domainClass, entityManager), entityManager);
    }

    /**
     * Get the entity if it exists or throw an EntityNotFoundException.
     *
     * @param <U>      the type or a subclass of the entity
     * @param optional the optional to get the entity from
     * @return the entity if it exists
     */
    @NonNull
    public <U extends T> U getValueElseThrow(Optional<U> optional) {
        return optional.orElseThrow(() -> new EntityNotFoundException(entityInformation.getEntityName()));
    }

    /**
     * Get the entity if it exists or throw an EntityNotFoundException.
     *
     * @param <U>      the type or a subclass of the entity
     * @param optional the optional to get the entity from
     * @param id       the id of the entity to find
     * @return the entity if it exists
     */
    @NonNull
    public <U extends T> U getValueElseThrow(Optional<U> optional, ID id) {
        return optional.orElseThrow(() -> new EntityNotFoundException(entityInformation.getEntityName(), String.valueOf(id)));
    }

    /**
     * Get the entity if it exists or throw an EntityNotFoundException.
     *
     * @param <U>      the type of the entity
     * @param optional the optional to get the entity from
     * @return the entity if it exists
     */
    @NonNull
    public <U> U getArbitraryValueElseThrow(Optional<U> optional) {
        return optional.orElseThrow(EntityNotFoundException::new);
    }

    /**
     * Get an arbitrary value if it exists or throw an EntityNotFoundException.
     *
     * @param <U>      the type of the entity
     * @param optional the optional to get the entity from
     * @param id       the id of the entity to find in string representation
     * @return the entity if it exists
     */
    public <U> U getArbitraryValueElseThrow(Optional<U> optional, String id) {
        return optional.orElseThrow(() -> new EntityNotFoundException("Entity with id " + id + " does not exist"));
    }

    /**
     * Find an entity by its id or throw an EntityNotFoundException if it does not exist.
     *
     * @param id the id of the entity to find
     * @return the entity with the given id
     */
    @NonNull
    public T findByIdElseThrow(ID id) {
        return getValueElseThrow(findById(id), id);
    }
}
