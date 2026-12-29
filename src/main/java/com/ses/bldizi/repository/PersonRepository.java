package com.ses.bldizi.repository;

import com.ses.bldizi.model.Person;
import com.ses.bldizi.service.EmailService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class PersonRepository {

    private final JdbcTemplate jdbcTemplate;
    private final EmailService emailService;
    private static volatile boolean schemaEnsured = false;

    public static final int DEFAULT_RECOVERY_GRACE_DAYS = 3;
    public static final int RECOVERY_TOKEN_TTL_MINUTES = 10;

    private static final String CALL_VERIFY_GENERATE_CODE = "{call VerifyOrGenerateCode(?, ?, ?, ?)}";

    public PersonRepository(JdbcTemplate jdbcTemplate, EmailService emailService) {
        this.jdbcTemplate = jdbcTemplate;
        this.emailService = emailService;
        ensureSchema();
    }

    private void ensureSchema() {
        if (schemaEnsured) return;
        synchronized (PersonRepository.class) {
            if (schemaEnsured) return;
            try {
            // 1. Ensure UserSession table exists
            executeSqlWithRetry("""
                IF NOT EXISTS (SELECT 1 FROM sys.tables WHERE name = 'UserSession')
                BEGIN
                    CREATE TABLE [dbo].[UserSession] (
                        [ID] UNIQUEIDENTIFIER PRIMARY KEY DEFAULT NEWID(),
                        [UserId] UNIQUEIDENTIFIER NOT NULL,
                        [Token] UNIQUEIDENTIFIER NOT NULL,
                        [Platform] NVARCHAR(50) NOT NULL DEFAULT 'whodatidols',
                        [CreatedAt] DATETIME NOT NULL DEFAULT GETDATE(),
                        [LastActiveAt] DATETIME NOT NULL DEFAULT GETDATE()
                    );
                    CREATE INDEX [IX_UserSession_Token] ON [dbo].[UserSession]([Token]);
                    CREATE INDEX [IX_UserSession_UserId] ON [dbo].[UserSession]([UserId]);
                END
            """);

            // 2. Ensure SsoTicket table exists
            executeSqlWithRetry("""
                IF NOT EXISTS (SELECT 1 FROM sys.tables WHERE name = 'SsoTicket')
                BEGIN
                    CREATE TABLE [dbo].[SsoTicket] (
                        [ID] UNIQUEIDENTIFIER PRIMARY KEY DEFAULT NEWID(),
                        [Ticket] UNIQUEIDENTIFIER NOT NULL,
                        [UserId] UNIQUEIDENTIFIER NOT NULL,
                        [TargetPlatform] NVARCHAR(50) NULL,
                        [ExpiresAt] DATETIME NOT NULL,
                        [CreatedAt] DATETIME NOT NULL DEFAULT GETDATE()
                    );
                    CREATE INDEX [IX_SsoTicket_Ticket] ON [dbo].[SsoTicket]([Ticket]);
                END
            """);

            // 3. Ensure ResolveUserIdByCookie function exists and is up to date
            executeSqlWithRetry("""
                CREATE OR ALTER FUNCTION [dbo].[ResolveUserIdByCookie](@cookie UNIQUEIDENTIFIER)
                RETURNS UNIQUEIDENTIFIER
                AS
                BEGIN
                    IF @cookie IS NULL RETURN NULL;
                    DECLARE @UserId UNIQUEIDENTIFIER;

                    SELECT TOP 1 @UserId = ID FROM [dbo].[Person] WHERE cookie = @cookie AND ISNULL(isDeleted, 0) = 0;

                    IF @UserId IS NULL
                    BEGIN
                        SELECT TOP 1 @UserId = US.UserId
                        FROM [dbo].[UserSession] US
                        INNER JOIN [dbo].[Person] P ON P.ID = US.UserId
                        WHERE US.Token = @cookie AND ISNULL(P.isDeleted, 0) = 0;
                    END

                    RETURN @UserId;
                END;
            """);

            // 4. Ensure LoginAndSetCookie supports 3 parameters (@Platform) and multi-session
            executeSqlWithRetry("""
                CREATE OR ALTER PROCEDURE [dbo].[LoginAndSetCookie]
                    @UsernameOrEmail NVARCHAR(255),
                    @Password NVARCHAR(255),
                    @Platform NVARCHAR(50) = 'whodatidols'
                AS
                BEGIN
                    SET NOCOUNT ON;
                    DECLARE @UserId UNIQUEIDENTIFIER, @Nickname NVARCHAR(50), @NewCookie UNIQUEIDENTIFIER, @IsBanned BIT, @BanReason NVARCHAR(500), @IsDeleted BIT, @DeletionScheduledFor DATETIME;

                    SELECT @UserId = ID, @Nickname = Nickname, @IsBanned = ISNULL(isBanned, 0), @BanReason = banReason,
                           @IsDeleted = ISNULL(isDeleted, 0), @DeletionScheduledFor = deletionScheduledFor
                    FROM [dbo].[Person]
                    WHERE (Email = @UsernameOrEmail OR Nickname = @UsernameOrEmail) AND Password = @Password;

                    IF @UserId IS NOT NULL
                    BEGIN
                        IF @IsDeleted = 1
                        BEGIN
                            IF @DeletionScheduledFor IS NOT NULL AND @DeletionScheduledFor >= GETDATE()
                            BEGIN
                                SELECT CAST(0 AS BIT) as Result,
                                       N'Hesabınız silinme sürecinde. 3 gün içinde giriş yaparak kurtarabilirsiniz.' as Message,
                                       @Nickname as Nickname,
                                       @UserId as UserId,
                                       CAST(1 AS BIT) as IsDeleted,
                                       CAST(1 AS BIT) as RecoveryEligible,
                                       DATEDIFF(SECOND, GETDATE(), @DeletionScheduledFor) as RemainingSeconds,
                                       @DeletionScheduledFor as RecoveryDeadline;
                                RETURN;
                            END
                            ELSE
                            BEGIN
                                SELECT CAST(0 AS BIT) as Result,
                                       N'Bu hesabın 3 günlük kurtarma süresi dolmuştur. Hesap silinen hesaplara taşınmıştır.' as Message,
                                       @Nickname as Nickname,
                                       @UserId as UserId,
                                       CAST(1 AS BIT) as IsDeleted,
                                       CAST(0 AS BIT) as RecoveryEligible,
                                       0 as RemainingSeconds,
                                       @DeletionScheduledFor as RecoveryDeadline;
                                RETURN;
                            END
                        END

                        IF @IsBanned = 1
                        BEGIN
                            SELECT CAST(0 AS BIT) as Result, ISNULL(@BanReason, 'Hesabiniz askiya alinmistir') as Message;
                            RETURN;
                        END

                        SET @NewCookie = NEWID();

                        INSERT INTO [dbo].[UserSession] ([UserId], [Token], [Platform], [CreatedAt], [LastActiveAt])
                        VALUES (@UserId, @NewCookie, ISNULL(@Platform, 'whodatidols'), GETDATE(), GETDATE());

                        UPDATE [dbo].[Person] SET cookie = @NewCookie WHERE ID = @UserId;

                        DELETE FROM [dbo].[UserSession]
                        WHERE UserId = @UserId AND LastActiveAt < DATEADD(DAY, -30, GETDATE());

                        SELECT CAST(1 AS BIT) as Result, 'Giris basarili' as Message, @Nickname as Nickname, @NewCookie as Cookie;
                    END
                    ELSE
                        SELECT CAST(0 AS BIT) as Result, 'Hatali kullanici adi veya sifre' as Message;
                END;
            """);

            // 5. Ensure CreateSsoTicket procedure exists
            executeSqlWithRetry("""
                CREATE OR ALTER PROCEDURE [dbo].[CreateSsoTicket]
                    @Cookie UNIQUEIDENTIFIER,
                    @TargetPlatform NVARCHAR(50) = NULL
                AS
                BEGIN
                    SET NOCOUNT ON;
                    DECLARE @UserId UNIQUEIDENTIFIER;
                    SET @UserId = [dbo].[ResolveUserIdByCookie](@Cookie);

                    IF @UserId IS NULL
                    BEGIN
                        SELECT CAST(0 AS BIT) AS Result, 'Gecersiz oturum' AS Message, NULL AS Ticket;
                        RETURN;
                    END

                    DECLARE @Ticket UNIQUEIDENTIFIER = NEWID();
                    INSERT INTO [dbo].[SsoTicket] ([Ticket], [UserId], [TargetPlatform], [ExpiresAt], [CreatedAt])
                    VALUES (@Ticket, @UserId, @TargetPlatform, DATEADD(SECOND, 120, GETDATE()), GETDATE());

                    DELETE FROM [dbo].[SsoTicket] WHERE ExpiresAt < GETDATE();

                    SELECT CAST(1 AS BIT) AS Result, 'Bilet olusturuldu' AS Message, @Ticket AS Ticket;
                END;
            """);

            // 6. Ensure ConsumeSsoTicket procedure exists
            executeSqlWithRetry("""
                CREATE OR ALTER PROCEDURE [dbo].[ConsumeSsoTicket]
                    @Ticket UNIQUEIDENTIFIER,
                    @Platform NVARCHAR(50) = 'whodatidols'
                AS
                BEGIN
                    SET NOCOUNT ON;
                    DECLARE @UserId UNIQUEIDENTIFIER, @TargetPlatform NVARCHAR(50);

                    SELECT @UserId = UserId, @TargetPlatform = TargetPlatform
                    FROM [dbo].[SsoTicket]
                    WHERE Ticket = @Ticket AND ExpiresAt >= GETDATE();

                    IF @UserId IS NULL
                    BEGIN
                        SELECT CAST(0 AS BIT) AS Result, 'Gecersiz veya suresi dolmus SSO bileti' AS Message, NULL AS Nickname, NULL AS Cookie;
                        RETURN;
                    END

                    DELETE FROM [dbo].[SsoTicket] WHERE Ticket = @Ticket;

                    DECLARE @Nickname NVARCHAR(50), @IsBanned BIT, @BanReason NVARCHAR(500), @IsDeleted BIT;
                    SELECT @Nickname = Nickname, @IsBanned = ISNULL(isBanned, 0), @BanReason = banReason, @IsDeleted = ISNULL(isDeleted, 0)
                    FROM [dbo].[Person] WHERE ID = @UserId;

                    IF @IsDeleted = 1
                    BEGIN
                        SELECT CAST(0 AS BIT) AS Result, 'Bu hesap silinme sürecinde veya silinmiştir' AS Message, NULL AS Nickname, NULL AS Cookie;
                        RETURN;
                    END

                    IF @IsBanned = 1
                    BEGIN
                        SELECT CAST(0 AS BIT) AS Result, ISNULL(@BanReason, 'Hesabiniz askiya alinmistir') AS Message, NULL AS Nickname, NULL AS Cookie;
                        RETURN;
                    END

                    DECLARE @NewToken UNIQUEIDENTIFIER = NEWID();
                    INSERT INTO [dbo].[UserSession] ([UserId], [Token], [Platform], [CreatedAt], [LastActiveAt])
                    VALUES (@UserId, @NewToken, ISNULL(@Platform, 'whodatidols'), GETDATE(), GETDATE());

                    SELECT CAST(1 AS BIT) AS Result, 'SSO giris basarili' AS Message, @Nickname AS Nickname, @NewToken AS Cookie, @UserId AS UserId;
                END;
            """);

                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'bio') ALTER TABLE [Person] ADD bio NVARCHAR(500) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'createdAt') ALTER TABLE [Person] ADD createdAt DATETIME DEFAULT GETDATE()");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'showWatchHistory') ALTER TABLE [Person] ADD showWatchHistory BIT DEFAULT 1");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'showLists') ALTER TABLE [Person] ADD showLists BIT DEFAULT 1");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'showComments') ALTER TABLE [Person] ADD showComments BIT DEFAULT 1");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'showRequests') ALTER TABLE [Person] ADD showRequests BIT DEFAULT 1");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'isProfilePublic') ALTER TABLE [Person] ADD isProfilePublic BIT DEFAULT 1");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'avatarFrame') ALTER TABLE [Person] ADD avatarFrame NVARCHAR(64) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'profileTitle') ALTER TABLE [Person] ADD profileTitle NVARCHAR(64) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blAvatarFrame') ALTER TABLE [Person] ADD blAvatarFrame NVARCHAR(64) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blProfileTitle') ALTER TABLE [Person] ADD blProfileTitle NVARCHAR(64) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blFrameColor') ALTER TABLE [Person] ADD blFrameColor NVARCHAR(16) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blBannerTheme') ALTER TABLE [Person] ADD blBannerTheme NVARCHAR(64) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blBannerColor1') ALTER TABLE [Person] ADD blBannerColor1 NVARCHAR(16) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blBannerColor2') ALTER TABLE [Person] ADD blBannerColor2 NVARCHAR(16) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blNickColor') ALTER TABLE [Person] ADD blNickColor NVARCHAR(16) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'blNickGlow') ALTER TABLE [Person] ADD blNickGlow NVARCHAR(16) NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'isDeleted') ALTER TABLE [Person] ADD isDeleted BIT DEFAULT 0");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'deletedAt') ALTER TABLE [Person] ADD deletedAt DATETIME NULL");
                executeSqlWithRetry("IF NOT EXISTS (SELECT * FROM sys.columns WHERE object_id = OBJECT_ID('[Person]') AND name = 'deletionScheduledFor') ALTER TABLE [Person] ADD deletionScheduledFor DATETIME NULL");

                executeSqlWithRetry("""
                    IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='DeletedAccounts' AND xtype='U')
                    BEGIN
                        CREATE TABLE [dbo].[DeletedAccounts] (
                            [ID] UNIQUEIDENTIFIER NOT NULL DEFAULT NEWID() PRIMARY KEY,
                            [UserId] UNIQUEIDENTIFIER NOT NULL,
                            [Nickname] NVARCHAR(100) NULL,
                            [Name] NVARCHAR(100) NULL,
                            [Surname] NVARCHAR(100) NULL,
                            [Email] NVARCHAR(255) NULL,
                            [Role] NVARCHAR(50) NULL,
                            [IsVerified] BIT NOT NULL DEFAULT 0,
                            [IsBanned] BIT NOT NULL DEFAULT 0,
                            [BanReason] NVARCHAR(500) NULL,
                            [Bio] NVARCHAR(500) NULL,
                            [OriginalCreatedAt] DATETIME NULL,
                            [DeletedAt] DATETIME NOT NULL DEFAULT GETDATE(),
                            [RecoveryDeadline] DATETIME NOT NULL,
                            [FinalizedAt] DATETIME NULL,
                            [RestoredAt] DATETIME NULL,
                            [DeletedBy] NVARCHAR(50) NOT NULL DEFAULT 'SELF',
                            [DeletedReason] NVARCHAR(500) NULL,
                            [Status] NVARCHAR(32) NOT NULL DEFAULT 'PENDING_DELETION',
                            [RecoveryToken] UNIQUEIDENTIFIER NULL,
                            [RecoveryTokenExpiresAt] DATETIME NULL,
                            [RestoredBy] NVARCHAR(50) NULL
                        );
                        CREATE NONCLUSTERED INDEX [IX_DeletedAccounts_UserId] ON [dbo].[DeletedAccounts]([UserId]);
                        CREATE NONCLUSTERED INDEX [IX_DeletedAccounts_Status] ON [dbo].[DeletedAccounts]([Status]);
                        CREATE NONCLUSTERED INDEX [IX_DeletedAccounts_RecoveryToken] ON [dbo].[DeletedAccounts]([RecoveryToken]);
                    END
                """);

                executeSqlWithRetry("UPDATE [Person] SET showWatchHistory = 1 WHERE showWatchHistory IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET showLists = 1 WHERE showLists IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET showComments = 1 WHERE showComments IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET showRequests = 1 WHERE showRequests IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET isProfilePublic = 1 WHERE isProfilePublic IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET createdAt = GETDATE() WHERE createdAt IS NULL");
                executeSqlWithRetry("UPDATE [Person] SET isDeleted = 0 WHERE isDeleted IS NULL");

                schemaEnsured = true;
            } catch (Exception e) {
                System.err.println("PersonRepository ensureSchema error: " + e.getMessage());
            }
        }
    }

    private void executeSqlWithRetry(String sql) {
        int maxRetries = 3;
        for (int retry = 0; retry < maxRetries; retry++) {
            try {
                jdbcTemplate.execute(sql);
                return;
            } catch (Exception e) {
                if (retry == maxRetries - 1) {
                    throw e;
                }
                try {
                    Thread.sleep(250);
                } catch (InterruptedException ignored) {}
            }
        }
    }
    @SuppressWarnings("unchecked")
    public Map<String, Object> loginUser(String usernameOrEmail, String password) {
        Map<String, Object> result;
        try {
            // First attempt: 3-parameter call with platform 'bldizi'
            result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall("{call LoginAndSetCookie(?, ?, 'bldizi')}");
                callableStatement.setString(1, usernameOrEmail);
                callableStatement.setString(2, password);
                return callableStatement;
            }, new ArrayList<>());
        } catch (Exception e) {
            // Fallback for SQL Server error code 8144 (too many arguments specified)
            boolean isTooManyArgs = false;
            Throwable cause = e;
            while (cause != null) {
                if (cause instanceof SQLException sqlEx && sqlEx.getErrorCode() == 8144) {
                    isTooManyArgs = true;
                    break;
                }
                if (cause.getMessage() != null && cause.getMessage().contains("8144")) {
                    isTooManyArgs = true;
                    break;
                }
                cause = cause.getCause();
            }

            if (isTooManyArgs) {
                // Call legacy 2-parameter procedure
                result = jdbcTemplate.call(connection -> {
                    var callableStatement = connection.prepareCall("{call LoginAndSetCookie(?, ?)}");
                    callableStatement.setString(1, usernameOrEmail);
                    callableStatement.setString(2, password);
                    return callableStatement;
                }, new ArrayList<>());
            } else {
                throw e;
            }
        }

        Map<String, Object> response = new HashMap<>();
        if (result.containsKey("#result-set-1")) {
            List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
            if (!resultSet.isEmpty()) {
                Map<String, Object> row = resultSet.getFirst();
                for (String key : row.keySet()) {
                    String lowerKey = key.toLowerCase();
                    Object value = row.get(key);
                    switch (lowerKey) {
                        case "result" -> response.put("success", value);
                        case "message" -> response.put("message", value);
                        case "nickname" -> response.put("nickname", value);
                        case "cookie" -> response.put("cookie", value != null ? value.toString() : null);
                        case "isbanned" -> response.put("isBanned", value);
                        case "banreason" -> response.put("banReason", value);
                        case "isdeleted" -> response.put("isDeleted", value);
                        case "recoveryeligible" -> response.put("recoveryEligible", value);
                        case "remainingseconds" -> response.put("remainingSeconds", value);
                        case "recoverydeadline" -> response.put("recoveryDeadline", value);
                        case "userid" -> response.put("userId", value);
                    }
                }

                Object isDeletedVal = response.get("isDeleted");
                boolean isDeleted = Boolean.TRUE.equals(isDeletedVal) ||
                        (isDeletedVal instanceof Number && ((Number) isDeletedVal).intValue() == 1) ||
                        "true".equalsIgnoreCase(String.valueOf(isDeletedVal));

                if (isDeleted) {
                    Object eligibleVal = response.get("recoveryEligible");
                    boolean recoveryEligible = Boolean.TRUE.equals(eligibleVal) ||
                            (eligibleVal instanceof Number && ((Number) eligibleVal).intValue() == 1) ||
                            "true".equalsIgnoreCase(String.valueOf(eligibleVal));

                    UUID deletedUserId = null;
                    if (response.get("userId") != null) {
                        try {
                            deletedUserId = UUID.fromString(response.get("userId").toString());
                        } catch (IllegalArgumentException ignored) {}
                    }

                    if (recoveryEligible && deletedUserId != null) {
                        long remainingSeconds = 0;
                        Object remObj = response.get("remainingSeconds");
                        if (remObj instanceof Number num) {
                            remainingSeconds = Math.max(0L, num.longValue());
                        }
                        UUID recoveryToken = issueRecoveryToken(deletedUserId);
                        response.put("success", false);
                        response.put("recoveryRequired", true);
                        response.put("accountDeleted", false);
                        response.put("recoveryToken", recoveryToken.toString());
                        response.put("remainingSeconds", remainingSeconds);
                        response.put("recoveryDeadline", Instant.now().plusSeconds(remainingSeconds).toString());
                    } else {
                        if (deletedUserId != null) {
                            try {
                                jdbcTemplate.update(
                                        "UPDATE [dbo].[DeletedAccounts] SET Status = 'DELETED', FinalizedAt = ISNULL(FinalizedAt, GETDATE()), RecoveryToken = NULL, RecoveryTokenExpiresAt = NULL WHERE UserId = ? AND Status = 'PENDING_DELETION'",
                                        deletedUserId);
                            } catch (Exception ignored) {}
                        }
                        response.put("success", false);
                        response.put("recoveryRequired", false);
                        response.put("accountDeleted", true);
                    }
                    response.remove("userId");
                    return response;
                }

                // If fallback legacy call succeeded, record token in UserSession as 'bldizi'
                Object successObj = response.get("success");
                boolean isSuccess = Boolean.TRUE.equals(successObj) || (successObj instanceof Number && ((Number) successObj).intValue() == 1);
                if (isSuccess && response.get("cookie") != null) {
                    try {
                        UUID token = UUID.fromString(response.get("cookie").toString());
                        UUID userId = findUserIdByCookie(token.toString());
                        if (userId != null) {
                            jdbcTemplate.update("""
                                IF EXISTS (SELECT 1 FROM sys.tables WHERE name = 'UserSession')
                                BEGIN
                                    INSERT INTO [dbo].[UserSession] ([UserId], [Token], [Platform], [CreatedAt], [LastActiveAt])
                                    VALUES (?, ?, 'bldizi', GETDATE(), GETDATE());
                                END
                            """, userId, token);
                        }
                    } catch (Exception ignored) {
                    }
                }

                return response;
            }
        }

        response.put("success", false);
        response.put("message", "Giriş işlemi başarısız oldu.");
        return response;
    }

    /**
     * Cleans up user session from DB (UserSession table and Person.cookie) on logout.
     */
    public void logoutUser(String cookie) {
        if (cookie == null || cookie.isBlank()) return;
        try {
            UUID token = UUID.fromString(cookie.trim());
            // 1. Delete from UserSession
            try {
                jdbcTemplate.update("DELETE FROM [dbo].[UserSession] WHERE [Token] = ?", token);
            } catch (Exception ignored) {
            }

            // 2. Clear from Person.cookie if matching
            try {
                jdbcTemplate.update("UPDATE [dbo].[Person] SET cookie = NULL WHERE cookie = ?", token);
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> registerUser(Person person) {
        Map<String, Object> result = jdbcTemplate.call(connection -> {
            var callableStatement = connection.prepareCall("{call RegisterUser(?, ?, ?, ?, ?)}");
            callableStatement.setString(1, person.getNickname());
            callableStatement.setString(2, person.getName());
            callableStatement.setString(3, person.getSurname());
            callableStatement.setString(4, person.getEmail());
            callableStatement.setString(5, person.getPassword());
            return callableStatement;
        }, new ArrayList<>());

        Map<String, Object> response = new HashMap<>();
        if (result.containsKey("#result-set-1")) {
            List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
            if (!resultSet.isEmpty()) {
                Map<String, Object> row = resultSet.getFirst();
                response.put("success", row.get("Result"));
                response.put("message", row.get("Message"));
                response.put("nickname", row.get("Nickname"));
                Object cookie = row.get("Cookie");
                response.put("cookie", cookie != null ? cookie.toString() : null);
                return response;
            }
        }

        response.put("success", false);
        response.put("message", "Kayıt işlemi tamamlanamadı.");
        return response;
    }

    public Optional<Person> findById(UUID id) {
        if (id == null) return Optional.empty();
        ensureSchema();
        String sql = "SELECT ID, nickname, name, surname, email, password, isBanned, banReason, role, allowMessages, isVerified, bio, createdAt, showWatchHistory, showLists, showComments, showRequests, isProfilePublic, blAvatarFrame AS avatarFrame, blProfileTitle AS profileTitle, blFrameColor AS frameColor, blBannerTheme AS bannerTheme, blBannerColor1 AS bannerColor1, blBannerColor2 AS bannerColor2, blNickColor AS nickColor, blNickGlow AS nickGlow, isDeleted, deletedAt, deletionScheduledFor FROM [Person] WHERE ID = ?";
        List<Person> list = jdbcTemplate.query(sql, (rs, rowNum) -> mapFullPerson(rs), id.toString());
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }

    public Optional<Person> findByNickname(String nickname) {
        if (nickname == null || nickname.isBlank()) return Optional.empty();
        ensureSchema();
        String sql = "SELECT ID, nickname, name, surname, email, password, isBanned, banReason, role, allowMessages, isVerified, bio, createdAt, showWatchHistory, showLists, showComments, showRequests, isProfilePublic, blAvatarFrame AS avatarFrame, blProfileTitle AS profileTitle, blFrameColor AS frameColor, blBannerTheme AS bannerTheme, blBannerColor1 AS bannerColor1, blBannerColor2 AS bannerColor2, blNickColor AS nickColor, blNickGlow AS nickGlow, isDeleted, deletedAt, deletionScheduledFor FROM [Person] WHERE nickname = ?";
        List<Person> list = jdbcTemplate.query(sql, (rs, rowNum) -> mapFullPerson(rs), nickname.trim());
        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }

    public Optional<Person> findByNicknameOrEmail(String usernameOrEmail) {
        ensureSchema();
        String sql = "SELECT TOP 1 ID, nickname, name, surname, email, password, isBanned, banReason, role, allowMessages, isVerified, bio, createdAt, showWatchHistory, showLists, showComments, showRequests, isProfilePublic, blAvatarFrame AS avatarFrame, blProfileTitle AS profileTitle, blFrameColor AS frameColor, blBannerTheme AS bannerTheme, blBannerColor1 AS bannerColor1, blBannerColor2 AS bannerColor2, blNickColor AS nickColor, blNickGlow AS nickGlow, isDeleted, deletedAt, deletionScheduledFor FROM [Person] WHERE nickname = ? OR email = ?";
        List<Person> list = jdbcTemplate.query(sql, (rs, rowNum) -> mapFullPerson(rs), usernameOrEmail, usernameOrEmail);

        return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
    }

    private Person mapFullPerson(java.sql.ResultSet rs) throws SQLException {
        Person p = new Person();
        p.setId(UUID.fromString(rs.getString("ID")));
        p.setNickname(rs.getString("nickname"));
        p.setName(rs.getString("name"));
        p.setSurname(rs.getString("surname"));
        p.setEmail(rs.getString("email"));
        p.setPassword(rs.getString("password"));
        p.setBanned(rs.getBoolean("isBanned"));
        p.setBanReason(rs.getString("banReason"));
        p.setRole(rs.getString("role"));
        p.setAllowMessages(rs.getBoolean("allowMessages"));
        p.setVerified(rs.getBoolean("isVerified"));
        p.setBio(rs.getString("bio"));
        java.sql.Timestamp createdTs = rs.getTimestamp("createdAt");
        if (createdTs != null) {
            p.setCreatedAt(createdTs.toInstant());
        }
        Object histObj = rs.getObject("showWatchHistory");
        p.setShowWatchHistory(histObj == null || rs.getBoolean("showWatchHistory"));
        Object listsObj = rs.getObject("showLists");
        p.setShowLists(listsObj == null || rs.getBoolean("showLists"));
        Object commentsObj = rs.getObject("showComments");
        p.setShowComments(commentsObj == null || rs.getBoolean("showComments"));
        Object reqObj = rs.getObject("showRequests");
        p.setShowRequests(reqObj == null || rs.getBoolean("showRequests"));
        Object pubObj = rs.getObject("isProfilePublic");
        p.setProfilePublic(pubObj == null || rs.getBoolean("isProfilePublic"));
        p.setAvatarFrame(rs.getString("avatarFrame"));
        p.setProfileTitle(rs.getString("profileTitle"));
        p.setFrameColor(rs.getString("frameColor"));
        p.setBannerTheme(rs.getString("bannerTheme"));
        p.setBannerColor1(rs.getString("bannerColor1"));
        p.setBannerColor2(rs.getString("bannerColor2"));
        p.setNickColor(rs.getString("nickColor"));
        p.setNickGlow(rs.getString("nickGlow"));
        try {
            Object delObj = rs.getObject("isDeleted");
            p.setDeleted(delObj != null && rs.getBoolean("isDeleted"));
            java.sql.Timestamp delTs = rs.getTimestamp("deletedAt");
            if (delTs != null) p.setDeletedAt(delTs.toInstant());
            java.sql.Timestamp schedTs = rs.getTimestamp("deletionScheduledFor");
            if (schedTs != null) p.setDeletionScheduledFor(schedTs.toInstant());
        } catch (Exception ignored) {}
        return p;
    }

    public Map<String, Object> getUserInfoByCookie(String cookie) {
        if (cookie == null || cookie.isBlank()) return null;
        try {
            ensureSchema();
            UUID cookieUuid = UUID.fromString(cookie.trim());
            String sql = """
                SELECT TOP 1 P.ID, P.nickname, P.name, P.surname, P.email, P.isBanned, P.banReason, P.role, P.allowMessages, P.isVerified, P.bio, P.createdAt, P.showWatchHistory, P.showLists, P.showComments, P.showRequests, P.isProfilePublic, P.blAvatarFrame AS avatarFrame, P.blProfileTitle AS profileTitle, P.blFrameColor AS frameColor, P.blBannerTheme AS bannerTheme, P.blBannerColor1 AS bannerColor1, P.blBannerColor2 AS bannerColor2, P.blNickColor AS nickColor, P.blNickGlow AS nickGlow
                FROM [Person] P
                WHERE ISNULL(P.isDeleted, 0) = 0 AND (P.cookie = ? OR EXISTS (
                    SELECT 1 FROM [dbo].[UserSession] US
                    WHERE US.UserId = P.ID AND US.Token = ?
                ))
            """;
            return jdbcTemplate.queryForMap(sql, cookieUuid, cookieUuid);
        } catch (Exception e) {
            return null;
        }
    }

    public UUID findUserIdByCookie(String cookie) {
        if (cookie == null || cookie.isBlank()) return null;
        try {
            UUID cookieUuid = UUID.fromString(cookie.trim());
            String sql = "SELECT [dbo].[ResolveUserIdByCookie](?)";
            String userIdStr = jdbcTemplate.queryForObject(sql, String.class, cookieUuid);
            return userIdStr != null ? UUID.fromString(userIdStr) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Creates a short-lived SSO Ticket for cross-domain single sign-on.
     */
    @SuppressWarnings("unchecked")
    public String createSsoTicket(String cookie, String targetPlatform) {
        if (cookie == null || cookie.isBlank()) return null;
        try {
            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall("{call CreateSsoTicket(?, ?)}");
                callableStatement.setObject(1, UUID.fromString(cookie.trim()));
                callableStatement.setString(2, targetPlatform != null ? targetPlatform : "whodatidols");
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!rows.isEmpty()) {
                    Map<String, Object> row = rows.getFirst();
                    Object res = row.get("Result");
                    boolean success = Boolean.TRUE.equals(res) || (res instanceof Number && ((Number) res).intValue() == 1);
                    if (success && row.get("Ticket") != null) {
                        return row.get("Ticket").toString();
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("createSsoTicket error: " + e.getMessage());
        }
        return null;
    }

    /**
     * Consumes an SSO Ticket, creates a platform session and returns user info + new cookie.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> consumeSsoTicket(String ticket, String platform) {
        Map<String, Object> response = new HashMap<>();
        if (ticket == null || ticket.isBlank()) {
            response.put("success", false);
            response.put("message", "Geçersiz bilet.");
            return response;
        }
        try {
            String targetPlatform = (platform != null && !platform.isBlank()) ? platform : "bldizi";
            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall("{call ConsumeSsoTicket(?, ?)}");
                callableStatement.setObject(1, UUID.fromString(ticket.trim()));
                callableStatement.setString(2, targetPlatform);
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!rows.isEmpty()) {
                    Map<String, Object> row = rows.getFirst();
                    for (String key : row.keySet()) {
                        String lower = key.toLowerCase();
                        switch (lower) {
                            case "result" -> response.put("success", row.get(key));
                            case "message" -> response.put("message", row.get(key));
                            case "cookie" -> response.put("cookie", row.get(key) != null ? row.get(key).toString() : null);
                            case "nickname" -> response.put("nickname", row.get(key));
                            case "userid" -> response.put("userId", row.get(key));
                        }
                        response.put(key, row.get(key));
                    }
                    return response;
                }
            }
        } catch (Exception e) {
            response.put("success", false);
            response.put("message", e.getMessage());
        }
        return response;
    }

    public Map<String, Object> updatePasswordByCookie(String cookie, String newPassword) {
        try {
            String sql = "EXEC UpdatePasswordByCookie @cookie = ?, @password = ?";
            Map<String, Object> row = jdbcTemplate.queryForMap(sql, UUID.fromString(cookie.trim()), newPassword);
            boolean result = row.containsKey("Result") && (row.get("Result").equals(1) || Boolean.TRUE.equals(row.get("Result")));
            String message = row.getOrDefault("Message", "Şifre güncellendi.").toString();
            Map<String, Object> response = new HashMap<>();
            response.put("Result", result);
            response.put("success", result);
            response.put("Message", message);
            response.put("message", message);
            return response;
        } catch (Exception e) {
            Map<String, Object> response = new HashMap<>();
            response.put("Result", false);
            response.put("success", false);
            response.put("Message", e.getMessage());
            response.put("message", e.getMessage());
            return response;
        }
    }

    public Map<String, Object> updateProfileByCookie(String cookie, String nickname, String name, String surname, String email) {
        String sql = "EXEC UpdateUserProfile @cookie = ?, @nickname = ?, @name = ?, @surname = ?, @email = ?";

        // Before updating, check if email changed to reset verification
        try {
            Map<String, Object> currentUser = getUserInfoByCookie(cookie);
            if (currentUser != null) {
                String currentEmail = (String) currentUser.get("email");
                if (currentEmail != null && !currentEmail.equalsIgnoreCase(email)) {
                    jdbcTemplate.update("UPDATE [Person] SET isVerified = 0 WHERE ID = [dbo].[ResolveUserIdByCookie](?)",
                            UUID.fromString(cookie.trim()));
                }
            }
        } catch (Exception ignored) {
        }

        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(sql, UUID.fromString(cookie.trim()), nickname, name, surname, email);
            boolean result = row.containsKey("Result") && (row.get("Result").equals(1) || Boolean.TRUE.equals(row.get("Result")));
            return Map.of("success", result, "message", row.getOrDefault("Message", "Profil güncellendi."));
        } catch (Exception e) {
            return Map.of("success", false, "message", e.getMessage());
        }
    }

    public void updateAllowMessagesByCookie(String cookie, boolean allow) {
        try {
            String sql = "UPDATE [Person] SET allowMessages = ? WHERE ID = [dbo].[ResolveUserIdByCookie](?)";
            jdbcTemplate.update(sql, allow ? 1 : 0, UUID.fromString(cookie.trim()));
        } catch (Exception ignored) {
        }
    }

    public List<Person> searchUsersForMessaging(String query, String excludeNickname) {
        String sql = "SELECT ID, nickname, name, surname, role, isVerified FROM [Person] " +
                "WHERE (nickname LIKE ? OR name LIKE ? OR surname LIKE ?) " +
                "AND (allowMessages = 1 OR allowMessages IS NULL) " +
                "AND (isBanned = 0 OR isBanned IS NULL) " +
                "AND (isDeleted = 0 OR isDeleted IS NULL) " +
                "AND nickname != ? " +
                "ORDER BY nickname ASC";
        String searchPattern = "%" + query + "%";
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Person p = new Person();
            p.setId(UUID.fromString(rs.getString("ID")));
            p.setNickname(rs.getString("nickname"));
            p.setName(rs.getString("name"));
            p.setSurname(rs.getString("surname"));
            p.setRole(rs.getString("role"));
            p.setVerified(rs.getBoolean("isVerified"));
            return p;
        }, searchPattern, searchPattern, searchPattern, excludeNickname);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> generateResetCode(String nicknameOrEmail) {
        try {
            String code = String.format("%06d", new Random().nextInt(1000000));

            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall(CALL_VERIFY_GENERATE_CODE);
                callableStatement.setString(1, nicknameOrEmail);
                callableStatement.setString(2, null);
                callableStatement.setString(3, null);
                callableStatement.setString(4, code);
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!resultSet.isEmpty()) {
                    Map<String, Object> responseMap = resultSet.getFirst();
                    boolean isSuccess = (boolean) responseMap.get("Result");

                    if (isSuccess && responseMap.containsKey("Email")) {
                        String email = (String) responseMap.get("Email");
                        if (email != null && !email.isEmpty()) {
                            try {
                                emailService.sendVerificationCode(email, code);
                            } catch (Exception e) {
                                return Map.of("Result", false, "Message", "E-posta gönderimi başarısız: " + e.getMessage());
                            }
                        }
                    }

                    return Map.of("Result", responseMap.get("Result"), "Message", responseMap.get("Message"));
                }
            }
            return Map.of("Result", false, "Message", "Bir hata oluştu");
        } catch (Exception e) {
            return Map.of("Result", false, "Message", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> generateEmailVerificationCode(String nickname) {
        try {
            String code = String.format("%06d", new Random().nextInt(1000000));

            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall(CALL_VERIFY_GENERATE_CODE);
                callableStatement.setString(1, nickname);
                callableStatement.setString(2, null);
                callableStatement.setString(3, null);
                callableStatement.setString(4, code);
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!resultSet.isEmpty()) {
                    Map<String, Object> responseMap = resultSet.getFirst();
                    boolean isSuccess = (boolean) responseMap.get("Result");

                    if (isSuccess && responseMap.containsKey("Email")) {
                        String email = (String) responseMap.get("Email");
                        if (email != null && !email.isEmpty()) {
                            try {
                                emailService.sendVerificationCode(email, code);
                            } catch (Exception e) {
                                return Map.of("success", false, "Result", false, "message", "E-posta gönderimi başarısız: " + e.getMessage());
                            }
                        }
                    }

                    Map<String, Object> cleanResponse = new HashMap<>();
                    cleanResponse.put("Result", responseMap.get("Result"));
                    cleanResponse.put("Message", responseMap.get("Message"));
                    cleanResponse.put("success", responseMap.get("Result"));
                    return cleanResponse;
                }
            }
            return Map.of("success", false, "Result", false, "message", "Bir hata oluştu.");
        } catch (Exception e) {
            return Map.of("success", false, "Result", false, "message", e.getMessage());
        }
    }

    public Map<String, Object> verifyEmailCode(String nickname, String code) {
        try {
            Map<String, Object> verifyResult = verifyResetCode(nickname, code);

            boolean isSuccess = false;
            if (verifyResult.containsKey("Result") && verifyResult.get("Result") instanceof Boolean) {
                isSuccess = (boolean) verifyResult.get("Result");
            }

            if (isSuccess) {
                jdbcTemplate.update("UPDATE [Person] SET isVerified = 1 WHERE nickname = ?",
                        nickname);
                jdbcTemplate.update(
                        "DELETE FROM [VerificationCode] WHERE ID = (SELECT ID FROM [Person] WHERE nickname = ?)",
                        nickname);

                return Map.of("success", true, "message", "Hesabınız başarıyla doğrulandı!");
            } else {
                return Map.of("success", false, "message", "Geçersiz veya süresi dolmuş kod.");
            }
        } catch (Exception e) {
            return Map.of("success", false, "message", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> verifyResetCode(String nicknameOrEmail, String code) {
        try {
            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall(CALL_VERIFY_GENERATE_CODE);
                callableStatement.setString(1, nicknameOrEmail);
                callableStatement.setString(2, code);
                callableStatement.setString(3, null);
                callableStatement.setString(4, null);
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!resultSet.isEmpty()) {
                    return resultSet.getFirst();
                }
            }
            return Map.of("Result", false, "Message", "Doğrulama başarısız");
        } catch (Exception e) {
            return Map.of("Result", false, "Message", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> resetPassword(String nicknameOrEmail, String code, String newPassword) {
        try {
            Map<String, Object> result = jdbcTemplate.call(connection -> {
                var callableStatement = connection.prepareCall(CALL_VERIFY_GENERATE_CODE);
                callableStatement.setString(1, nicknameOrEmail);
                callableStatement.setString(2, code);
                callableStatement.setString(3, newPassword);
                callableStatement.setString(4, null);
                return callableStatement;
            }, new ArrayList<>());

            if (result.containsKey("#result-set-1")) {
                List<Map<String, Object>> resultSet = (List<Map<String, Object>>) result.get("#result-set-1");
                if (!resultSet.isEmpty()) {
                    return resultSet.getFirst();
                }
            }
            return Map.of("Result", false, "Message", "Şifre sıfırlama başarısız");
        } catch (Exception e) {
            return Map.of("Result", false, "Message", e.getMessage());
        }
    }

    public void updateBio(UUID userId, String bio) {
        ensureSchema();
        String sql = "UPDATE [Person] SET bio = ? WHERE ID = ?";
        jdbcTemplate.update(sql, bio, userId.toString());
    }

    public void updatePrivacySettings(UUID userId, boolean isProfilePublic, boolean showWatchHistory, boolean showLists,
                                      boolean showComments, boolean showRequests) {
        ensureSchema();
        String sql = "UPDATE [Person] SET isProfilePublic = ?, showWatchHistory = ?, showLists = ?, showComments = ?, showRequests = ? WHERE ID = ?";
        jdbcTemplate.update(sql, isProfilePublic ? 1 : 0, showWatchHistory ? 1 : 0, showLists ? 1 : 0,
                showComments ? 1 : 0, showRequests ? 1 : 0, userId.toString());
    }

    public void updateCosmetics(UUID userId, String avatarFrame, String profileTitle) {
        ensureSchema();
        String sql = "UPDATE [Person] SET blAvatarFrame = ?, blProfileTitle = ? WHERE ID = ?";
        jdbcTemplate.update(sql, avatarFrame, profileTitle, userId.toString());
    }

    public void updateCosmetics(UUID userId,
                                String avatarFrame,
                                String profileTitle,
                                String frameColor,
                                String bannerTheme,
                                String bannerColor1,
                                String bannerColor2,
                                String nickColor,
                                String nickGlow) {
        ensureSchema();
        String sql = "UPDATE [Person] SET blAvatarFrame = ?, blProfileTitle = ?, blFrameColor = ?, blBannerTheme = ?, blBannerColor1 = ?, blBannerColor2 = ?, blNickColor = ?, blNickGlow = ? WHERE ID = ?";
        jdbcTemplate.update(sql, avatarFrame, profileTitle, frameColor, bannerTheme, bannerColor1, bannerColor2, nickColor, nickGlow, userId.toString());
    }

    public Map<String, Object> softDeleteAccount(UUID userId, String deletedBy, String reason, int graceDays) {
        Map<String, Object> result = new HashMap<>();
        if (userId == null) {
            result.put("success", false);
            result.put("message", "Geçersiz kullanıcı.");
            return result;
        }
        ensureSchema();

        Optional<Person> personOpt = findById(userId);
        if (personOpt.isEmpty()) {
            result.put("success", false);
            result.put("message", "Kullanıcı bulunamadı.");
            return result;
        }

        Person person = personOpt.get();
        String actor = (deletedBy == null || deletedBy.isBlank()) ? "SELF" : deletedBy.trim().toUpperCase();
        String cleanReason = (reason == null || reason.isBlank()) ? null : reason.trim();
        if (cleanReason != null && cleanReason.length() > 500) {
            cleanReason = cleanReason.substring(0, 500);
        }

        int effectiveGraceDays = Math.max(0, graceDays);
        boolean isRecoverable = effectiveGraceDays > 0;
        String status = isRecoverable ? "PENDING_DELETION" : "DELETED";

        try { jdbcTemplate.update("DELETE FROM [dbo].[UserSession] WHERE UserId = ?", userId); } catch (Exception ignored) {}
        try { jdbcTemplate.update("DELETE FROM [dbo].[SsoTicket] WHERE UserId = ?", userId); } catch (Exception ignored) {}
        try { jdbcTemplate.update("DELETE FROM [dbo].[VerificationCode] WHERE ID = ?", userId); } catch (Exception ignored) {}
        try { jdbcTemplate.update("DELETE FROM [dbo].[PushSubscriptions] WHERE UserId = ?", userId); } catch (Exception ignored) {}
        try { jdbcTemplate.update("DELETE FROM [dbo].[PushOutbox] WHERE UserId = ?", userId); } catch (Exception ignored) {}

        jdbcTemplate.update(
                "UPDATE [Person] SET isDeleted = 1, deletedAt = GETDATE(), deletionScheduledFor = DATEADD(DAY, ?, GETDATE()), cookie = NULL WHERE ID = ?",
                effectiveGraceDays, userId.toString());

        jdbcTemplate.update(
                "UPDATE [dbo].[DeletedAccounts] SET RecoveryToken = NULL, RecoveryTokenExpiresAt = NULL WHERE UserId = ? AND Status = 'PENDING_DELETION'",
                userId);

        java.sql.Timestamp originalCreatedTs = person.getCreatedAt() != null ? java.sql.Timestamp.from(person.getCreatedAt()) : null;
        jdbcTemplate.update("""
                INSERT INTO [dbo].[DeletedAccounts]
                    ([UserId], [Nickname], [Name], [Surname], [Email], [Role], [IsVerified], [IsBanned], [BanReason], [Bio],
                     [OriginalCreatedAt], [DeletedAt], [RecoveryDeadline], [FinalizedAt], [DeletedBy], [DeletedReason], [Status])
                VALUES
                    (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, GETDATE(), DATEADD(DAY, ?, GETDATE()),
                     CASE WHEN ? = 0 THEN GETDATE() ELSE NULL END, ?, ?, ?)
                """,
                userId, person.getNickname(), person.getName(), person.getSurname(), person.getEmail(),
                person.getRole(), person.isVerified() ? 1 : 0, person.isBanned() ? 1 : 0, person.getBanReason(),
                person.getBio(), originalCreatedTs, effectiveGraceDays, effectiveGraceDays, actor, cleanReason, status);

        result.put("success", true);
        result.put("graceDays", effectiveGraceDays);
        result.put("recoveryDeadline", Instant.now().plusSeconds(effectiveGraceDays * 86400L).toString());
        result.put("message", isRecoverable
                ? "Hesabınız silinme sürecine alındı ve silinen hesaplar arşivine kaydedildi. " + effectiveGraceDays + " gün içinde tekrar giriş yaparak hesabınızı kurtarabilirsiniz."
                : "Hesap silinen hesaplar arşivine taşındı.");
        return result;
    }

    private UUID issueRecoveryToken(UUID userId) {
        ensureSchema();
        UUID token = UUID.randomUUID();
        int updated = jdbcTemplate.update("""
                UPDATE [dbo].[DeletedAccounts]
                SET RecoveryToken = ?, RecoveryTokenExpiresAt = DATEADD(MINUTE, ?, GETDATE())
                WHERE ID = (
                    SELECT TOP 1 ID FROM [dbo].[DeletedAccounts]
                    WHERE UserId = ? AND Status = 'PENDING_DELETION'
                    ORDER BY DeletedAt DESC
                )
                """, token, RECOVERY_TOKEN_TTL_MINUTES, userId);

        if (updated == 0) {
            findById(userId).ifPresent(person -> {
                java.sql.Timestamp originalCreatedTs = person.getCreatedAt() != null ? java.sql.Timestamp.from(person.getCreatedAt()) : null;
                java.sql.Timestamp deletedTs = person.getDeletedAt() != null ? java.sql.Timestamp.from(person.getDeletedAt()) : new java.sql.Timestamp(System.currentTimeMillis());
                java.sql.Timestamp deadlineTs = person.getDeletionScheduledFor() != null ? java.sql.Timestamp.from(person.getDeletionScheduledFor()) : new java.sql.Timestamp(System.currentTimeMillis() + DEFAULT_RECOVERY_GRACE_DAYS * 86400_000L);
                jdbcTemplate.update("""
                        INSERT INTO [dbo].[DeletedAccounts]
                            ([UserId], [Nickname], [Name], [Surname], [Email], [Role], [IsVerified], [IsBanned], [BanReason], [Bio],
                             [OriginalCreatedAt], [DeletedAt], [RecoveryDeadline], [DeletedBy], [Status], [RecoveryToken], [RecoveryTokenExpiresAt])
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SELF', 'PENDING_DELETION', ?, DATEADD(MINUTE, ?, GETDATE()))
                        """,
                        userId, person.getNickname(), person.getName(), person.getSurname(), person.getEmail(),
                        person.getRole(), person.isVerified() ? 1 : 0, person.isBanned() ? 1 : 0, person.getBanReason(),
                        person.getBio(), originalCreatedTs, deletedTs, deadlineTs, token, RECOVERY_TOKEN_TTL_MINUTES);
            });
        }
        return token;
    }

    public Map<String, Object> recoverAccountByToken(String recoveryTokenStr, String platform) {
        Map<String, Object> response = new HashMap<>();
        if (recoveryTokenStr == null || recoveryTokenStr.isBlank()) {
            response.put("success", false);
            response.put("message", "Kurtarma anahtarı eksik.");
            return response;
        }
        UUID recoveryToken;
        try {
            recoveryToken = UUID.fromString(recoveryTokenStr.trim());
        } catch (IllegalArgumentException e) {
            response.put("success", false);
            response.put("message", "Geçersiz kurtarma anahtarı.");
            return response;
        }

        ensureSchema();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT TOP 1 DA.ID AS RecordId, DA.UserId, P.nickname, ISNULL(P.isBanned, 0) AS isBanned, P.banReason
                FROM [dbo].[DeletedAccounts] DA
                INNER JOIN [dbo].[Person] P ON P.ID = DA.UserId
                WHERE DA.RecoveryToken = ?
                  AND DA.Status = 'PENDING_DELETION'
                  AND DA.RecoveryTokenExpiresAt >= GETDATE()
                  AND DA.RecoveryDeadline >= GETDATE()
                  AND P.deletionScheduledFor >= GETDATE()
                """, recoveryToken);

        if (rows.isEmpty()) {
            response.put("success", false);
            response.put("message", "Kurtarma süresi dolmuş veya geçersiz. Lütfen tekrar giriş yapmayı deneyin.");
            return response;
        }

        Map<String, Object> row = rows.getFirst();
        UUID recordId = UUID.fromString(row.get("RecordId").toString());
        UUID userId = UUID.fromString(row.get("UserId").toString());
        String nickname = row.get("nickname") != null ? row.get("nickname").toString() : "";
        Object bannedObj = row.get("isBanned");
        boolean isBanned = Boolean.TRUE.equals(bannedObj) || (bannedObj instanceof Number n && n.intValue() == 1);

        if (isBanned) {
            jdbcTemplate.update(
                    "UPDATE [dbo].[DeletedAccounts] SET RecoveryToken = NULL, RecoveryTokenExpiresAt = NULL WHERE ID = ?",
                    recordId);
            response.put("success", false);
            response.put("isBanned", true);
            response.put("banReason", row.get("banReason"));
            response.put("message", row.get("banReason") != null ? row.get("banReason").toString() : "Hesabınız askıya alınmıştır.");
            return response;
        }

        UUID newCookie = UUID.randomUUID();
        jdbcTemplate.update(
                "UPDATE [Person] SET isDeleted = 0, deletedAt = NULL, deletionScheduledFor = NULL, cookie = ? WHERE ID = ?",
                newCookie, userId.toString());

        jdbcTemplate.update(
                "UPDATE [dbo].[DeletedAccounts] SET Status = 'RESTORED', RestoredAt = GETDATE(), RestoredBy = 'SELF', RecoveryToken = NULL, RecoveryTokenExpiresAt = NULL WHERE ID = ?",
                recordId);

        jdbcTemplate.update("""
                INSERT INTO [dbo].[UserSession] ([UserId], [Token], [Platform], [CreatedAt], [LastActiveAt])
                VALUES (?, ?, ?, GETDATE(), GETDATE())
                """, userId, newCookie, platform != null ? platform : "bldizi");

        response.put("success", true);
        response.put("nickname", nickname);
        response.put("cookie", newCookie.toString());
        response.put("message", "Hesabınız başarıyla kurtarıldı! Tekrar hoş geldiniz.");
        return response;
    }

    public int finalizeExpiredDeletedAccounts() {
        ensureSchema();
        return jdbcTemplate.update("""
                UPDATE [dbo].[DeletedAccounts]
                SET Status = 'DELETED', FinalizedAt = ISNULL(FinalizedAt, GETDATE()), RecoveryToken = NULL, RecoveryTokenExpiresAt = NULL
                WHERE Status = 'PENDING_DELETION' AND RecoveryDeadline < GETDATE()
                """);
    }
}
