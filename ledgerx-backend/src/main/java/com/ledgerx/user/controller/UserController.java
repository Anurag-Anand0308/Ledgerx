package com.ledgerx.user.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.user.dto.UpdateProfileRequest;
import com.ledgerx.user.dto.UserProfileDto;
import com.ledgerx.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "User profile management")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    @Operation(summary = "View current user profile")
    public UserProfileDto getMe(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return userService.getProfile(currentUser.userId());
    }

    @PatchMapping("/me")
    @Operation(summary = "Update current user profile")
    public UserProfileDto updateMe(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        return userService.updateFullName(currentUser.userId(), request.fullName());
    }
}
