package com.healthplus.user.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IssuedCidRepository extends JpaRepository<IssuedCid, String> {

    Page<IssuedCid> findByCidContainingIgnoreCase(String cid, Pageable pageable);

    Page<IssuedCid> findByStatus(IssuedCid.Status status, Pageable pageable);
}
