package com.healthplus.user.service;

import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.api.UserDtos.UpdateUserRequest;
import com.healthplus.user.api.UserDtos.UserView;
import com.healthplus.user.domain.IssuedCid;
import com.healthplus.user.domain.IssuedCidRepository;
import com.healthplus.user.domain.UserProfile;
import com.healthplus.user.domain.UserProfileRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    public static final String CACHE = "users";

    private final UserProfileRepository repository;
    private final IssuedCidRepository issuedCids;

    public UserService(UserProfileRepository repository, IssuedCidRepository issuedCids) {
        this.repository = repository;
        this.issuedCids = issuedCids;
    }

    @Transactional
    public UserView create(CreateUserRequest request) {
        return request.cid() != null ? createAppUser(request) : createStaff(request);
    }

    private UserView createStaff(CreateUserRequest request) {
        if (request.email() == null) {
            throw ApiException.badRequest("VALIDATION_FAILED", "email or cid is required");
        }
        if (repository.existsByEmailIgnoreCase(request.email())) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email already registered");
        }
        var saved = repository.save(new UserProfile(request.email().toLowerCase(), request.displayName(), request.locale()));
        return UserView.of(saved);
    }

    /** Registers an app user. The CID must have been issued by an operator and not used yet. */
    private UserView createAppUser(CreateUserRequest r) {
        if (r.netId() == null || r.mobile() == null || r.gender() == null || r.birthday() == null) {
            throw ApiException.badRequest("VALIDATION_FAILED", "netId, mobile, gender and birthday are required");
        }
        String cid = r.cid().toUpperCase();
        IssuedCid issued = issuedCids.findById(cid)
                .orElseThrow(() -> ApiException.badRequest("CID_NOT_ISSUED", "This CID has not been issued"));
        if (issued.getStatus() != IssuedCid.Status.AVAILABLE || repository.existsByCid(cid)) {
            throw ApiException.conflict("CID_ALREADY_REGISTERED", "An account already exists for this CID");
        }
        if (repository.existsByNetIdIgnoreCase(r.netId())) {
            throw ApiException.conflict("NET_ID_TAKEN", "This Net ID is already in use");
        }
        var saved = repository.save(UserProfile.appUser(cid, r.netId().toLowerCase(), r.displayName(), r.mobile(),
                UserProfile.Gender.valueOf(r.gender()), r.birthday(), r.job(), r.locale()));
        issued.markRegistered(saved.getId()); // @Version guards against two registrations racing for one CID
        return UserView.of(saved);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CACHE, key = "#id")
    public UserView get(long id) {
        return repository.findById(id).map(UserView::of).orElseThrow(() -> ApiException.notFound("User"));
    }

    @Transactional(readOnly = true)
    public PageResult<UserView> search(String query, int page, int size) {
        return search(query, null, page, size);
    }

    /** Admin list: [query] matches email, name, CID, Net ID or mobile; [status] null = any. */
    @Transactional(readOnly = true)
    public PageResult<UserView> search(String query, UserProfile.Status status, int page, int size) {
        var pageable = PageRequest.of(Math.max(page - 1, 0), Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        org.springframework.data.jpa.domain.Specification<UserProfile> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<javax.persistence.criteria.Predicate>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (query != null && !query.isBlank()) {
                var like = "%" + query.trim().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("email")), like, '\\'),
                        cb.like(cb.lower(root.get("displayName")), like, '\\'),
                        cb.like(cb.lower(root.get("cid")), like, '\\'),
                        cb.like(cb.lower(root.get("netId")), like, '\\'),
                        cb.like(root.get("mobile"), like, '\\')));
            }
            return cb.and(predicates.toArray(new javax.persistence.criteria.Predicate[0]));
        };
        var result = repository.findAll(spec, pageable);
        return new PageResult<>(result.map(UserView::of).getContent(), result.getTotalElements(), page, pageable.getPageSize());
    }

    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#id")
    public UserView update(long id, UpdateUserRequest request) {
        var user = repository.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        if (request.displayName() != null) {
            user.setDisplayName(request.displayName());
        }
        if (request.locale() != null) {
            user.setLocale(request.locale());
        }
        if (request.mobile() != null) {
            user.setMobile(request.mobile());
        }
        if (request.job() != null) {
            user.setJob(request.job());
        }
        return UserView.of(user);
    }

    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#id")
    public UserView updateStatus(long id, UserProfile.Status status) {
        var user = repository.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        user.setStatus(status);
        return UserView.of(user);
    }
}
