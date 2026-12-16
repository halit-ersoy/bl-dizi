package com.ses.bldizi.controller;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.BadgeRepository;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.BadgeService;
import com.ses.bldizi.service.ProfileService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Controller
public class ProfileController {

    private final ProfileService profileService;
    private final PersonRepository personRepository;
    private final BadgeService badgeService;
    private final BadgeRepository badgeRepository;

    public ProfileController(ProfileService profileService,
                             PersonRepository personRepository,
                             BadgeService badgeService,
                             BadgeRepository badgeRepository) {
        this.profileService = profileService;
        this.personRepository = personRepository;
        this.badgeService = badgeService;
        this.badgeRepository = badgeRepository;
    }

    @GetMapping({"/profile", "/profile/{nickname:.+}"})
    public ResponseEntity<Resource> getProfilePage(@PathVariable(value = "nickname", required = false) String nickname) {
        try {
            Resource htmlPage = new ClassPathResource("static/profile/html/profile.html");
            if (!htmlPage.exists()) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_HTML_VALUE)
                    .body(htmlPage);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping("/api/profile/me")
    @ResponseBody
    public ResponseEntity<?> getMyProfile(@CookieValue(name = "wdiAuth", required = false) String cookie) {
        Map<String, Object> payload = profileService.buildProfileData(null, cookie);
        int status = (int) payload.getOrDefault("status", 200);
        if (status != 200) {
            return ResponseEntity.status(status).body(Map.of("success", false, "message", payload.get("message")));
        }
        return ResponseEntity.ok(payload);
    }

    @GetMapping("/api/profile/user/{nickname:.+}")
    @ResponseBody
    public ResponseEntity<?> getUserProfileByNickname(
            @PathVariable("nickname") String nickname,
            @CookieValue(name = "wdiAuth", required = false) String cookie) {
        Map<String, Object> payload = profileService.buildProfileData(nickname, cookie);
        int status = (int) payload.getOrDefault("status", 200);
        if (status != 200) {
            return ResponseEntity.status(status).body(Map.of("success", false, "message", payload.get("message")));
        }
        return ResponseEntity.ok(payload);
    }

    @PostMapping("/api/profile/bio")
    @ResponseBody
    public ResponseEntity<?> updateBio(
            @CookieValue(name = "wdiAuth", required = false) String cookie,
            @RequestBody Map<String, String> body) {
        UUID userId = personRepository.findUserIdByCookie(cookie);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "Oturum açmanız gerekiyor."));
        }

        String bio = body != null ? body.get("bio") : "";
        if (bio == null) bio = "";
        bio = bio.trim();

        if (bio.length() > 300) {
            return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "Biyografi en fazla 300 karakter olabilir."));
        }

        try {
            personRepository.updateBio(userId, bio.isEmpty() ? null : bio);
            return ResponseEntity.ok(Map.of("success", true, "bio", bio));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "Biyografi güncellenemedi."));
        }
    }

    @PostMapping("/api/profile/privacy")
    @ResponseBody
    public ResponseEntity<?> updatePrivacy(
            @CookieValue(name = "wdiAuth", required = false) String cookie,
            @RequestBody Map<String, Boolean> body) {
        UUID userId = personRepository.findUserIdByCookie(cookie);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "Oturum açmanız gerekiyor."));
        }

        if (body == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("success", false, "message", "Geçersiz istek."));
        }

        Person current = personRepository.findById(userId).orElse(null);

        boolean isProfilePublic = body.containsKey("isProfilePublic")
                ? Boolean.TRUE.equals(body.get("isProfilePublic"))
                : (current == null || current.isProfilePublic());
        boolean showWatchHistory = body.containsKey("showWatchHistory")
                ? Boolean.TRUE.equals(body.get("showWatchHistory"))
                : (current == null || current.isShowWatchHistory());
        boolean showLists = body.containsKey("showLists")
                ? Boolean.TRUE.equals(body.get("showLists"))
                : (current == null || current.isShowLists());
        boolean showComments = body.containsKey("showComments")
                ? Boolean.TRUE.equals(body.get("showComments"))
                : (current == null || current.isShowComments());
        boolean showRequests = body.containsKey("showRequests")
                ? Boolean.TRUE.equals(body.get("showRequests"))
                : (current == null || current.isShowRequests());

        try {
            personRepository.updatePrivacySettings(userId, isProfilePublic, showWatchHistory, showLists, showComments, showRequests);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "privacy", Map.of(
                            "isProfilePublic", isProfilePublic,
                            "showWatchHistory", showWatchHistory,
                            "showLists", showLists,
                            "showComments", showComments,
                            "showRequests", showRequests
                    )
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "Gizlilik ayarları güncellenemedi."));
        }
    }

    @PostMapping("/api/profile/cosmetics")
    @ResponseBody
    public ResponseEntity<?> updateCosmetics(
            @CookieValue(name = "wdiAuth", required = false) String cookie,
            @RequestBody(required = false) Map<String, String> body) {
        UUID userId = personRepository.findUserIdByCookie(cookie);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "Oturum açmanız gerekiyor."));
        }

        String avatarFrame = body != null ? body.get("avatarFrame") : null;
        String profileTitle = body != null ? body.get("profileTitle") : null;
        boolean hasExtendedFields = body != null && (body.containsKey("frameColor")
                || body.containsKey("bannerTheme")
                || body.containsKey("bannerColor1")
                || body.containsKey("bannerColor2")
                || body.containsKey("nickColor")
                || body.containsKey("nickGlow"));

        try {
            Map<String, Object> updated = hasExtendedFields
                    ? badgeService.updateUserCosmetics(
                            userId,
                            avatarFrame,
                            profileTitle,
                            body.get("frameColor"),
                            body.get("bannerTheme"),
                            body.get("bannerColor1"),
                            body.get("bannerColor2"),
                            body.get("nickColor"),
                            body.get("nickGlow"))
                    : badgeService.updateUserCosmetics(userId, avatarFrame, profileTitle);
            return ResponseEntity.ok(Map.of("success", true, "cosmetics", updated));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "Görünüm tercihleri kaydedilemedi."));
        }
    }

    @GetMapping("/api/profile/user/{nickname}/followers")
    @ResponseBody
    public ResponseEntity<?> getFollowers(
            @PathVariable("nickname") String nickname,
            @CookieValue(name = "wdiAuth", required = false) String cookie) {
        return getFollowListResponse(nickname, true, cookie);
    }

    @GetMapping("/api/profile/user/{nickname}/following")
    @ResponseBody
    public ResponseEntity<?> getFollowing(
            @PathVariable("nickname") String nickname,
            @CookieValue(name = "wdiAuth", required = false) String cookie) {
        return getFollowListResponse(nickname, false, cookie);
    }

    @GetMapping("/api/profile/following-feed")
    @ResponseBody
    public ResponseEntity<?> getFollowingFeed(@CookieValue(name = "wdiAuth", required = false) String cookie) {
        UUID viewerId = personRepository.findUserIdByCookie(cookie);
        if (viewerId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "message", "Oturum açmanız gerekiyor."));
        }
        List<Map<String, Object>> feed = profileService.fetchFollowingFeed(viewerId);
        return ResponseEntity.ok(Map.of("success", true, "items", feed));
    }

    private ResponseEntity<?> getFollowListResponse(String nickname, boolean followers, String cookie) {
        Optional<Person> targetOpt = personRepository.findByNickname(nickname);
        if (targetOpt.isEmpty() || targetOpt.get().isBanned()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("success", false, "message", "Kullanıcı bulunamadı."));
        }
        Person target = targetOpt.get();
        UUID viewerId = personRepository.findUserIdByCookie(cookie);
        boolean isOwnProfile = viewerId != null && viewerId.equals(target.getId());
        if (!isOwnProfile && !target.isProfilePublic()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("success", false, "message", "Bu profil gizlidir."));
        }
        List<Map<String, Object>> users = badgeRepository.getFollowUsers(target.getId(), followers, viewerId);
        return ResponseEntity.ok(Map.of("success", true, "users", users));
    }
}
