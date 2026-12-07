package com.ses.bldizi.controller;

import com.ses.bldizi.model.VideoSource;
import com.ses.bldizi.repository.VideoSourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/media")
@SuppressWarnings({"SqlResolve", "SqlNoDataSourceInspection", "SqlRedundantOrderingDirection"})
public class MediaController {

    private static final Logger logger = LoggerFactory.getLogger(MediaController.class);
    private static final String[] EXTENSIONS = { ".jpg", ".jpeg", ".png", ".webp" };
    private static final long VIDEO_CHUNK_SIZE = 1024 * 1024 * 2; // 2MB

    @Value("${media.source.movies.path}")
    private String moviesPath;

    @Value("${media.source.soap_operas.path}")
    private String soapOperasPath;

    @Value("${media.source.trailers.path:D:\\SourceFiles\\mssql\\media\\videos\\trailers}")
    private String trailersPath;

    @Value("${media.source.upcoming.path:D:\\SourceFiles\\mssql\\media\\videos\\upcoming}")
    private String upcomingPath;

    @Value("${media.static.images.path}")
    private String staticImagesPath;

    @Value("${media.profile.images.path:D:\\SourceFiles\\mssql\\media\\images\\profile}")
    private String profileImagesPath;

    @Value("${media.actor.images.path:D:\\SourceFiles\\mssql\\media\\images\\actors}")
    private String actorImagesPath;

    @Value("${media.source.ads.path:D:\\SourceFiles\\mssql\\media\\videos\\ads}")
    private String adsPath;

    private final JdbcTemplate jdbcTemplate;
    private final VideoSourceRepository videoSourceRepository;

    public MediaController(JdbcTemplate jdbcTemplate, VideoSourceRepository videoSourceRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.videoSourceRepository = videoSourceRepository;
    }

