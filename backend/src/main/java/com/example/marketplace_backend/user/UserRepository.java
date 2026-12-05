package com.example.marketplace_backend.user;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.id=:id")
    Optional<User> findForShare(@Param("id") Long id);
    boolean existsByAvatarFileId(Long fileId);
    Optional<User> findByUsernameIgnoreCase(String username);
    boolean existsByUsernameIgnoreCase(String username);
    boolean existsByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForUpdate(@Param("id") Long id);

    @Query("select u from User u where lower(u.username) like lower(:term) escape '!' "
            + "or lower(u.email) like lower(:term) escape '!' or lower(u.nickname) like lower(:term) escape '!'")
    Page<User> search(@Param("term") String term, Pageable pageable);
}
