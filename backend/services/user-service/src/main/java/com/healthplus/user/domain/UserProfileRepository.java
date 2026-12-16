package com.healthplus.user.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long>, JpaSpecificationExecutor<UserProfile> {

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByCid(String cid);

    boolean existsByNetIdIgnoreCase(String netId);

    boolean existsByNetIdIgnoreCaseAndIdNot(String netId, long id);

}