    @GetMapping("/image/{id}")
    public ResponseEntity<Resource> getImage(@PathVariable("id") UUID id, WebRequest request) {
        try {
            // 1. Try finding in trailers (dedicated hero/trailer image)
            Path imagePath = null;
            if (trailersPath != null) {
                imagePath = findExistingImage(Paths.get(trailersPath), id);
            }

            // 2. Try finding in soap-operas
            if (imagePath == null && soapOperasPath != null) {
                imagePath = findExistingImage(Paths.get(soapOperasPath), id);
            }

            // 3. Try finding in movies
            if (imagePath == null && moviesPath != null) {
                imagePath = findExistingImage(Paths.get(moviesPath), id);
            }

            // 3.1 Try finding in streamlive
            if (imagePath == null && moviesPath != null) {
                imagePath = findExistingImage(Paths.get(moviesPath).resolve("streamlive"), id);
            }

            // 4. Fallback: if it's a Hero ID, lookup ReferenceId
            if (imagePath == null) {
                try {
                    String refIdStr = jdbcTemplate.queryForObject(
                            "SELECT ReferenceId FROM Hero WHERE ID = ?", String.class, id.toString());
                    if (refIdStr != null) {
                        UUID refId = UUID.fromString(refIdStr);
                        if (trailersPath != null) {
                            imagePath = findExistingImage(Paths.get(trailersPath), refId);
                        }
                        if (imagePath == null && soapOperasPath != null) {
                            imagePath = findExistingImage(Paths.get(soapOperasPath), refId);
                        }
                        if (imagePath == null && moviesPath != null) {
                            imagePath = findExistingImage(Paths.get(moviesPath), refId);
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            // 4.1 Fallback: if it's a StreamLive ID, lookup ContentId
            if (imagePath == null) {
                try {
                    //noinspection SqlResolve,SqlNoDataSourceInspection
                    String contentIdStr = jdbcTemplate.queryForObject(
                            "SELECT ContentId FROM StreamLive WHERE ID = ?", String.class, id.toString());
                    if (contentIdStr != null) {
                        UUID cId = UUID.fromString(contentIdStr);
                        if (moviesPath != null) {
                            imagePath = findExistingImage(Paths.get(moviesPath).resolve("streamlive"), cId);
                            if (imagePath == null) {
                                imagePath = findExistingImage(Paths.get(moviesPath), cId);
                            }
                        }
                        if (imagePath == null && soapOperasPath != null) {
                            imagePath = findExistingImage(Paths.get(soapOperasPath), cId);
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            // 5. Fallback: if it's an episode ID, lookup parent series ID
            if (imagePath == null) {
                try {
                    String parentSeriesId = jdbcTemplate.queryForObject(
                            "SELECT SeriesID FROM Episode WHERE ID = ?", String.class, id.toString());
                    if (parentSeriesId != null) {
                        UUID pId = UUID.fromString(parentSeriesId);
                        imagePath = findExistingImage(Paths.get(soapOperasPath), pId);
                    }
                } catch (Exception ignored) {
                }
            }

            // 6. Try upcoming images
            if (imagePath == null && upcomingPath != null && !upcomingPath.isEmpty()) {
                Path upcomingDir = Paths.get(upcomingPath);
                imagePath = findExistingImage(upcomingDir, id);
                if (imagePath == null) {
                    try {
                        String upcomingIdStr = jdbcTemplate.queryForObject(
                                "SELECT TOP 1 CAST(ID AS NVARCHAR(36)) FROM Upcoming WHERE ReferenceId = ? ORDER BY [Datetime] DESC",
                                String.class, id.toString());
                        if (upcomingIdStr != null) {
                            imagePath = findExistingImage(upcomingDir, UUID.fromString(upcomingIdStr));
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            // 7. Try static images
            if (imagePath == null && staticImagesPath != null) {
                imagePath = findExistingImage(Paths.get(staticImagesPath), id);
            }

            if (imagePath != null && Files.exists(imagePath)) {
                MediaType mediaType = determineMediaType(imagePath);
                long lastModified = Files.getLastModifiedTime(imagePath).toMillis();
                CacheControl cacheControl = CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic();

                if (request.checkNotModified(lastModified)) {
                    return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                            .cacheControl(cacheControl)
                            .lastModified(lastModified)
                            .build();
                }

                return ResponseEntity.ok()
                        .contentType(mediaType)
                        .lastModified(lastModified)
                        .cacheControl(cacheControl)
                        .body(new UrlResource(imagePath.toUri()));
            }

            return ResponseEntity.notFound().cacheControl(CacheControl.noCache().mustRevalidate()).build();

        } catch (IOException e) {
            logger.error("Error serving image {}: {}", id, e.getMessage());
            return ResponseEntity.notFound().cacheControl(CacheControl.noCache().mustRevalidate()).build();
        }
    }

    @GetMapping("/profile/{id}")
    public ResponseEntity<Resource> getProfileImage(@PathVariable("id") UUID id) {
        try {
            Path rootPath = Paths.get(profileImagesPath).toAbsolutePath().normalize();
            Path imagePath = findExistingImage(rootPath, id);

            if (imagePath == null || !Files.exists(imagePath)) {
                return ResponseEntity.notFound().build();
            }

            MediaType mediaType = determineMediaType(imagePath);
            long lastModified = Files.getLastModifiedTime(imagePath).toMillis();

            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .lastModified(lastModified)
                    .cacheControl(CacheControl.noCache().mustRevalidate())
                    .body(new UrlResource(imagePath.toUri()));
        } catch (IOException e) {
            logger.error("Error serving profile image {}: {}", id, e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/actor/{id}")
    public ResponseEntity<Resource> getActorImage(@PathVariable("id") UUID id) {
        try {
            Path rootPath = Paths.get(actorImagesPath).toAbsolutePath().normalize();
            Path imagePath = findExistingImage(rootPath, id);

            if (imagePath == null || !Files.exists(imagePath)) {
                return ResponseEntity.notFound().build();
            }

            MediaType mediaType = determineMediaType(imagePath);
            long lastModified = Files.getLastModifiedTime(imagePath).toMillis();

            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .lastModified(lastModified)
                    .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic()
                    ).body(new UrlResource(imagePath.toUri()));
        } catch (IOException e) {
            logger.error("Error serving actor image {}: {}", id, e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/video/{id}")
    public ResponseEntity<ResourceRegion> getVideo(
            @PathVariable(name = "id") UUID id,
            @RequestHeader HttpHeaders headers) {

        try {
            String category = getContentTypeFromDatabase(id);
            Path basePath = getBasePathForCategory(category);

            Path videoPath = null;
            if (basePath != null) {
                videoPath = basePath.resolve(id + ".mp4").normalize().toAbsolutePath();
            }

            if ((videoPath == null || !Files.exists(videoPath)) && "soap_opera".equalsIgnoreCase(category)) {
                UUID episodeId = findFirstEpisodeIdForSeries(id);
                if (episodeId != null && basePath != null) {
                    id = episodeId;
                    videoPath = basePath.resolve(id + ".mp4").normalize().toAbsolutePath();
                }
            }

            if (videoPath == null || !Files.exists(videoPath)) {
                // Fallback: check streamlive
                if (moviesPath != null) {
                    Path slVideo = Paths.get(moviesPath).resolve("streamlive").resolve(id + ".mp4").normalize().toAbsolutePath();
                    if (Files.exists(slVideo)) {
                        videoPath = slVideo;
                    }
                }
            }

            if (videoPath == null || !Files.exists(videoPath)) {
                return ResponseEntity.notFound().build();
            }

            UrlResource videoResource = new UrlResource(videoPath.toUri());
            long contentLength = videoResource.contentLength();
            ResourceRegion region = getResourceRegion(videoResource, headers, contentLength);

            MediaType mediaType = MediaTypeFactory.getMediaType(videoResource)
                    .orElse(MediaType.APPLICATION_OCTET_STREAM);

            return ResponseEntity
                    .status(HttpStatus.PARTIAL_CONTENT)
                    .contentType(mediaType)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .body(region);

        } catch (Exception e) {
            logger.error("Error serving video for id {}: {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping("/video/{id}/sources")
    public ResponseEntity<List<VideoSource>> getSources(@PathVariable("id") UUID id) {
        try {
            List<VideoSource> sources = videoSourceRepository.findByContentId(id);
            if (sources == null) return ResponseEntity.ok(List.of());
            return ResponseEntity.ok(sources);
        } catch (Exception e) {
            logger.error("Error retrieving video sources for id {}: {}", id, e.getMessage());
            return ResponseEntity.ok(List.of());
        }
    }

    @GetMapping({"/video/{id}/playlist.m3u8", "/video/{id}/master.m3u8"})
    public ResponseEntity<Resource> getHlsPlaylist(@PathVariable("id") UUID id) {
        try {
            String category = getContentTypeFromDatabase(id);
            Path basePath = getBasePathForCategory(category);
            Path hlsPath = null;
            if (basePath != null) {
                hlsPath = basePath.resolve("hls").resolve(id.toString()).resolve("playlist.m3u8");
                if (!Files.exists(hlsPath)) {
                    hlsPath = basePath.resolve("hls").resolve(id.toString()).resolve("master.m3u8");
                }
            }

            // Fallback checks across known folders (streamlive, movies, soap-operas)
            if (hlsPath == null || !Files.exists(hlsPath)) {
                if (moviesPath != null) {
                    Path slHls = Paths.get(moviesPath).resolve("streamlive").resolve("hls").resolve(id.toString()).resolve("playlist.m3u8");
                    if (Files.exists(slHls)) {
                        hlsPath = slHls;
                    }
                }
            }
            if (hlsPath == null || !Files.exists(hlsPath)) {
                if (moviesPath != null) {
                    Path mHls = Paths.get(moviesPath).resolve("hls").resolve(id.toString()).resolve("playlist.m3u8");
                    if (Files.exists(mHls)) {
                        hlsPath = mHls;
                    }
                }
            }
            if (hlsPath == null || !Files.exists(hlsPath)) {
                if (soapOperasPath != null) {
                    Path sHls = Paths.get(soapOperasPath).resolve("hls").resolve(id.toString()).resolve("playlist.m3u8");
                    if (Files.exists(sHls)) {
                        hlsPath = sHls;
                    }
                }
            }

            if (hlsPath == null || !Files.exists(hlsPath)) {
                return ResponseEntity.notFound().build();
            }

            Resource resource = new UrlResource(hlsPath.toUri());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/vnd.apple.mpegurl"))
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    @GetMapping("/video/{id}/{segment}.ts")
    public ResponseEntity<Resource> getHlsSegment(
            @PathVariable("id") UUID id,
            @PathVariable("segment") String segment) {
        try {
            String category = getContentTypeFromDatabase(id);
            Path basePath = getBasePathForCategory(category);
            Path segmentPath = null;
            if (basePath != null) {
                segmentPath = basePath.resolve("hls").resolve(id.toString()).resolve(segment + ".ts");
            }

            // Fallback checks across known folders (streamlive, movies, soap-operas)
            if (segmentPath == null || !Files.exists(segmentPath)) {
                if (moviesPath != null) {
                    Path slSeg = Paths.get(moviesPath).resolve("streamlive").resolve("hls").resolve(id.toString()).resolve(segment + ".ts");
                    if (Files.exists(slSeg)) {
                        segmentPath = slSeg;
                    }
                }
            }
            if (segmentPath == null || !Files.exists(segmentPath)) {
                if (moviesPath != null) {
                    Path mSeg = Paths.get(moviesPath).resolve("hls").resolve(id.toString()).resolve(segment + ".ts");
                    if (Files.exists(mSeg)) {
                        segmentPath = mSeg;
                    }
                }
            }
            if (segmentPath == null || !Files.exists(segmentPath)) {
                if (soapOperasPath != null) {
                    Path sSeg = Paths.get(soapOperasPath).resolve("hls").resolve(id.toString()).resolve(segment + ".ts");
                    if (Files.exists(sSeg)) {
                        segmentPath = sSeg;
                    }
                }
            }

            if (segmentPath == null || !Files.exists(segmentPath)) {
                return ResponseEntity.notFound().build();
            }

            Resource resource = new UrlResource(segmentPath.toUri());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("video/MP2T"))
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private Path getBasePathForCategory(String category) {
        if (category == null) return null;
        return switch (category.toLowerCase()) {
            case "movie" -> Paths.get(moviesPath).toAbsolutePath().normalize();
            case "soap_opera", "soap-opera", "soapopera", "series", "episode" -> Paths.get(soapOperasPath).toAbsolutePath().normalize();
            case "trailer", "trailers", "hero" -> Paths.get(trailersPath).toAbsolutePath().normalize();
            case "ad" -> Paths.get(adsPath).toAbsolutePath().normalize();
            case "streamlive" -> {
                Path p = Paths.get(moviesPath).resolve("streamlive").toAbsolutePath().normalize();
                if (!Files.exists(p)) {
                    try { Files.createDirectories(p); } catch (Exception ignored) {}
                }
                yield p;
            }
            default -> null;
        };
    }

    private String getContentTypeFromDatabase(UUID id) {
        if (id == null) return "unknown";
        try {
            // Check Hero (Trailers)
            Integer countHero = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Hero WHERE ID = ?", Integer.class, id.toString());
            if (countHero != null && countHero > 0) return "trailer";

            Integer countMovie = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Movie WHERE ID = ?", Integer.class, id.toString());
            if (countMovie != null && countMovie > 0) return "movie";

            Integer countSeries = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Series WHERE ID = ?", Integer.class, id.toString());
            if (countSeries != null && countSeries > 0) return "soap_opera";

            Integer countEp = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Episode WHERE ID = ?", Integer.class, id.toString());
            if (countEp != null && countEp > 0) return "soap_opera";

            Integer countAd = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM Ad WHERE ID = ?", Integer.class, id.toString());
            if (countAd != null && countAd > 0) return "ad";

            //noinspection SqlResolve,SqlNoDataSourceInspection
            Integer countStreamLive = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM StreamLive WHERE ID = ? OR ContentId = ?", Integer.class,
                    id.toString(), id.toString());
            if (countStreamLive != null && countStreamLive > 0) return "streamlive";
        } catch (Exception ignored) {}
        return "unknown";
    }

    private UUID findFirstEpisodeIdForSeries(UUID seriesId) {
        try {
            String sql = "SELECT TOP 1 ID FROM Episode WHERE SeriesId = ? ORDER BY SeasonNumber, EpisodeNumber";
            String idStr = jdbcTemplate.queryForObject(sql, String.class, seriesId.toString());
            return idStr != null ? UUID.fromString(idStr) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private ResourceRegion getResourceRegion(UrlResource resource, HttpHeaders headers, long contentLength) {
        String range = headers.getFirst(HttpHeaders.RANGE);
        if (range == null || range.isEmpty()) {
            return new ResourceRegion(resource, 0, Math.min(VIDEO_CHUNK_SIZE, contentLength));
        }

        try {
            String[] ranges = range.replace("bytes=", "").split("-");
            long start = Long.parseLong(ranges[0]);
            if (start >= contentLength) {
                return new ResourceRegion(resource, 0, Math.min(VIDEO_CHUNK_SIZE, contentLength));
            }

            long end = ranges.length > 1 && !ranges[1].isEmpty()
                    ? Math.min(Long.parseLong(ranges[1]), contentLength - 1)
                    : contentLength - 1;

            return new ResourceRegion(resource, start, Math.min(VIDEO_CHUNK_SIZE, end - start + 1));
        } catch (NumberFormatException e) {
            return new ResourceRegion(resource, 0, Math.min(VIDEO_CHUNK_SIZE, contentLength));
        }
    }

    private Path findExistingImage(Path basePath, UUID id) {
        if (basePath == null || !Files.exists(basePath)) return null;

        String idStrLower = id.toString().toLowerCase();
        String idStrUpper = id.toString().toUpperCase();

        for (String ext : EXTENSIONS) {
            Path candidate = basePath.resolve(idStrLower + ext);
            if (Files.exists(candidate)) return candidate;

            candidate = basePath.resolve(idStrUpper + ext);
            if (Files.exists(candidate)) return candidate;
        }

        return null;
    }

    private MediaType determineMediaType(Path path) {
        String filename = path.getFileName().toString().toLowerCase();
        if (filename.endsWith(".jpg") || filename.endsWith(".jpeg")) return MediaType.IMAGE_JPEG;
        if (filename.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (filename.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}