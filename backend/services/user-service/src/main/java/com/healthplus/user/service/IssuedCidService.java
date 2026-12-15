package com.healthplus.user.service;

import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.IssueCidsResult;
import com.healthplus.user.api.UserDtos.IssuedCidView;
import com.healthplus.user.domain.IssuedCid;
import com.healthplus.user.domain.IssuedCidRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Operators issue CIDs; app users can only register with one of these. */
@Service
public class IssuedCidService {

    private final IssuedCidRepository repository;

    public IssuedCidService(IssuedCidRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public IssueCidsResult issue(List<String> cids) {
        var unique = new LinkedHashSet<String>();
        cids.forEach(c -> unique.add(c.trim().toUpperCase()));
        var existing = repository.findAllById(unique).stream().map(IssuedCid::getCid).toList();
        var skipped = new ArrayList<>(existing);
        var fresh = unique.stream().filter(c -> !existing.contains(c)).map(IssuedCid::new).toList();
        repository.saveAll(fresh);
        return new IssueCidsResult(fresh.size(), skipped);
    }

    /** Revokes an unused CID (it can no longer register) or makes a revoked one available again. */
    @Transactional
    public IssuedCidView setStatus(String cid, IssuedCid.Status status) {
        var issued = repository.findById(cid.trim().toUpperCase()).orElseThrow(() -> ApiException.notFound("CID"));
        if (issued.getStatus() == IssuedCid.Status.REGISTERED) {
            throw ApiException.conflict("CID_REGISTERED", "This CID is already registered; disable the user instead");
        }
        if (status == IssuedCid.Status.REGISTERED) {
            throw ApiException.badRequest("VALIDATION_FAILED", "status must be AVAILABLE or REVOKED");
        }
        issued.setStatus(status);
        return IssuedCidView.of(issued);
    }

    @Transactional(readOnly = true)
    public PageResult<IssuedCidView> search(String query, IssuedCid.Status status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page - 1, 0), Math.min(Math.max(size, 1), 100), Sort.by("issuedAt").descending());
        org.springframework.data.jpa.domain.Specification<IssuedCid> spec = (root, cq, cb) -> {
            var predicates = new ArrayList<javax.persistence.criteria.Predicate>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (query != null && !query.isBlank()) predicates.add(cb.like(root.get("cid"), "%" + query.trim().toUpperCase().replace("%", "").replace("_", "") + "%"));
            return cb.and(predicates.toArray(new javax.persistence.criteria.Predicate[0]));
        };
        var result = repository.findAll(spec, pageable);
        return new PageResult<>(result.map(IssuedCidView::of).getContent(), result.getTotalElements(), page, pageable.getPageSize());
    }
}
