package com.ses.bldizi.controller;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.service.SystemSettingService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

@RestController
public class AuthController {

    private final PersonRepository personRepository;
    private final SystemSettingService systemSettingService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ses.bldizi.service.AccountAccessLogService accountAccessLogService;

    public AuthController(PersonRepository personRepository, SystemSettingService systemSettingService) {
        this.personRepository = personRepository;
        this.systemSettingService = systemSettingService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> loginRequest,
                                   HttpServletRequest request,
                                   HttpServletResponse response) {
        try {
            String usernameOrEmail = loginRequest.get("usernameOrEmail");
            if (usernameOrEmail == null || usernameOrEmail.trim().isEmpty()) {
                usernameOrEmail = loginRequest.get("email");
            }
            String password = loginRequest.get("password");

            if (usernameOrEmail == null || usernameOrEmail.trim().isEmpty() || password == null || password.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Kullanıcı adı ve şifre gereklidir."
                ));
            }

            Map<String, Object> result = personRepository.loginUser(usernameOrEmail.trim(), password);

            Object successObj = result.get("success");
            boolean isSuccess = false;
            if (successObj instanceof Boolean) {
                isSuccess = (Boolean) successObj;
            } else if (successObj instanceof Number) {
                isSuccess = ((Number) successObj).intValue() == 1;
            }

