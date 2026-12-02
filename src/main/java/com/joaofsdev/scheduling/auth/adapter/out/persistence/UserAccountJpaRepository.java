package com.joaofsdev.scheduling.auth.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface UserAccountJpaRepository extends JpaRepository<UserAccountJpaEntity, UUID> {

    /** lower(email) matches the expression of the unique index user_account_email_uk, so the index is used. */
    @Query("select u from UserAccountJpaEntity u where lower(u.email) = :email")
    Optional<UserAccountJpaEntity> findByNormalizedEmail(@Param("email") String normalizedEmail);
}
