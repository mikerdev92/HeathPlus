package com.healthplus.user.service;

import com.healthplus.common.api.PageResult;
import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.api.UserDtos.UpdateUserRequest;
import com.healthplus.user.api.UserDtos.UserView;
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

    public UserService(UserProfileRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public UserView create(CreateUserRequest request) {
        if (repository.existsByEmailIgnoreCase(request.email())) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email already registered");
        }
        var saved = repository.save(new UserProfile(request.email().toLowerCase(), request.displayName(), request.locale()));
        return UserView.of(saved);
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CACHE, key = "#id")
    public UserView get(long id) {
        return repository.findById(id).map(UserView::of).orElseThrow(() -> ApiException.notFound("User"));
    }

    @Transactional(readOnly = true)
    public PageResult<UserView> search(String query, int page, int size) {
        var pageable = PageRequest.of(Math.max(page - 1, 0), Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        var result = (query == null || query.isBlank())
                ? repository.findAll(pageable)
                : repository.findByEmailContainingIgnoreCaseOrDisplayNameContainingIgnoreCase(query, query, pageable);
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
