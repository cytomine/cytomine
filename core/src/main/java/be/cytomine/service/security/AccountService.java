package be.cytomine.service.security;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import io.jsonwebtoken.lang.Strings;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.ServerErrorException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cytomine.common.exceptions.Error;
import org.cytomine.common.exceptions.ErrorCode;
import org.cytomine.common.exceptions.UserManagementException;
import org.keycloak.admin.client.CreatedResponseUtil;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RoleScopeResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.cytomine.dto.Account;
import be.cytomine.repository.security.UserRepository;
import be.cytomine.service.utils.Validation;
import be.cytomine.service.utils.ValidationFor;

import static be.cytomine.service.utils.IamRepresentationUtil.getAccountRepresentation;
import static be.cytomine.service.utils.IamRepresentationUtil.setCustomAttributes;
import static be.cytomine.service.utils.IamRepresentationUtil.setPermanentPassword;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class AccountService {

    private static final String ADMIN_ROLE = "ADMIN";
    private static final String REALM_MANAGEMENT_CLIENT_ID = "realm-management";
    private static final String IMPERSONATION_ROLE = "impersonation";

    private final Keycloak keycloak;

    private final UserRepository userRepository;

    @Value("${keycloak-client.target.client-id}")
    private String clientId;

    @Value("${keycloak-client.target.realm}")
    private String realm;

    private static void deletePartiallyCreatedAccount(
        UsersResource usersResource,
        UserRepresentation user
    ) {
        UserRepresentation badAccount =
            usersResource.searchByUsername(user.getUsername(), true).get(0);
        usersResource.delete(badAccount.getId());
    }

    public String createAccount(Account account) throws UserManagementException {

        log.info("Creating account for user {}", account.username());
        // validate account
        Validation validation = validateAccount(account, ValidationFor.CREATE);
        if (!validation.ok()) {
            throw new UserManagementException("account data is invalid", 400);
        }
        if (userRepository.existsByUsernameIgnoreCase(account.username())) {
            log.warn("Account {} not created: username belongs to an existing or deleted user", account.username());
            throw new UserManagementException(
                ErrorCode.CORE_USERNAME_NOT_REUSABLE.toString(),
                HttpStatus.CONFLICT.value()
            );
        }

        UserRepresentation user = getAccountRepresentation(account);
        // Get realm
        RealmResource realmResource = keycloak.realm(realm);

        UsersResource usersResource;
        Response response;
        try {
            usersResource = realmResource.users();
            response = usersResource.create(user);
            log.info("created account for user {} in IAM", account.username());
        } catch (ServerErrorException e) {
            throw new UserManagementException(ErrorCode.CORE_IAM_UNKNOWN_CREATE_ERROR.toString(), 500);
        }

        // in case account wasn't successfully created in IAM
        if (response.getStatus() == 404) {
            log.error("Realm {} not found", realm);
            throw new UserManagementException(ErrorCode.CORE_REALM_NOT_FOUND.toString(), 500);
        } else if (response.getStatus() == 409) {
            log.error("Account {} already exists", account.username());
            throw new UserManagementException(
                ErrorCode.CORE_ACCOUNT_ALREADY_EXISTS.toString(),
                HttpStatus.CONFLICT.value()
            );
        } else if (response.getStatus() != 201) {
            log.error(
                "Failed to create account {} for [{}] from IAM", account.username(),
                response.getStatusInfo().getReasonPhrase()
            );
            throw new UserManagementException(ErrorCode.CORE_IAM_UNKNOWN_CREATE_ERROR.toString(), 500);
        }
        String createdId = CreatedResponseUtil.getCreatedId(response);

        // Get client
        ClientRepresentation client = getClientRepresentation(realmResource, usersResource, user);

        List<RoleRepresentation> listOfRoles =
            getRoleRepresentations(account, realmResource, client, usersResource, user);

        // Assign client level roles to user
        try {
            UserResource userResource = usersResource.get(createdId);
            userResource.roles().clientLevel(client.getId()).add(listOfRoles);
            log.info("assigned roles for user {}", account.username());
            syncRealmManagementImpersonationRole(
                realmResource,
                userResource,
                account.username(),
                account.roles().contains(ADMIN_ROLE)
            );
        } catch (WebApplicationException | UserManagementException e) {
            log.error("failed to assign roles to account {}, rolling back IAM account", account.username(), e);
            usersResource.delete(createdId);
            throw new UserManagementException(
                ErrorCode.CORE_ROLES_NOT_ASSIGNED_TO_ACCOUNT.toString(),
                HttpStatus.INTERNAL_SERVER_ERROR.value()
            );

        }
        log.info("Created account for user {} successfully", account.username());
        return createdId;
    }

    private List<RoleRepresentation> getRoleRepresentations(
        Account account,
        RealmResource realmResource,
        ClientRepresentation client,
        UsersResource usersResource,
        UserRepresentation user
    ) {
        log.info("Retrieving roles for user {}", account.username());
        List<RoleRepresentation> listOfRoles;
        try {
            // Get client level roles (requires view-clients roles in IAM)
            listOfRoles = account.roles().stream()
                .map(role -> realmResource.clients()
                    .get(client.getId())
                    .roles()
                    .get(role)
                    .toRepresentation())
                .collect(Collectors.toList());
        } catch (NotFoundException e) {
            log.error(
                "roles {} not found and deleting partially created account",
                account.roles()
            );
            deletePartiallyCreatedAccount(usersResource, user);
            throw new UserManagementException(400, ErrorCode.CORE_INVALID_ROLES);
        }
        log.info("Retrieved roles for user {}", account.username());
        return listOfRoles;
    }

    private ClientRepresentation getClientRepresentation(
        RealmResource realmResource,
        UsersResource usersResource,
        UserRepresentation user
    ) {
        log.info("Retrieving clients");
        ClientRepresentation client;
        try {
            client = realmResource.clients().findByClientId(clientId).get(0);
        } catch (IndexOutOfBoundsException e) {
            log.error("client {} not found and deleting partially created account", clientId);
            deletePartiallyCreatedAccount(usersResource, user);
            throw new UserManagementException(500, ErrorCode.CORE_INVALID_CLIENT);
        }
        log.info("Retrieved client {}", client.getClientId());
        return client;
    }

    private ClientRepresentation getClientRepresentation() {
        ClientRepresentation client;
        try {
            client = keycloak.realm(realm).clients().findByClientId(clientId).get(0);
        } catch (IndexOutOfBoundsException e) {
            log.error("client {} not found and deleting partially created account", clientId);
            throw new UserManagementException(500, ErrorCode.CORE_INVALID_CLIENT);
        }
        return client;
    }

    public void update(Account account) {
        log.info("Updating account {}", account);
        // validate account
        Validation validation = validateAccount(account, ValidationFor.UPDATE);
        if (!validation.ok()) {
            throw new UserManagementException("account data is invalid", 400);
        }

        UsersResource users = keycloak.realm(realm).users();
        UserRepresentation userRepresentation = null;
        try {
            userRepresentation = users.searchByUsername(account.username(), true).get(0);

            userRepresentation.setFirstName(account.firstName());
            userRepresentation.setLastName(account.lastName());
            userRepresentation.setEmail(account.email());
            userRepresentation.setUsername(account.username());

            setCustomAttributes(account, userRepresentation);

            // Set password credential
            if (Objects.nonNull(account.password())) {
                userRepresentation.setCredentials(setPermanentPassword(account));
            }

            // update account in IAM
            users.get(userRepresentation.getId()).update(userRepresentation);


        } catch (NotFoundException e) {
            // create the account if it doesn't exist in IAM
            log.info("account {} not found in IAM", account.username());
        } catch (BadRequestException e) {
            log.error(
                "IAM doesn't allow the update of username {} with error {}",
                account.username(),
                e.getMessage()
            );
            throw new UserManagementException(
                ErrorCode.CORE_USERNAME_UPDATE_NOT_ALLOWED.toString(),
                HttpStatus.BAD_REQUEST.value()
            );
        }

        ClientRepresentation clientRepresentation = getClientRepresentation();
        updateAccountClientLevelRoles(account, users, clientRepresentation, userRepresentation);

        log.info("account updated successfully");
    }


    private void updateAccountClientLevelRoles(
        Account account, UsersResource users,
        ClientRepresentation client,
        UserRepresentation userRepresentation
    ) {
        log.info("updating account client level roles to {}", account.username());
        try {
            UserResource userResource = users.get(userRepresentation.getId());
            List<RoleRepresentation> listOfRoles = getAccountRoleRepresentations(account, client);
            List<RoleRepresentation> allRoles =
                userResource.roles().clientLevel(client.getId()).listAll();
            userResource.roles().clientLevel(client.getId()).remove(allRoles);

            if (listOfRoles.isEmpty()) {
                account.roles().clear();
            } else {
                userResource.roles().clientLevel(client.getId()).add(listOfRoles);
            }
            syncRealmManagementImpersonationRole(
                keycloak.realm(realm),
                userResource,
                account.username(),
                account.roles().contains(ADMIN_ROLE)
            );

        } catch (WebApplicationException e) {
            log.error("failed to assign roles to account {}", account.username(), e);
            throw new UserManagementException(
                500,
                ErrorCode.CORE_ROLES_NOT_ASSIGNED_TO_ACCOUNT
            );
        }
    }

    private List<RoleRepresentation> getAccountRoleRepresentations(
        Account account,
        ClientRepresentation client
    ) {
        log.info("getting account client level roles to {}", account.username());
        List<RoleRepresentation> listOfRoles;
        try {
            // Get client level roles (requires view-clients roles in IAM)
            listOfRoles = account.roles().stream()
                .map(role -> keycloak.realm(realm).clients()
                    .get(client.getId())
                    .roles()
                    .get(role)
                    .toRepresentation())
                .collect(Collectors.toList());
        } catch (NotFoundException e) {
            log.error("account roles {} not found in IAM", account.roles(), e);
            throw new UserManagementException(400, ErrorCode.CORE_INVALID_ROLES);
        }
        log.info("account roles retrieved successfully");
        return listOfRoles;
    }

    private void syncRealmManagementImpersonationRole(
        RealmResource realmResource,
        UserResource userResource,
        String username,
        boolean shouldHaveImpersonation
    ) {
        List<ClientRepresentation> realmManagementClients =
            realmResource.clients().findByClientId(REALM_MANAGEMENT_CLIENT_ID);
        if (realmManagementClients.isEmpty()) {
            log.error(
                "realm-management client not found; cannot synchronize impersonation role for user {}",
                username
            );
            throw new UserManagementException(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                ErrorCode.CORE_ROLES_NOT_ASSIGNED_TO_ACCOUNT
            );
        }

        String realmManagementId = realmManagementClients.get(0).getId();
        RoleScopeResource roleMapping = userResource.roles().clientLevel(realmManagementId);
        boolean hasImpersonation = roleMapping.listAll().stream()
            .anyMatch(role -> IMPERSONATION_ROLE.equals(role.getName()));

        if (shouldHaveImpersonation == hasImpersonation) {
            return;
        }

        RoleRepresentation impersonation = realmResource.clients().get(realmManagementId)
            .roles().get(IMPERSONATION_ROLE).toRepresentation();
        if (shouldHaveImpersonation) {
            roleMapping.add(List.of(impersonation));
            log.info("Assigned realm-management '{}' role to user {}", IMPERSONATION_ROLE, username);
        } else {
            roleMapping.remove(List.of(impersonation));
            log.info("Removed realm-management '{}' role from user {}", IMPERSONATION_ROLE, username);
        }
    }

    private Validation validateAccount(Account account, ValidationFor source) {
        log.info("Validating account {}", account.toString());
        Map<String, String> errors = new HashMap<>();

        if (source.equals(ValidationFor.UPDATE)) {
            log.info("Validating account for update");
            if (account.username() == null) {
                errors.put("username", "this property is required");
            } else {
                Validation validation = new Validation(true, null);
                log.info("Validated account {} successfully", account.username());
                return validation;
            }
        }

        if (source.equals(ValidationFor.CREATE)) {
            log.info("Validating account for create");
            if (account.password() == null || account.password().isEmpty()) {
                errors.put("password", "this property is required");
            }
            if (account.firstName() == null || account.firstName().isEmpty()) {
                errors.put("first_name", "this property is required");
            }
            if (account.lastName() == null || account.lastName().isEmpty()) {
                errors.put("last_name", "this property is required");
            }
            if (account.username() == null || account.username().isEmpty()) {
                errors.put("username", "this property is required");
            }
            if (account.email() == null || account.email().isEmpty()) {
                errors.put("email", "this property is required");
            }
            if (account.locale() == null || account.locale().isEmpty()) {
                errors.put("locale", "this property is required");
            } else {
                List<String> cytomineLocales = List.of("en", "es", "nl", "fr");
                if (!cytomineLocales.contains(account.locale())) {
                    errors.put("locale", "unknown local " + account.locale() + ", allowed roles [en, es, nl, fr]");
                }
            }
            if (account.roles() == null || account.roles().isEmpty()) {
                errors.put("roles", "this property is required");
            } else {
                List<String> cytomineRoles = List.of("ADMIN", "USER", "GUEST");
                List<String> invalidRoles =
                    account.roles().stream().filter(role -> !cytomineRoles.contains(role))
                        .toList();
                if (!invalidRoles.isEmpty()) {
                    String unknownRoles = Strings.collectionToCommaDelimitedString(invalidRoles);
                    errors.put(
                        "roles", "unknown roles [" + unknownRoles
                            + "] , allowed roles [ADMIN, USER, GUEST]"
                    );
                } else {
                    Validation validation = new Validation(true, null);
                    log.info("Validated account {} successfully", account.username());
                    return validation;
                }
            }
        }
        log.info("Validated account {} with following errors {}", account.username(), errors);
        return new Validation(
            false, ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(Error.of(ErrorCode.CORE_INVALID_ACCOUNT, errors))
        );
    }

    public void deleteAfterFailedCreation(String username) {
        try {
            delete(username);
        } catch (RuntimeException e) {
            log.error("Account {} could not be removed after a failed creation", username, e);
        }
    }

    public void delete(String username) throws UserManagementException {
        log.info("deleting account {}", username);
        if (username == null || username.isEmpty()) {
            throw new UserManagementException("username is invalid", 400);
        }
        UsersResource users = keycloak.realm(realm).users();
        try {
            UserRepresentation userRep = users.searchByUsername(username, true).get(0);
            users.delete(userRep.getId());
            log.info("deleted account {} successfully", username);
        } catch (NotFoundException e) {
            log.info("deleted account {} not found in IAM", username);
        }

    }
}
