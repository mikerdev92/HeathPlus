package com.healthplus.user;

import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class UserServiceTests {

    @Autowired
    UserService users;

    @Test
    void createsAndFindsUser() {
        var created = users.create(new CreateUserRequest("Alice@Example.com", "Alice", "zh-CN"));

        assertThat(created.email()).isEqualTo("alice@example.com");
        assertThat(users.get(created.id()).locale()).isEqualTo("zh-CN");
        assertThat(users.search("alice", 1, 20).total()).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateEmail() {
        users.create(new CreateUserRequest("bob@example.com", "Bob", "en"));

        assertThatThrownBy(() -> users.create(new CreateUserRequest("BOB@example.com", "Bob 2", "en")))
                .isInstanceOf(ApiException.class);
    }
}
