package com.healthplus.user.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByCid(String cid);

    boolean existsByNetIdIgnoreCase(String netId);

    Page<UserProfile> findByEmailContainingIgnoreCaseOrDisplayNameContainingIgnoreCaseOrCidContainingIgnoreCaseOrNetIdContainingIgnoreCaseOrMobileContaining(
            String email, String displayName, String cid, String netId, String mobile, Pageable pageable);
}
