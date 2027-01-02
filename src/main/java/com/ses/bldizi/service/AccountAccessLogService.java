package com.ses.bldizi.service;

import com.ses.bldizi.repository.PersonRepository;
import com.ses.bldizi.util.ClientAccessHelper;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.*;

@Service
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class AccountAccessLogService {

    private static final long ACTIVITY_THROTTLE_MS = 30L * 60L * 1000L;
    private static final int MAX_THROTTLE_CACHE = 20_000;
    private static volatile boolean schemaEnsured = false;

    private final JdbcTemplate jdbcTemplate;
    private final PersonRepository personRepository;
    private final ConcurrentHashMap<String, Long> activityThrottle = new ConcurrentHashMap<>();
    private final ExecutorService executor = new ThreadPoolExecutor(
            1, 1,
            0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(512),
            r -> {
                Thread t = new Thread(r, "bldizi-account-log-writer");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy()
    );

    @Autowired
    public AccountAccessLogService(JdbcTemplate jdbcTemplate, PersonRepository personRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.personRepository = personRepository;
        ensureSchema();
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public void ensureSchema() {
        if (schemaEnsured) return;
        synchronized (AccountAccessLogService.class) {
            if (schemaEnsured) return;
            try {
                jdbcTemplate.execute("""
                    IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[WhoDatIdols].[dbo].[UserAccessLog]') AND type in (N'U'))
                    BEGIN
                        CREATE TABLE [WhoDatIdols].[dbo].[UserAccessLog] (
                            [ID] UNIQUEIDENTIFIER NOT NULL DEFAULT NEWID() PRIMARY KEY,
                            [UserId] UNIQUEIDENTIFIER NOT NULL,
                            [IpAddress] NVARCHAR(64) NOT NULL,
                            [Platform] NVARCHAR(32) NOT NULL DEFAULT 'whodatidols',
                            [EventType] NVARCHAR(32) NOT NULL DEFAULT 'ACTIVITY',
                            [UserAgentHash] NVARCHAR(64) NOT NULL DEFAULT '',
                            [DeviceSummary] NVARCHAR(120) NULL,
                            [DeviceToken] NVARCHAR(64) NOT NULL DEFAULT '',
                            [FirstSeenAt] DATETIME2 NOT NULL DEFAULT SYSUTCDATETIME(),
                            [LastSeenAt] DATETIME2 NOT NULL DEFAULT SYSUTCDATETIME(),
                            [HitCount] INT NOT NULL DEFAULT 1,
                            CONSTRAINT [FK_UserAccessLog_Person] FOREIGN KEY ([UserId]) REFERENCES [WhoDatIdols].[dbo].[Person]([ID]) ON DELETE CASCADE
                        );
                        CREATE NONCLUSTERED INDEX [IX_UserAccessLog_IpAddress] ON [WhoDatIdols].[dbo].[UserAccessLog]([IpAddress], [UserId]);
                        CREATE NONCLUSTERED INDEX [IX_UserAccessLog_UserId] ON [WhoDatIdols].[dbo].[UserAccessLog]([UserId], [LastSeenAt] DESC);
                        CREATE NONCLUSTERED INDEX [IX_UserAccessLog_DeviceToken] ON [WhoDatIdols].[dbo].[UserAccessLog]([DeviceToken], [UserId]) WHERE [DeviceToken] <> '';
                    END
                """);
                schemaEnsured = true;
            } catch (Exception e) {
                System.err.println("BLDizi AccountAccessLogService.ensureSchema warning: " + e.getMessage());
            }
        }
    }

    public void recordAuthEvent(HttpServletRequest request,
                                HttpServletResponse response,
                                Object userIdHint,
                                String cookieVal,
                                String eventType) {
        if (request == null) return;
        String ip = ClientAccessHelper.extractClientIp(request);
        if (!ClientAccessHelper.isTrackableIp(ip)) return;

        String deviceToken = ClientAccessHelper.getOrCreateDeviceToken(request, response);
        String ua = request.getHeader("User-Agent");
        String uaHash = ClientAccessHelper.hashUserAgent(ua);
        String summary = ClientAccessHelper.summarizeUserAgent(ua);
        UUID parsedHint = tryParseUuid(userIdHint);

        enqueueWrite(parsedHint, cookieVal, ip, eventType, uaHash, summary, deviceToken);
    }

    public void recordActivity(HttpServletRequest request, UUID userId) {
        if (request == null || userId == null) return;
        String ip = ClientAccessHelper.extractClientIp(request);
        if (!ClientAccessHelper.isTrackableIp(ip)) return;

        String deviceToken = ClientAccessHelper.readDeviceToken(request);
        String ua = request.getHeader("User-Agent");
        String uaHash = ClientAccessHelper.hashUserAgent(ua);
        String throttleKey = userId + "|" + ip + "|bldizi|" + uaHash + "|" + deviceToken;

        long now = System.currentTimeMillis();
        Long last = activityThrottle.get(throttleKey);
        if (last != null && (now - last) < ACTIVITY_THROTTLE_MS) {
            return;
        }
        if (activityThrottle.size() > MAX_THROTTLE_CACHE) {
            activityThrottle.entrySet().removeIf(e -> (now - e.getValue()) > ACTIVITY_THROTTLE_MS);
            if (activityThrottle.size() > MAX_THROTTLE_CACHE) {
                activityThrottle.clear();
            }
        }
        activityThrottle.put(throttleKey, now);

        String summary = ClientAccessHelper.summarizeUserAgent(ua);
        enqueueWrite(userId, null, ip, "ACTIVITY", uaHash, summary, deviceToken);
    }

    private void enqueueWrite(UUID userIdHint,
                              String cookieVal,
                              String ip,
                              String eventType,
                              String uaHash,
                              String summary,
                              String deviceToken) {
        try {
            executor.execute(() -> {
                try {
                    UUID userId = userIdHint;
                    if (userId == null && cookieVal != null && !cookieVal.isBlank()) {
                        userId = personRepository.findUserIdByCookie(cookieVal.trim());
                    }
                    if (userId == null) return;
                    ensureSchema();
                    String safeEvent = (eventType == null || eventType.isBlank()) ? "ACTIVITY" : eventType.trim().toUpperCase();
                    String safeUa = uaHash == null ? "" : uaHash;
                    String safeSummary = summary == null ? "" : (summary.length() > 120 ? summary.substring(0, 120) : summary);
                    String safeDevice = deviceToken == null ? "" : (deviceToken.length() > 64 ? deviceToken.substring(0, 64) : deviceToken);

                    String upsertSql = """
                        UPDATE [WhoDatIdols].[dbo].[UserAccessLog]
                        SET LastSeenAt = SYSUTCDATETIME(),
                            HitCount = HitCount + 1,
                            DeviceSummary = CASE WHEN ? <> '' THEN ? ELSE DeviceSummary END,
                            EventType = CASE WHEN EventType = 'ACTIVITY' AND ? <> 'ACTIVITY' THEN ? ELSE EventType END
                        WHERE UserId = ? AND IpAddress = ? AND Platform = 'bldizi' AND UserAgentHash = ? AND DeviceToken = ?;

                        IF @@ROWCOUNT = 0
                        BEGIN
                            INSERT INTO [WhoDatIdols].[dbo].[UserAccessLog]
                                (UserId, IpAddress, Platform, EventType, UserAgentHash, DeviceSummary, DeviceToken, FirstSeenAt, LastSeenAt, HitCount)
                            VALUES
                                (?, ?, 'bldizi', ?, ?, ?, ?, SYSUTCDATETIME(), SYSUTCDATETIME(), 1);
                        END
                    """;

                    jdbcTemplate.update(upsertSql,
                            safeSummary, safeSummary, safeEvent, safeEvent,
                            userId, ip, safeUa, safeDevice,
                            userId, ip, safeEvent, safeUa, safeSummary, safeDevice);
                } catch (Exception e) {
                    System.err.println("BLDizi AccountAccessLog write warning: " + e.getMessage());
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    private UUID tryParseUuid(Object hint) {
        if (hint == null) return null;
        if (hint instanceof UUID u) return u;
        try {
            return UUID.fromString(hint.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
