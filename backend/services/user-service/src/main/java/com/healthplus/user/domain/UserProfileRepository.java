package com.healthplus.user.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long>, JpaSpecificationExecutor<UserProfile> {

    long countByStatus(UserProfile.Status status);

    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(java.time.Instant from, java.time.Instant to);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByCid(String cid);

    boolean existsByNetIdIgnoreCase(String netId);

    boolean existsByNetIdIgnoreCaseAndIdNot(String netId, long id);

}
