package com.healthplus.user.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface IssuedCidRepository extends JpaRepository<IssuedCid, String>, JpaSpecificationExecutor<IssuedCid> {


}
