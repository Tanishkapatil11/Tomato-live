package com.tomatolive.customer;

import com.tomatolive.auth.AuthDtos;
import com.tomatolive.auth.AuthService;
import com.tomatolive.auth.UserRepository;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
public class CustomerController {

    private final UserRepository users;
    private final AuthService authService;

    public CustomerController(UserRepository users, AuthService authService) {
        this.users = users;
        this.authService = authService;
    }

    @GetMapping
    public AuthDtos.ProfileResponse me() {
        var principal = CurrentUser.require();
        return users.findById(principal.id())
                .map(authService::profile)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
    }

    @PatchMapping
    public AuthDtos.ProfileResponse update(@Valid @RequestBody AuthDtos.ProfilePatch patch) {
        return authService.updateProfile(CurrentUser.require().id(), patch);
    }
}
