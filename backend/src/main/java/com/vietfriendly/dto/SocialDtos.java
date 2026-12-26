package com.vietfriendly.dto;

import jakarta.validation.constraints.*;

public class SocialDtos {
    public static final String OPAQUE = "[A-Za-z0-9_-]{43}";

    public record Exchange(@NotNull @Pattern(regexp = OPAQUE) String ticket,
                           @NotNull @Pattern(regexp = OPAQUE) String proof) {}

    public record Link(@NotNull @Pattern(regexp = OPAQUE) String pendingToken,
                       @NotBlank @Size(max = 128) String password) {}

    public record Register(
            @NotNull @Pattern(regexp = OPAQUE) String pendingToken,
            @NotBlank @Size(min = 3, max = 32) String username,
            @NotBlank @Size(min = 2, max = 32) String nickname,
            @NotBlank String birthDate,
            @NotNull @Pattern(regexp = "MALE|FEMALE") String gender,
            @Pattern(regexp = "MALE|FEMALE|ALL") String seeking,
            @Size(max = 64) String seekingCity,
            @Size(max = 32) String identityTag,
            @Size(max = 64) String city,
            @Size(max = 64) String hometownCity,
            @Size(max = 1000) String bio
    ) {}

    public record Next(String action, String pendingToken, String provider, String email, String name) {}
}
