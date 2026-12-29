package com.ses.bldizi.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Person {
    private UUID id;
    private String nickname;
    private String name;
    private String surname;
    private String email;
    private String password;

    @JsonProperty("isBanned")
    private boolean isBanned;
    private String banReason;
    private String role;
    @Builder.Default
    private boolean allowMessages = true;

    @JsonProperty("isVerified")
    @Builder.Default
    private boolean isVerified = false;
    private String cookie;

    private String bio;
    private Instant createdAt;

    @Builder.Default
    private boolean showWatchHistory = true;
    @Builder.Default
    private boolean showLists = true;
    @Builder.Default
    private boolean showComments = true;
    @Builder.Default
    private boolean showRequests = true;
    @Builder.Default
    private boolean isProfilePublic = true;

    private String avatarFrame;
    private String profileTitle;
    private String frameColor;
    private String bannerTheme;
    private String bannerColor1;
    private String bannerColor2;
    private String nickColor;
    private String nickGlow;

    @JsonProperty("isDeleted")
    @Builder.Default
    private boolean isDeleted = false;
    private Instant deletedAt;
    private Instant deletionScheduledFor;
}
