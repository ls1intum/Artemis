package de.tum.cit.aet.artemis.account.domain;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;

import de.tum.cit.aet.artemis.core.domain.AggregateRoot;
import de.tum.cit.aet.artemis.core.security.Role;

/**
 * An authority (a security role) used by Spring Security.
 */
@Entity
@Table(name = "jhi_authority")
@AggregateRoot("Reference data.")
public class Authority implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final Authority SUPER_ADMIN_AUTHORITY = new Authority(Role.SUPER_ADMIN.getAuthority());

    public static final Authority ADMIN_AUTHORITY = new Authority(Role.ADMIN.getAuthority());

    public static final Authority USER_AUTHORITY = new Authority(Role.STUDENT.getAuthority());

    @Size(max = 50)
    @Id
    @Column(length = 50)
    private String name;

    public Authority() {
        // empty constructor would not be available otherwise
    }

    /**
     * @param name the authority name, for example {@code ROLE_USER}
     */
    public Authority(String name) {
        setName(name);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null || getClass() != obj.getClass()) {
            return false;
        }

        Authority authority = (Authority) obj;

        return Objects.equals(name, authority.name);
    }

    @Override
    public int hashCode() {
        return name != null ? name.hashCode() : 0;
    }

    @Override
    public String toString() {
        return "Authority{" + "name='" + name + '\'' + "}";
    }
}
