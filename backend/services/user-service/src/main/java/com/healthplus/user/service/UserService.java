package com.healthplus.user.service;

import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.AdminUpdateUserRequest;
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

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(UserService.class);

    private final UserProfileRepository repository;
    private final IssuedCidRepository issuedCids;
    private final NetIdLinks netIdLinks;

    public UserService(UserProfileRepository repository, IssuedCidRepository issuedCids, NetIdLinks netIdLinks) {
        this.repository = repository;
        this.issuedCids = issuedCids;
        this.netIdLinks = netIdLinks;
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
        return search(query, status, null, null, page, size);
    }

    /**
     * Admin list. [query] matches email, name, CID, Net ID or mobile; [status] null = any. [ids] / [netIds] (either
     * may be null) keep only those users, by id or Net ID: one shop's owner and staff; both empty = nobody.
     */
    @Transactional(readOnly = true)
    public PageResult<UserView> search(String query, UserProfile.Status status, java.util.Collection<Long> ids,
                                       java.util.Collection<String> netIds, int page, int size) {
        var pageable = PageRequest.of(Math.max(page - 1, 0), Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        org.springframework.data.jpa.domain.Specification<UserProfile> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<javax.persistence.criteria.Predicate>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (ids != null || netIds != null) {
                var members = new java.util.ArrayList<javax.persistence.criteria.Predicate>();
                if (ids != null && !ids.isEmpty()) members.add(root.get("id").in(ids));
                if (netIds != null && !netIds.isEmpty()) {
                    members.add(cb.lower(root.get("netId")).in(netIds.stream().map(String::toLowerCase).toList()));
                }
                predicates.add(members.isEmpty() ? cb.disjunction() : cb.or(members.toArray(new javax.persistence.criteria.Predicate[0])));
            }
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

    /**
     * Admin edit (see {@link AdminUpdateUserRequest}). A new Net ID is checked here, then changed for sign-in and the
     * shop staff records linked to it before this profile is saved; if saving fails after that, those are put back.
     */
    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#id")
    public UserView adminUpdate(long id, AdminUpdateUserRequest r, String byUserId) {
        var user = repository.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        if (r.displayName() != null) {
            if (r.displayName().isBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "Name is required");
            user.setDisplayName(r.displayName().trim());
        }
        if (r.mobile() != null) user.setMobile(r.mobile());
        if (r.gender() != null) user.setGender(UserProfile.Gender.valueOf(r.gender()));
        if (r.birthday() != null) user.setBirthday(r.birthday());
        if (r.job() != null) user.setJob(r.job().isBlank() ? null : r.job().trim());
        if (r.locale() != null) user.setLocale(r.locale());

        String oldNetId = user.getNetId();
        String newNetId = r.netId() == null ? null : r.netId().toLowerCase();
        boolean renaming = newNetId != null && !newNetId.equalsIgnoreCase(oldNetId == null ? "" : oldNetId);
        if (renaming) {
            if (user.getCid() == null || oldNetId == null) {
                throw ApiException.badRequest("NOT_APP_USER", "Only app users have a Net ID");
            }
            if (repository.existsByNetIdIgnoreCaseAndIdNot(newNetId, id)) {
                throw ApiException.conflict("NET_ID_TAKEN", "This Net ID is already in use");
            }
            netIdLinks.rename(id, oldNetId, newNetId);
            user.setNetId(newNetId);
            try {
                repository.saveAndFlush(user);
            } catch (RuntimeException e) {
                undoRename(id, newNetId, oldNetId);
                throw e;
            }
        }
        log.info("User {} edited by admin {}{}", id, byUserId,
                renaming ? " (Net ID " + oldNetId + " -> " + newNetId + ")" : "");
        return UserView.of(user);
    }

    private void undoRename(long id, String from, String to) {
        try {
            netIdLinks.rename(id, from, to);
        } catch (RuntimeException undo) {
            log.error("Could not put Net ID '{}' of user {} back after a failed save", to, id, undo);
        }
    }

    @Transactional(readOnly = true)
    public com.healthplus.user.api.UserDtos.UserStatsView stats(java.time.Instant from, java.time.Instant to) {
        long total = repository.count();
        long active = repository.countByStatus(UserProfile.Status.ACTIVE);
        long inactive = repository.countByStatus(UserProfile.Status.DISABLED);
        long created = from == null || to == null ? 0
                : repository.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(from, to);
        return new com.healthplus.user.api.UserDtos.UserStatsView(total, active, inactive, created);
    }

    @Transactional
    @CacheEvict(cacheNames = CACHE, key = "#id")
    public UserView updateStatus(long id, UserProfile.Status status) {
        var user = repository.findById(id).orElseThrow(() -> ApiException.notFound("User"));
        user.setStatus(status);
        return UserView.of(user);
    }
}
