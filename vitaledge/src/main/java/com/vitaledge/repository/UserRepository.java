package com.vitaledge.repository;

import com.vitaledge.domain.user.User;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

public interface UserRepository extends JpaRepository<User, UUID> {

    @EntityGraph(attributePaths = "roles")
    Optional<User> findByEmail(String email);

    @EntityGraph(attributePaths = "roles")
    Optional<User> findWithRolesById(UUID id);

    /**
     * D-35: roles AND their permissions fetched for the authentication filter - the
     * principal now carries permission authorities, and a lazy permissions collection
     * outside a session would blow up with LazyInitializationException.
     */
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<User> findWithRolesAndPermissionsById(UUID id);

    /** D-21: verify-email looks the user up by the stored SHA-256 token hash. */
    Optional<User> findByVerificationTokenHash(String tokenHash);

    boolean existsByEmail(String email);
}