            if (isSuccess) {
                Object cookieObj = result.get("cookie");
                if (cookieObj != null) {
                    boolean isSecure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
                    ResponseCookie cookie = ResponseCookie.from("wdiAuth", cookieObj.toString())
                            .path("/")
                            .httpOnly(true)
                            .secure(isSecure)
                            .sameSite("Lax")
                            .maxAge(7 * 24 * 60 * 60)
                            .build();
                    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
                    if (accountAccessLogService != null) {
                        accountAccessLogService.recordAuthEvent(request, response, result.get("userId"),
                                cookieObj.toString(), "LOGIN");
                    }
                }
                return ResponseEntity.ok(result);
            } else if (Boolean.TRUE.equals(result.get("recoveryRequired"))) {
                return ResponseEntity.ok(result);
            } else if (Boolean.TRUE.equals(result.get("accountDeleted"))) {
                return ResponseEntity.status(403).body(result);
            } else {
                return ResponseEntity.status(401).body(result);
            }
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of(
                    "success", false,
                    "message", "Giriş sırasında hata oluştu: " + e.getMessage()
            ));
        }
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody Person person,
                                      HttpServletRequest request,
                                      HttpServletResponse response) {
        try {
            if (!systemSettingService.isRegistrationEnabled()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Şu anda yeni üye alımı kapalıdır."
                ));
            }

            // 1. Mandatory Fields Validation
            if (person.getName() == null || person.getName().trim().isEmpty() ||
                    person.getSurname() == null || person.getSurname().trim().isEmpty() ||
                    person.getNickname() == null || person.getNickname().trim().isEmpty() ||
                    person.getEmail() == null || person.getEmail().trim().isEmpty() ||
                    person.getPassword() == null || person.getPassword().trim().isEmpty()) {

                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Lütfen tüm zorunlu alanları doldurunuz."
                ));
            }

            // 2. Password Length Validation
            if (person.getPassword().length() < 6) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Şifre en az 6 karakter olmalıdır."
                ));
            }

            // 3. Email Format Validation
            if (!person.getEmail().matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Geçersiz e-posta formatı!"
                ));
            }

            // 4. Username Validation
            if (!person.getNickname().matches("^[a-zA-Z0-9_.]+$")) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Kullanıcı adı sadece harf, rakam, alt çizgi (_) ve nokta (.) içerebilir."
                ));
            }

            // 5. Duplicate Check
            Optional<Person> existingUser = personRepository.findByNicknameOrEmail(person.getNickname().trim());
            if (existingUser.isPresent()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", existingUser.get().isDeleted()
                                ? "Bu kullanıcı adı silinme sürecindeki veya silinmiş bir hesaba aittir. Hesap sizinse 3 gün içinde giriş yaparak kurtarabilirsiniz."
                                : "Bu kullanıcı adı zaten kullanımda."
                ));
            }

            existingUser = personRepository.findByNicknameOrEmail(person.getEmail().trim());
            if (existingUser.isPresent()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", existingUser.get().isDeleted()
                                ? "Bu e-posta adresi silinme sürecindeki veya silinmiş bir hesaba aittir. Hesap sizinse 3 gün içinde giriş yaparak kurtarabilirsiniz."
                                : "Bu e-posta adresi zaten kullanımda."
                ));
            }

            // 6. Register
            Map<String, Object> result = personRepository.registerUser(person);
            Object successObj = result.get("success");
            boolean isSuccess = false;
            if (successObj instanceof Boolean) {
                isSuccess = (Boolean) successObj;
            } else if (successObj instanceof Number) {
                isSuccess = ((Number) successObj).intValue() == 1;
            }

            if (isSuccess) {
                Object cookieObj = result.get("cookie");
                if (cookieObj != null) {
                    boolean isSecure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
                    ResponseCookie cookie = ResponseCookie.from("wdiAuth", cookieObj.toString())
                            .path("/")
                            .httpOnly(true)
                            .secure(isSecure)
                            .sameSite("Lax")
                            .maxAge(7 * 24 * 60 * 60)
                            .build();
                    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
                    if (accountAccessLogService != null) {
                        accountAccessLogService.recordAuthEvent(request, response, result.get("userId"),
                                cookieObj.toString(), "REGISTER");
                    }
                }
                return ResponseEntity.ok(result);
            } else {
                return ResponseEntity.badRequest().body(result);
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Kayıt hatası: " + e.getMessage()
            ));
        }
    }

    @PostMapping("/api/user/delete-account")
    public ResponseEntity<?> deleteOwnAccount(
            @CookieValue(name = "wdiAuth", required = false) String cookieVal,
            @RequestBody(required = false) Map<String, String> body,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (cookieVal == null || cookieVal.isBlank()) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Oturum açmanız gerekiyor."));
        }

        java.util.UUID userId = personRepository.findUserIdByCookie(cookieVal);
        if (userId == null) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Oturum geçersiz veya süresi dolmuş."));
        }

        String password = body != null ? body.get("password") : null;
        String reason = body != null ? body.get("reason") : null;
        if (password == null || password.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Hesabınızı silmek için mevcut şifrenizi girmelisiniz."));
        }

        Optional<Person> personOpt = personRepository.findById(userId);
        if (personOpt.isEmpty() || personOpt.get().isDeleted()) {
            return ResponseEntity.status(404).body(Map.of("success", false, "message", "Kullanıcı bulunamadı."));
        }

        Person person = personOpt.get();
        if (person.getPassword() == null || !person.getPassword().equals(password)) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", "Girdiğiniz şifre hatalı."));
        }

        try {
            Map<String, Object> result = personRepository.softDeleteAccount(
                    userId, "SELF", reason, PersonRepository.DEFAULT_RECOVERY_GRACE_DAYS);
            if (!Boolean.TRUE.equals(result.get("success"))) {
                return ResponseEntity.badRequest().body(result);
            }

            boolean isSecure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
            ResponseCookie deleteCookie = ResponseCookie.from("wdiAuth", "")
                    .path("/")
                    .httpOnly(true)
                    .secure(isSecure)
                    .sameSite("Lax")
                    .maxAge(0)
                    .build();
            response.addHeader(HttpHeaders.SET_COOKIE, deleteCookie.toString());

            Cookie authCookie = new Cookie("wdiAuth", "");
            authCookie.setHttpOnly(true);
            authCookie.setPath("/");
            authCookie.setMaxAge(0);
            if (isSecure) authCookie.setSecure(true);
            response.addCookie(authCookie);

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "message", "Hesap silinirken bir hata oluştu: " + e.getMessage()));
        }
    }

    @PostMapping("/api/user/recover-account")
    public ResponseEntity<?> recoverAccount(
            @RequestBody(required = false) Map<String, String> body,
            HttpServletRequest request,
            HttpServletResponse response) {
        String recoveryToken = body != null ? body.get("recoveryToken") : null;
        if (recoveryToken == null || recoveryToken.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Kurtarma anahtarı gerekli."));
        }

        try {
            Map<String, Object> result = personRepository.recoverAccountByToken(recoveryToken, "bldizi");
            if (Boolean.TRUE.equals(result.get("success"))) {
                Object cookieObj = result.get("cookie");
                if (cookieObj != null) {
                    boolean isSecure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
                    ResponseCookie cookie = ResponseCookie.from("wdiAuth", cookieObj.toString())
                            .path("/")
                            .httpOnly(true)
                            .secure(isSecure)
                            .sameSite("Lax")
                            .maxAge(7 * 24 * 60 * 60)
                            .build();
                    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
                    if (accountAccessLogService != null) {
                        accountAccessLogService.recordAuthEvent(request, response, result.get("userId"),
                                cookieObj.toString(), "RECOVERY");
                    }
                }
                return ResponseEntity.ok(result);
            }

            if (Boolean.TRUE.equals(result.get("isBanned"))) {
                return ResponseEntity.status(403).body(result);
            }

            return ResponseEntity.status(400).body(result);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("success", false, "message", "Hesap kurtarılırken bir hata oluştu: " + e.getMessage()));
        }
    }

    @RequestMapping(value = {"/logout", "/api/user/logout"}, method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<?> logout(
            @CookieValue(name = "wdiAuth", required = false) String cookieVal,
            HttpServletRequest request,
            HttpServletResponse response) {

        // 1. If cookie was not received via @CookieValue, check request cookies
        if (cookieVal == null || cookieVal.isBlank()) {
            if (request.getCookies() != null) {
                for (Cookie c : request.getCookies()) {
                    if ("wdiAuth".equalsIgnoreCase(c.getName()) && c.getValue() != null) {
                        cookieVal = c.getValue().trim();
                        break;
                    }
                }
            }
        }

        // 2. Remove token from database UserSession and Person.cookie
        if (cookieVal != null && !cookieVal.isBlank()) {
            personRepository.logoutUser(cookieVal);
        }

        // 3. Force expire wdiAuth cookie in browser with Set-Cookie header
        boolean isSecure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
        ResponseCookie deleteCookie = ResponseCookie.from("wdiAuth", "")
                .path("/")
                .httpOnly(true)
                .secure(isSecure)
                .sameSite("Lax")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, deleteCookie.toString());

        // Standard servlet cookie backup
        Cookie authCookie = new Cookie("wdiAuth", "");
        authCookie.setHttpOnly(true);
        authCookie.setPath("/");
        authCookie.setMaxAge(0);
        if (isSecure) {
            authCookie.setSecure(true);
        }
        response.addCookie(authCookie);

        return ResponseEntity.ok(Map.of("success", true, "message", "Çıkış yapıldı."));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> request) {
        try {
            String usernameOrEmail = request.get("usernameOrEmail");
            if (usernameOrEmail == null || usernameOrEmail.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Kullanıcı adı veya e-posta adresi gerekli."
                ));
            }

            Map<String, Object> result = personRepository.generateResetCode(usernameOrEmail.trim());
            boolean isSuccess = Boolean.TRUE.equals(result.get("Result"));

            if (isSuccess) {
                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "message", "Doğrulama kodu e-posta adresinize gönderildi."
                ));
            } else {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", result.getOrDefault("Message", "Kullanıcı bulunamadı.")
                ));
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        }
    }

    @PostMapping("/verify-code")
    public ResponseEntity<?> verifyCode(@RequestBody Map<String, String> request) {
        try {
            String usernameOrEmail = request.get("usernameOrEmail");
            String code = request.get("code");

            Map<String, Object> result = personRepository.verifyResetCode(usernameOrEmail, code);
            boolean isSuccess = Boolean.TRUE.equals(result.get("Result"));

            return ResponseEntity.ok(Map.of(
                    "success", isSuccess,
                    "message", result.getOrDefault("Message", isSuccess ? "Kod doğrulandı." : "Geçersiz kod.")
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        }
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> request) {
        try {
            String usernameOrEmail = request.get("usernameOrEmail");
            String code = request.get("code");
            String newPassword = request.get("newPassword");

            if (newPassword == null || newPassword.length() < 6) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Şifre çok kısa! En az 6 karakter gereklidir."
                ));
            }

            Map<String, Object> result = personRepository.resetPassword(usernameOrEmail, code, newPassword);
            boolean isSuccess = Boolean.TRUE.equals(result.get("Result"));

            return ResponseEntity.ok(Map.of(
                    "success", isSuccess,
                    "message", result.getOrDefault("Message", isSuccess ? "Şifre başarıyla değiştirildi." : "İşlem başarısız.")
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", e.getMessage()
            ));
        }
    }
}
