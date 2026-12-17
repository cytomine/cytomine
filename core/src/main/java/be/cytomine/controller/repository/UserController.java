package be.cytomine.controller.repository;

import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cytomine.common.repository.http.UserHttpContract;
import org.cytomine.common.repository.model.command.payload.response.HttpCommandResponse;
import org.cytomine.common.repository.model.command.payload.response.UserResponse;
import org.cytomine.common.repository.model.user.payload.CreateUser;
import org.cytomine.common.repository.model.user.payload.UpdateUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import be.cytomine.dto.Account;
import be.cytomine.service.security.AccountService;

import static java.lang.String.format;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
@RequestMapping("/api")
@Slf4j
@RequiredArgsConstructor
public class UserController {

    public static final String UNABLE_TO_FIND_USER = "Unable to find user with id: %s";
    public static final String ILLEGAL_DELETE_OPERATION = "should NOT delete \'admin\' or \'ImageServer1\' users";

    private final AccountService accountService;
    private final UserHttpContract userHttpContract;

    @GetMapping("/user/{id}.json")
    public UserResponse show(@PathVariable long id) {
        log.debug("REST request to get User : {}", id);
        return userHttpContract.get(id)
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, format(UNABLE_TO_FIND_USER, id)));
    }

    // Create a new user account.
    @PostMapping("/user.json")
    public Optional<HttpCommandResponse> create(@RequestBody CreateUser createUser) {
        log.debug("REST request to save User");
        String iamId = accountService.createAccount(toAccount(createUser));
        CreateUser userWithIamReference = new CreateUser(
            createUser.username(),
            createUser.name(),
            createUser.firstname(),
            createUser.lastname(),
            createUser.email(),
            createUser.origin(),
            createUser.developer(),
            createUser.role(),
            createUser.language(),
            createUser.privateKey(),
            createUser.publicKey(),
            createUser.password(),
            Optional.ofNullable(iamId)
        );
        try {
            return userHttpContract.create(userWithIamReference);
        } catch (RuntimeException e) {
            log.error("User {} could not be saved, removing its IAM account", createUser.username(), e);
            accountService.deleteAfterFailedCreation(createUser.username());
            throw e;
        }
    }

    private Account toAccount(CreateUser createUser) {
        return new Account(
            createUser.username(),
            createUser.lastname().orElse(""),
            createUser.firstname().orElse(""),
            createUser.password(),
            createUser.email(),
            true,
            createUser.developer(),
            createUser.language().toLowerCase(),
            List.of(createUser.role().substring(5))
        );
    }

    private Account toAccount(UpdateUser updatedUser) {
        return new Account(
            updatedUser.username(),
            updatedUser.lastname().orElse(""),
            updatedUser.firstname().orElse(""),
            updatedUser.password().orElse(null),
            updatedUser.email().orElse(""),
            true,
            updatedUser.developer().orElse(false),
            updatedUser.language().orElse("").toLowerCase(),
            List.of(updatedUser.role().orElse("").substring(5))
        );
    }

    @PutMapping("/user/{id}.json")
    public HttpCommandResponse update(@PathVariable long id, @RequestBody UpdateUser updateUser) {
        log.debug("REST request to update User : {} with info {}", id, updateUser);
        accountService.update(toAccount(updateUser));
        return userHttpContract.update(id, updateUser)
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, format(UNABLE_TO_FIND_USER, id)));
    }

    @DeleteMapping("/user/{id}.json")
    public HttpCommandResponse delete(@PathVariable long id) {
        log.debug("REST request to delete User : {}", id);
        UserResponse response = userHttpContract.get(id)
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, format(UNABLE_TO_FIND_USER, id)));
        String userName = response.username();
        if (userName.equalsIgnoreCase("admin")
            || userName.equalsIgnoreCase("ImageServer1")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, format(ILLEGAL_DELETE_OPERATION));
        }
        accountService.delete(response.username());
        return userHttpContract.delete(id)
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, format(UNABLE_TO_FIND_USER, id)));
    }
}
