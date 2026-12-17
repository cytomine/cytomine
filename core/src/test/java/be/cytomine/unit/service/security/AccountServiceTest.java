package be.cytomine.unit.service.security;

import java.util.List;

import jakarta.ws.rs.core.Response;
import org.cytomine.common.exceptions.ErrorCode;
import org.cytomine.common.exceptions.UserManagementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.idm.UserRepresentation;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import be.cytomine.dto.Account;
import be.cytomine.repository.security.UserRepository;
import be.cytomine.service.security.AccountService;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class AccountServiceTest {

    private static final String REALM = "cytomine";

    @Mock
    private Keycloak keycloak;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RealmResource realmResource;

    @Mock
    private UsersResource usersResource;

    private AccountService accountService;

    @BeforeEach
    public void setUp() {
        accountService = new AccountService(keycloak, userRepository);
        ReflectionTestUtils.setField(accountService, "realm", REALM);
        ReflectionTestUtils.setField(accountService, "clientId", "core");
    }

    private Account account(String username) {
        return new Account(username, "Doe", "Jane", "password", "jane@example.com", true, false, "en", List.of("USER"));
    }

    @DisplayName("Refuse a username that belongs to an existing or deleted user without creating an IAM account")
    @Test
    public void createAccountShouldRejectUsernameOfExistingOrDeletedUser() {
        when(userRepository.existsByUsernameIgnoreCase("jane")).thenReturn(true);

        UserManagementException exception =
            assertThrows(UserManagementException.class, () -> accountService.createAccount(account("jane")));

        assertEquals(409, exception.code);
        assertEquals(ErrorCode.CORE_USERNAME_NOT_REUSABLE.toString(), exception.getMessage());
        verifyNoInteractions(keycloak);
    }

    @DisplayName("Report a conflict when the IAM already has an account with this username")
    @Test
    public void createAccountShouldReportIamConflict() {
        when(userRepository.existsByUsernameIgnoreCase("jane")).thenReturn(false);
        when(keycloak.realm(REALM)).thenReturn(realmResource);
        when(realmResource.users()).thenReturn(usersResource);
        when(usersResource.create(any(UserRepresentation.class))).thenReturn(Response.status(409).build());

        UserManagementException exception =
            assertThrows(UserManagementException.class, () -> accountService.createAccount(account("jane")));

        assertEquals(409, exception.code);
        assertEquals(ErrorCode.CORE_ACCOUNT_ALREADY_EXISTS.toString(), exception.getMessage());
    }

    @DisplayName("Remove the IAM account of a user that could not be saved")
    @Test
    public void deleteAfterFailedCreationShouldRemoveAccount() {
        UserRepresentation representation = new UserRepresentation();
        representation.setId("iam-id");
        when(keycloak.realm(REALM)).thenReturn(realmResource);
        when(realmResource.users()).thenReturn(usersResource);
        when(usersResource.searchByUsername("jane", true)).thenReturn(List.of(representation));

        accountService.deleteAfterFailedCreation("jane");

        verify(usersResource).delete("iam-id");
    }

    @DisplayName("Never fail when the IAM account to remove cannot be found")
    @Test
    public void deleteAfterFailedCreationShouldNotThrow() {
        when(keycloak.realm(REALM)).thenReturn(realmResource);
        when(realmResource.users()).thenReturn(usersResource);
        when(usersResource.searchByUsername("jane", true)).thenReturn(List.of());

        assertDoesNotThrow(() -> accountService.deleteAfterFailedCreation("jane"));
    }
}
