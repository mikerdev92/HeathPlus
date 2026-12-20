package com.healthplus.user;

import com.healthplus.common.error.ApiException;
import com.healthplus.user.api.UserDtos.AdminUpdateUserRequest;
import com.healthplus.user.api.UserDtos.CreateUserRequest;
import com.healthplus.user.api.UserDtos.UserView;
import com.healthplus.user.service.IssuedCidService;
import com.healthplus.user.service.NetIdLinks;
import com.healthplus.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
class AdminUserEditTests {

    @Autowired UserService users;
    @Autowired IssuedCidService cids;
    /** Stands in for auth-service and shops-service. */
    @MockBean NetIdLinks links;

    private static final AtomicInteger next = new AtomicInteger(7000001);

    private UserView appUser(String netId) {
        String cid = "E" + next.getAndIncrement();
        cids.issue(List.of(cid));
        return users.create(new CreateUserRequest(null, "Zhang Min", "zh-CN", cid, netId, "19912345678", "FEMALE",
                LocalDate.of(1991, 2, 3), "Pharmacist"));
    }

    private static AdminUpdateUserRequest netId(String netId) {
        return new AdminUpdateUserRequest(null, null, null, null, null, null, netId);
    }

    @Test
    void editsProfileFieldsAndKeepsTheRest() {
        var u = appUser("edit01");

        var edited = users.adminUpdate(u.id(), new AdminUpdateUserRequest(" Zhang Li ", "19787654321", "MALE",
                LocalDate.of(1988, 8, 8), "", "en", null), "1");

        assertThat(edited.displayName()).isEqualTo("Zhang Li");
        assertThat(edited.mobile()).isEqualTo("19787654321");
        assertThat(edited.gender()).isEqualTo("MALE");
        assertThat(edited.birthday()).isEqualTo(LocalDate.of(1988, 8, 8));
        assertThat(edited.job()).isNull(); // empty clears
        assertThat(edited.locale()).isEqualTo("en");
        assertThat(edited.netId()).isEqualTo("edit01");
        assertThat(users.get(u.id()).displayName()).isEqualTo("Zhang Li"); // cache evicted
        verify(links, never()).rename(anyLong(), anyString(), anyString());
    }

    @Test
    void changingNetIdUpdatesSignInAndStaffLinksFirst() {
        var u = appUser("rename01");

        var edited = users.adminUpdate(u.id(), netId("Renamed01"), "1");

        verify(links).rename(u.id(), "rename01", "renamed01");
        assertThat(edited.netId()).isEqualTo("renamed01");
        assertThat(users.search("renamed01", 1, 20).total()).isEqualTo(1);
    }

    @Test
    void sameNetIdInOtherCaseIsNoChange() {
        var u = appUser("same01");
        users.adminUpdate(u.id(), netId("SAME01"), "1");
        verify(links, never()).rename(anyLong(), anyString(), anyString());
    }

    @Test
    void netIdOfAnotherUserIsRefusedBeforeAnythingChanges() {
        appUser("taken01");
        var u = appUser("mine01");

        assertThatThrownBy(() -> users.adminUpdate(u.id(), netId("TAKEN01"), "1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("NET_ID_TAKEN"));
        verify(links, never()).rename(anyLong(), anyString(), anyString());
        assertThat(users.get(u.id()).netId()).isEqualTo("mine01");
    }

    @Test
    void whenAnotherServiceFailsNothingIsSaved() {
        var u = appUser("fail01");
        doThrow(new ApiException(503, "SERVICE_UNAVAILABLE", "down")).when(links).rename(u.id(), "fail01", "fail02");

        assertThatThrownBy(() -> users.adminUpdate(u.id(),
                new AdminUpdateUserRequest("Changed", null, null, null, null, null, "fail02"), "1"))
                .isInstanceOf(ApiException.class);
        var after = users.get(u.id());
        assertThat(after.netId()).isEqualTo("fail01");
        assertThat(after.displayName()).isEqualTo("Zhang Min");
    }

    @Test
    void staffAccountsHaveNoNetId() {
        var staff = users.create(CreateUserRequest.staff("ops-edit@example.com", "Ops", "en"));
        assertThatThrownBy(() -> users.adminUpdate(staff.id(), netId("opsnet"), "1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("NOT_APP_USER"));
    }

    @Test
    void listCanKeepOnlyOneShopsPeople() {
        var owner = appUser("owner77");
        var staff = appUser("Staff77");
        appUser("other77");

        var page = users.search(null, null, List.of(owner.id()), List.of("STAFF77"), 1, 20);
        assertThat(page.items()).extracting(UserView::netId).containsExactlyInAnyOrder("owner77", "staff77");
        assertThat(users.search(null, null, List.of(), List.of(), 1, 20).total()).isZero();
        assertThat(staff.id()).isNotNull();
    }
}
