package com.ses.bldizi.repository;

import com.ses.bldizi.model.CommentViewModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection"})
public class CommentRepository {
    private final JdbcTemplate jdbcTemplate;

    public CommentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        ensureSchema();
    }

    private void ensureSchema() {
        try {
            ensureCommentColumn("ModerationStatus", "NVARCHAR(32) NULL");
            ensureCommentColumn("ModerationReason", "NVARCHAR(64) NULL");
            ensureCommentColumn("AiNote", "NVARCHAR(500) NULL");
            ensureCommentColumn("ModerationConfidence", "FLOAT NULL");
            ensureCommentColumn("ModeratedAt", "DATETIME2 NULL");
            ensureCommentColumn("BldNotifyPending", "BIT NULL DEFAULT 0");
            ensureCommentColumn("ContentTitleSnapshot", "NVARCHAR(300) NULL");
            ensureCommentColumn("ContentSlugSnapshot", "NVARCHAR(300) NULL");
        } catch (Exception ignored) {
        }
    }

    private void ensureCommentColumn(String columnName, String columnDefinition) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'Comments' AND COLUMN_NAME = ?",
                Integer.class, columnName);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE Comments ADD [" + columnName + "] " + columnDefinition);
        }
    }

    public List<CommentViewModel> getComments(UUID contentId, String cookie) {
        String sql = """
            WITH TargetContent AS (
                SELECT TRY_CAST(? AS UNIQUEIDENTIFIER) AS ID
            ),
            RelatedIDs AS (
                SELECT ID FROM TargetContent WHERE ID IS NOT NULL
                UNION
                -- For Movies: include linked Upcoming pre-release comments if any
                SELECT u.ID FROM Upcoming u
                JOIN Movie m ON m.ID IN (SELECT ID FROM TargetContent)
                WHERE u.Name COLLATE Latin1_General_CI_AI = m.Name COLLATE Latin1_General_CI_AI
                   OR u.ReferenceId = m.ID
                UNION
                SELECT u.ReferenceId FROM Upcoming u JOIN TargetContent t ON u.ID = t.ID WHERE u.ReferenceId IS NOT NULL
                UNION
                SELECT m.ID FROM Movie m JOIN Upcoming u ON m.Name COLLATE Latin1_General_CI_AI = u.Name COLLATE Latin1_General_CI_AI JOIN TargetContent t ON u.ID = t.ID
                UNION
                -- For Series when queried directly (NOT when watching a specific episode): include linked Upcoming pre-release comments
                SELECT u.ID FROM Upcoming u
                JOIN Series s ON s.ID IN (SELECT ID FROM TargetContent)
                WHERE (u.Name COLLATE Latin1_General_CI_AI = s.Name COLLATE Latin1_General_CI_AI
                   OR u.ReferenceId = s.ID)
                   AND NOT EXISTS (SELECT 1 FROM Episode ep WHERE ep.ID IN (SELECT ID FROM TargetContent))
                UNION
                SELECT s.ID FROM Series s 
                JOIN Upcoming u ON s.Name COLLATE Latin1_General_CI_AI = u.Name COLLATE Latin1_General_CI_AI 
                JOIN TargetContent t ON u.ID = t.ID
                WHERE NOT EXISTS (SELECT 1 FROM Episode ep WHERE ep.ID IN (SELECT ID FROM TargetContent))
            )
            SELECT
                c.ID, c.Text as comment, c.CreatedAt as date, c.Spoiler,
                COALESCE(p.Nickname, c.Nickname) as nickname,
                c.UserId as authorId,
                c.LikeCount,
                c.ParentId,
                c.ContentId,
                CASE WHEN cl.UserId IS NOT NULL THEN 1 ELSE 0 END as isLiked,
                CASE WHEN c.UserId = p_me.ID THEN 1 ELSE 0 END as isAuthor,
                c.IsApproved,
                p.Role,
                p.isVerified,
                p.blNickColor AS nickColor,
                p.blNickGlow AS nickGlow
            FROM Comments c
            LEFT JOIN Person p ON c.UserId = p.ID
            LEFT JOIN Person p_me ON p_me.ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER))
            LEFT JOIN CommentLikes cl ON c.ID = cl.CommentId AND cl.UserId = p_me.ID
            WHERE c.ContentId IN (SELECT ID FROM RelatedIDs) AND (c.IsApproved = 1 OR c.UserId = p_me.ID)
            ORDER BY c.CreatedAt DESC
        """;

        List<CommentViewModel> allComments = jdbcTemplate.query(sql, new CommentRowMapper(),
                contentId != null ? contentId.toString() : null,
                cookie);

        return buildCommentTree(allComments);
    }

    private List<CommentViewModel> buildCommentTree(List<CommentViewModel> flatComments) {
        Map<UUID, CommentViewModel> map = new HashMap<>();
        List<CommentViewModel> roots = new ArrayList<>();

        for (CommentViewModel c : flatComments) {
            map.put(c.getId(), c);
            if (c.getReplies() == null) {
                c.setReplies(new ArrayList<>());
            }
        }

        for (CommentViewModel c : flatComments) {
            if (c.getParentId() != null && map.containsKey(c.getParentId())) {
                map.get(c.getParentId()).getReplies().add(c);
            } else {
                roots.add(c);
            }
        }

        return roots;
    }

    public Map<String, Object> getReplyNotificationData(UUID parentId, String cookie, String fallbackSlug) {
        String sql = """
            SELECT 
                c.UserId as ParentAuthorId,
                p_parent.Nickname as ParentAuthorNickname,
                c.ContentId,
                COALESCE(
                    m.Name, 
                    (CASE WHEN e.ID IS NOT NULL THEN (SELECT TOP 1 s2.Name FROM Series s2 WHERE s2.ID = e.SeriesId) + ' ' + CAST(e.SeasonNumber AS VARCHAR) + '. Sezon ' + CAST(e.EpisodeNumber AS VARCHAR) + '. Bölüm' ELSE NULL END),
                    s.Name, 
                    u.Name, 
                    'İçerik'
                ) as ContentName,
                COALESCE(e.Slug, m.Slug, s.Slug, u.Slug, ?) as ContentSlug,
                p_replier.ID as ReplierId,
                p_replier.Nickname as ReplierNickname
            FROM Comments c
            JOIN Person p_parent ON c.UserId = p_parent.ID
            LEFT JOIN Movie m ON c.ContentId = m.ID
            LEFT JOIN Series s ON c.ContentId = s.ID
            LEFT JOIN Episode e ON c.ContentId = e.ID
            LEFT JOIN Upcoming u ON c.ContentId = u.ID
            CROSS JOIN (
                SELECT ID, Nickname FROM Person WHERE ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER))
            ) p_replier
            WHERE c.ID = ?
        """;
        try {
            return jdbcTemplate.queryForMap(sql, fallbackSlug, cookie, parentId.toString());
        } catch (Exception e) {
            return null;
        }
    }

    public void addComment(UUID contentId, String cookie, String text, boolean spoiler, UUID parentId) {
        addCommentWithModeration(contentId, cookie, text, spoiler, parentId,
                null, "PENDING_AI", "ANALYZING", null, null);
    }

    public UUID addCommentWithModeration(UUID contentId,
                                         String cookie,
                                         String text,
                                         boolean spoiler,
                                         UUID parentId,
                                         Boolean forceApproved,
                                         String moderationStatus,
                                         String moderationReason,
                                         String aiNote,
                                         Double confidence) {
        UUID newCommentId = UUID.randomUUID();
        boolean approvedFlag = Boolean.TRUE.equals(forceApproved);
        String sql = """
            INSERT INTO Comments (ID, ContentId, UserId, Text, Spoiler, Nickname, ParentId, IsApproved, CreatedAt,
                                  ModerationStatus, ModerationReason, AiNote, ModerationConfidence, ModeratedAt)
            SELECT ?, ?, ID, ?, ?, Nickname, ?,
            CASE
                WHEN ? = 1 THEN 1
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') THEN 1
                ELSE 0
            END,
            ?,
            CASE
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') THEN 'AUTO_APPROVED'
                ELSE ?
            END,
            CASE
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') THEN 'TRUSTED_STAFF'
                ELSE ?
            END,
            CASE
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') THEN N'Yetkili hesap yorumu otomatik onaylandı.'
                ELSE ?
            END,
            CASE
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') THEN 1.0
                ELSE ?
            END,
            CASE
                WHEN Role IN ('ADMIN', 'SUPER_ADMIN', 'KURUCU', 'GELISTIRICI') OR ? = 1 OR ? = 'PENDING_REVIEW' THEN GETUTCDATE()
                ELSE NULL
            END
            FROM Person WHERE ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER)) AND isBanned = 0
        """;
        int affected = jdbcTemplate.update(sql,
                newCommentId.toString(),
                contentId.toString(),
                text,
                spoiler,
                parentId != null ? parentId.toString() : null,
                approvedFlag ? 1 : 0,
                java.sql.Timestamp.from(Instant.now()),
                moderationStatus,
                moderationReason,
                aiNote,
                confidence,
                approvedFlag ? 1 : 0,
                moderationStatus,
                cookie);

        if (affected == 0) {
            throw new RuntimeException("Unauthorized or Banned");
        }
        captureContentSnapshot(newCommentId);
        return newCommentId;
    }

    private void captureContentSnapshot(UUID commentId) {
        if (commentId == null) return;
        try {
            jdbcTemplate.update("""
                UPDATE c
                SET c.ContentTitleSnapshot = COALESCE(
                        m.Name,
                        s.Name,
                        CASE WHEN e.ID IS NOT NULL THEN
                            COALESCE((SELECT TOP 1 s2.Name FROM Series s2 WHERE s2.ID = e.SeriesId) + ' ', '')
                            + 'S' + CAST(e.SeasonNumber AS VARCHAR) + 'E' + CAST(e.EpisodeNumber AS VARCHAR)
                        ELSE NULL END,
                        u.Name
                    ),
                    c.ContentSlugSnapshot = COALESCE(m.Slug, e.Slug, s.Slug, u.Slug)
                FROM Comments c
                LEFT JOIN Movie m ON c.ContentId = m.ID
                LEFT JOIN Series s ON c.ContentId = s.ID
                LEFT JOIN Episode e ON c.ContentId = e.ID
                LEFT JOIN Upcoming u ON c.ContentId = u.ID
                WHERE c.ID = ?
            """, commentId.toString());
        } catch (Exception ignored) {
        }
    }

    public boolean isCommentApproved(UUID commentId) {
        if (commentId == null) return false;
        try {
            Integer val = jdbcTemplate.queryForObject(
                    "SELECT CASE WHEN IsApproved = 1 THEN 1 ELSE 0 END FROM Comments WHERE ID = ?",
                    Integer.class, commentId.toString());
            return val != null && val == 1;
        } catch (Exception e) {
            return false;
        }
    }

    public void likeComment(UUID commentId, String cookie) {
        String userSql = "SELECT ID FROM Person WHERE ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER)) AND isBanned = 0";
        try {
            UUID userId = jdbcTemplate.queryForObject(userSql, UUID.class, cookie);

            if (userId == null)
                throw new RuntimeException("Unauthorized or Banned");

            String checkSql = "SELECT COUNT(*) FROM CommentLikes WHERE CommentId = ? AND UserId = ?";
            Integer count = jdbcTemplate.queryForObject(checkSql, Integer.class, commentId.toString(),
                    userId.toString());

            if (count != null && count > 0) {
                jdbcTemplate.update("DELETE FROM CommentLikes WHERE CommentId = ? AND UserId = ?",
                        commentId.toString(), userId.toString());
                jdbcTemplate.update("UPDATE Comments SET LikeCount = LikeCount - 1 WHERE ID = ?",
                        commentId.toString());
            } else {
                jdbcTemplate.update("INSERT INTO CommentLikes (CommentId, UserId) VALUES (?, ?)",
                        commentId.toString(), userId.toString());
                jdbcTemplate.update("UPDATE Comments SET LikeCount = LikeCount + 1 WHERE ID = ?",
                        commentId.toString());
            }
        } catch (Exception ignored) {
        }
    }

    public String getUserRoleByCookie(String cookie) {
        try {
            return jdbcTemplate.queryForObject("SELECT Role FROM Person WHERE ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER))", String.class, cookie);
        } catch (Exception e) {
            return "USER";
        }
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean deleteComment(UUID commentId, String cookie) {
        String role = getUserRoleByCookie(cookie);
        boolean isAdmin = "ADMIN".equalsIgnoreCase(role) || "SUPER_ADMIN".equalsIgnoreCase(role);

        String ownerSql = "SELECT UserId FROM Comments WHERE ID = ?";
        UUID ownerId;
        try {
            String ownerStr = jdbcTemplate.queryForObject(ownerSql, String.class, commentId.toString());
            if (ownerStr == null) return false;
            ownerId = UUID.fromString(ownerStr);
        } catch (Exception e) {
            return false;
        }

        if (!isAdmin) {
            String requesterIdSql = "SELECT ID FROM Person WHERE ID = [dbo].[ResolveUserIdByCookie](TRY_CAST(? AS UNIQUEIDENTIFIER))";
            UUID requesterId;
            try {
                String reqStr = jdbcTemplate.queryForObject(requesterIdSql, String.class, cookie);
                if (reqStr == null) return false;
                requesterId = UUID.fromString(reqStr);
            } catch (Exception e) {
                return false;
            }

            if (!ownerId.equals(requesterId)) {
                return false;
            }
        }

        String deleteLikesSql = """
            WITH CommentTree AS (
                SELECT ID FROM Comments WHERE ID = ?
                UNION ALL
                SELECT c.ID FROM Comments c
                INNER JOIN CommentTree ct ON c.ParentId = ct.ID
            )
            DELETE FROM CommentLikes WHERE CommentId IN (SELECT ID FROM CommentTree)
        """;

        String deleteCommentsSql = """
            WITH CommentTree AS (
                SELECT ID FROM Comments WHERE ID = ?
                UNION ALL
                SELECT c.ID FROM Comments c
                INNER JOIN CommentTree ct ON c.ParentId = ct.ID
            )
            DELETE FROM Comments WHERE ID IN (SELECT ID FROM CommentTree)
        """;

        jdbcTemplate.update(deleteLikesSql, commentId.toString());
        int affectedRows = jdbcTemplate.update(deleteCommentsSql, commentId.toString());
        return affectedRows > 0;
    }

    private static class CommentRowMapper implements RowMapper<CommentViewModel> {
        @Override
        public CommentViewModel mapRow(@org.springframework.lang.NonNull ResultSet rs, int rowNum) throws SQLException {
            CommentViewModel vm = new CommentViewModel();
            vm.setId(UUID.fromString(rs.getString("ID")));
            vm.setNickname(rs.getString("nickname"));
            vm.setComment(rs.getString("comment"));
            vm.setSpoiler(rs.getBoolean("Spoiler"));
            vm.setLikeCount(rs.getInt("LikeCount"));
            vm.setLikedByCurrentUser(rs.getInt("isLiked") > 0);
            vm.setAuthor(rs.getInt("isAuthor") > 0);

            try {
                String authorIdStr = rs.getString("authorId");
                if (authorIdStr != null) {
                    vm.setAuthorId(UUID.fromString(authorIdStr));
                }
            } catch (SQLException ignored) {
            }

            try {
                vm.setApproved(rs.getBoolean("IsApproved"));
            } catch (SQLException e) {
                vm.setApproved(true);
            }

            try {
                vm.setRole(rs.getString("Role"));
            } catch (SQLException e) {
                vm.setRole("USER");
            }

            try {
                vm.setVerified(rs.getBoolean("isVerified"));
            } catch (SQLException e) {
                vm.setVerified(false);
            }

            try {
                vm.setNickColor(rs.getString("nickColor"));
                vm.setNickGlow(rs.getString("nickGlow"));
            } catch (SQLException ignored) {
            }

            try {
                vm.setModerationStatus(rs.getString("ModerationStatus"));
            } catch (SQLException ignored) {
            }

            try {
                vm.setModerationReason(rs.getString("ModerationReason"));
            } catch (SQLException ignored) {
            }

            try {
                vm.setAiNote(rs.getString("AiNote"));
            } catch (SQLException ignored) {
            }

            try {
                Object confObj = rs.getObject("ModerationConfidence");
                if (confObj instanceof Number n) {
                    vm.setModerationConfidence(n.doubleValue());
                }
            } catch (SQLException ignored) {
            }

            String parentIdStr = rs.getString("ParentId");
            if (parentIdStr != null) {
                vm.setParentId(UUID.fromString(parentIdStr));
            }

            String contentIdStr = rs.getString("ContentId");
            if (contentIdStr != null) {
                vm.setContentId(UUID.fromString(contentIdStr));
            }

            java.sql.Timestamp ts = rs.getTimestamp("date");
            if (ts != null) {
                vm.setDate(ts.toInstant());
            }
            return vm;
        }
    }
}

