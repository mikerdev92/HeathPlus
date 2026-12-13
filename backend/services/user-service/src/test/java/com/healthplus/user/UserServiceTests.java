package com.healthplus.user;

import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.domain.IssuedCid;
import com.healthplus.user.domain.IssuedCidRepository;
import com.healthplus.user.service.IssuedCidService;
import com.healthplus.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class UserServiceTests {

    @Autowired
    UserService users;

    @Autowired
    IssuedCidService cidService;

    @Autowired
    IssuedCidRepository issuedCids;

    private static CreateUserRequest appUser(String cid, String netId) {
        return new CreateUserRequest(null, "Wang Wei", "zh-CN", cid, netId, "19912345678", "MALE",
                LocalDate.of(1990, 5, 1), "Engineer");
    }

    @Test
    void createsAndFindsStaffUser() {
        var created = users.create(CreateUserRequest.staff("Alice@Example.com", "Alice", "zh-CN"));

        assertThat(created.email()).isEqualTo("alice@example.com");
        assertThat(users.get(created.id()).locale()).isEqualTo("zh-CN");
        assertThat(users.search("alice", 1, 20).total()).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateEmail() {
        users.create(CreateUserRequest.staff("bob@example.com", "Bob", "en"));

        assertThatThrownBy(() -> users.create(CreateUserRequest.staff("BOB@example.com", "Bob 2", "en")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void registersAppUserWithIssuedCidOnlyOnce() {
        cidService.issue(List.of("c1000001"));

        var created = users.create(appUser("C1000001", "wangwei"));

        assertThat(created.cid()).isEqualTo("C1000001");
        assertThat(created.netId()).isEqualTo("wangwei");
        assertThat(created.birthday()).isEqualTo(LocalDate.of(1990, 5, 1));
        assertThat(issuedCids.findById("C1000001")).get()
                .extracting(IssuedCid::getStatus).isEqualTo(IssuedCid.Status.REGISTERED);

        assertThatThrownBy(() -> users.create(appUser("C1000001", "someoneelse")))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("CID_ALREADY_REGISTERED");
    }

    @Test
    void rejectsCidThatWasNotIssued() {
        assertThatThrownBy(() -> users.create(appUser("NOTISSUED1", "netid1")))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("CID_NOT_ISSUED");
    }

    @Test
    void rejectsTakenNetId() {
        cidService.issue(List.of("C2000001", "C2000002"));
        users.create(appUser("C2000001", "sameid"));

        assertThatThrownBy(() -> users.create(appUser("C2000002", "SameId")))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("NET_ID_TAKEN");
    }

    @Test
    void issuingSkipsExistingCids() {
        cidService.issue(List.of("C3000001"));

        var result = cidService.issue(List.of("c3000001", "C3000002"));

        assertThat(result.issued()).isEqualTo(1);
        assertThat(result.skipped()).containsExactly("C3000001");
    }
}
