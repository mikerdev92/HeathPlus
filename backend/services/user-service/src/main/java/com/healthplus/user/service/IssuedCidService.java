package com.healthplus.user.service;

import com.healthplus.common.api.PageResult;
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

    @Transactional(readOnly = true)
    public PageResult<IssuedCidView> search(String query, IssuedCid.Status status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page - 1, 0), Math.min(Math.max(size, 1), 100), Sort.by("issuedAt").descending());
        var result = status != null ? repository.findByStatus(status, pageable)
                : (query == null || query.isBlank()) ? repository.findAll(pageable)
                : repository.findByCidContainingIgnoreCase(query.trim(), pageable);
        return new PageResult<>(result.map(IssuedCidView::of).getContent(), result.getTotalElements(), page, pageable.getPageSize());
    }
}
