package com.ses.bldizi.util;

import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public final class ImageUtils {

    public static final int DEFAULT_POSTER_MAX_WIDTH = 800;
    public static final int DEFAULT_POSTER_MAX_HEIGHT = 1200;
    public static final float DEFAULT_POSTER_QUALITY = 0.84f;

    private static final long SMALL_JPEG_THRESHOLD_BYTES = 150L * 1024L;
    private static final int MAX_DOWNLOAD_BYTES = 25 * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final String[] KNOWN_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"};

    private ImageUtils() {
    }

    public static Path saveAsJpg(MultipartFile file, Path targetPath) throws IOException {
        return saveAsJpg(file, targetPath, DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveAsJpg(MultipartFile file, Path targetPath, int maxWidth, int maxHeight, float quality) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded image file must not be empty");
        }
        String fallbackExt = extractExtension(file.getOriginalFilename());
        return saveAsJpgWithFallback(file.getBytes(), targetPath, fallbackExt, maxWidth, maxHeight, quality);
    }

    public static Path saveAsJpg(byte[] imageBytes, Path targetPath) throws IOException {
        return saveAsJpg(imageBytes, targetPath, DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveAsJpg(byte[] imageBytes, Path targetPath, int maxWidth, int maxHeight, float quality) throws IOException {
        return saveAsJpgWithFallback(imageBytes, targetPath, null, maxWidth, maxHeight, quality);
    }

    public static Path saveAsJpg(MultipartFile file, Path targetBaseDir, String baseFileName) throws IOException {
        return saveAsJpg(file, targetBaseDir, baseFileName, DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveAsJpg(MultipartFile file, Path targetBaseDir, String baseFileName,
                                 int maxWidth, int maxHeight, float quality) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded image file must not be empty");
        }
        String fallbackExt = extractExtension(file.getOriginalFilename());
        return saveOptimizedImage(file.getBytes(), targetBaseDir, baseFileName, fallbackExt, maxWidth, maxHeight, quality);
    }

    public static Path saveAsJpg(byte[] imageBytes, Path targetBaseDir, String baseFileName) throws IOException {
        return saveAsJpg(imageBytes, targetBaseDir, baseFileName, DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveAsJpg(byte[] imageBytes, Path targetBaseDir, String baseFileName,
                                 int maxWidth, int maxHeight, float quality) throws IOException {
        return saveOptimizedImage(imageBytes, targetBaseDir, baseFileName, null, maxWidth, maxHeight, quality);
    }

    public static Path saveImageFromUrlAsJpg(String imageUrl, Path targetPath) throws IOException {
        return saveImageFromUrlAsJpg(imageUrl, targetPath, DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveImageFromUrlAsJpg(String imageUrl, Path targetPath,
                                             int maxWidth, int maxHeight, float quality) throws IOException {
        if (targetPath == null || targetPath.getFileName() == null) {
            throw new IllegalArgumentException("targetPath must not be null");
        }
        Path parentDir = targetPath.toAbsolutePath().normalize().getParent();
        if (parentDir == null) {
            throw new IllegalArgumentException("targetPath must have a parent directory");
        }
        String baseFileName = stripKnownExtension(targetPath.getFileName().toString());
        return saveImageFromUrlAsJpg(imageUrl, parentDir, baseFileName, maxWidth, maxHeight, quality);
    }

    public static Path saveImageFromUrlAsJpg(String imageUrl, Path targetBaseDir, String baseFileName) throws IOException {
        return saveImageFromUrlAsJpg(imageUrl, targetBaseDir, baseFileName,
                DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveImageFromUrlAsJpg(String imageUrl, Path targetBaseDir, String baseFileName,
                                             int maxWidth, int maxHeight, float quality) throws IOException {
        if (imageUrl == null || imageUrl.isBlank()) {
            throw new IllegalArgumentException("imageUrl must not be blank");
        }
        DownloadedImage downloaded = downloadImage(imageUrl.trim());
        return saveOptimizedImage(downloaded.bytes(), targetBaseDir, baseFileName, downloaded.extension(),
                maxWidth, maxHeight, quality);
    }

    public static Path saveOptimizedImage(byte[] imageBytes, Path targetBaseDir, String baseFileName,
                                            String fallbackExtension) throws IOException {
        return saveOptimizedImage(imageBytes, targetBaseDir, baseFileName, fallbackExtension,
                DEFAULT_POSTER_MAX_WIDTH, DEFAULT_POSTER_MAX_HEIGHT, DEFAULT_POSTER_QUALITY);
    }

    public static Path saveOptimizedImage(byte[] imageBytes, Path targetBaseDir, String baseFileName,
                                            String fallbackExtension, int maxWidth, int maxHeight,
                                            float quality) throws IOException {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new IllegalArgumentException("Image bytes must not be empty");
        }
        if (targetBaseDir == null) {
            throw new IllegalArgumentException("targetBaseDir must not be null");
        }
        if (baseFileName == null || baseFileName.isBlank()) {
            throw new IllegalArgumentException("baseFileName must not be blank");
        }
        if (maxWidth <= 0 || maxHeight <= 0) {
            throw new IllegalArgumentException("maxWidth and maxHeight must be positive");
        }

        Path normalizedDir = targetBaseDir.toAbsolutePath().normalize();
        Files.createDirectories(normalizedDir);

        String resolvedFallbackExt = resolveFallbackExtension(fallbackExtension, imageBytes);
        deleteExistingExtensions(normalizedDir, baseFileName, resolvedFallbackExt);

        BufferedImage originalImage = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (originalImage == null) {
            Path fallbackPath = normalizedDir.resolve(baseFileName + resolvedFallbackExt);
            Files.write(fallbackPath, imageBytes);
            return fallbackPath;
        }

        int width = originalImage.getWidth();
        int height = originalImage.getHeight();
        boolean withinBounds = width <= maxWidth && height <= maxHeight;
        boolean sourceIsJpeg = isJpeg(imageBytes);

        Path outputPath = normalizedDir.resolve(baseFileName + ".jpg");
        if (sourceIsJpeg && withinBounds && imageBytes.length <= SMALL_JPEG_THRESHOLD_BYTES) {
            Files.write(outputPath, imageBytes);
            return outputPath;
        }

        BufferedImage processedImage = withinBounds
                ? originalImage
                : downscaleMultiStepBicubic(originalImage, maxWidth, maxHeight);
        byte[] encodedBytes = encodeProgressiveJpeg(processedImage, quality);

        if (sourceIsJpeg && withinBounds && encodedBytes.length >= imageBytes.length) {
            Files.write(outputPath, imageBytes);
        } else {
            Files.write(outputPath, encodedBytes);
        }

        return outputPath;
    }

    private static Path saveAsJpgWithFallback(byte[] imageBytes, Path targetPath, String fallbackExt,
                                              int maxWidth, int maxHeight, float quality) throws IOException {
        if (targetPath == null || targetPath.getFileName() == null) {
            throw new IllegalArgumentException("targetPath must not be null");
        }
        Path parentDir = targetPath.toAbsolutePath().normalize().getParent();
        if (parentDir == null) {
            throw new IllegalArgumentException("targetPath must have a parent directory");
        }
        String fileName = targetPath.getFileName().toString();
        String baseFileName = stripKnownExtension(fileName);
        String ext = (fallbackExt != null && !fallbackExt.isBlank()) ? fallbackExt : extractExtension(fileName);
        return saveOptimizedImage(imageBytes, parentDir, baseFileName, ext, maxWidth, maxHeight, quality);
    }

    static BufferedImage downscaleMultiStepBicubic(BufferedImage source, int maxWidth, int maxHeight) {
        int srcWidth = source.getWidth();
        int srcHeight = source.getHeight();
        if (srcWidth <= maxWidth && srcHeight <= maxHeight) {
            return source;
        }

        double scale = Math.min((double) maxWidth / srcWidth, (double) maxHeight / srcHeight);
        int targetWidth = Math.min(maxWidth, Math.max(1, (int) Math.round(srcWidth * scale)));
        int targetHeight = Math.min(maxHeight, Math.max(1, (int) Math.round(srcHeight * scale)));

        boolean hasAlpha = source.getColorModel().hasAlpha();
        int imageType = hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;

        BufferedImage current = source;
        int curWidth = srcWidth;
        int curHeight = srcHeight;

        while (curWidth > targetWidth || curHeight > targetHeight) {
            int nextWidth = curWidth > targetWidth ? Math.max(targetWidth, curWidth / 2) : curWidth;
            int nextHeight = curHeight > targetHeight ? Math.max(targetHeight, curHeight / 2) : curHeight;

            BufferedImage next = new BufferedImage(nextWidth, nextHeight, imageType);
            Graphics2D g2d = next.createGraphics();
            try {
                g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2d.drawImage(current, 0, 0, nextWidth, nextHeight, null);
            } finally {
                g2d.dispose();
            }

            current = next;
            curWidth = nextWidth;
            curHeight = nextHeight;
        }

        return current;
    }

    static byte[] encodeProgressiveJpeg(BufferedImage image, float quality) throws IOException {
        BufferedImage rgbImage = toRgbImage(image);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            throw new IOException("No JPEG ImageWriter available");
        }

        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(Math.max(0.05f, Math.min(1.0f, quality)));
            }
            if (param.canWriteProgressive()) {
                param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            }
            writer.write(null, new IIOImage(rgbImage, null, null), param);
            ios.flush();
        } finally {
            writer.dispose();
        }

        return baos.toByteArray();
    }

    private static BufferedImage toRgbImage(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) {
            return source;
        }
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = rgb.createGraphics();
        try {
            if (source.getColorModel().hasAlpha()) {
                g2d.setColor(Color.WHITE);
                g2d.fillRect(0, 0, source.getWidth(), source.getHeight());
            }
            g2d.drawImage(source, 0, 0, null);
        } finally {
            g2d.dispose();
        }
        return rgb;
    }

    private static void deleteExistingExtensions(Path dir, String baseFileName, String extraExtension) throws IOException {
        Set<String> extensionsToDelete = new LinkedHashSet<>();
        for (String ext : KNOWN_EXTENSIONS) {
            extensionsToDelete.add(ext);
            extensionsToDelete.add(ext.toUpperCase(Locale.ROOT));
        }
        if (extraExtension != null && !extraExtension.isBlank()) {
            extensionsToDelete.add(extraExtension);
            extensionsToDelete.add(extraExtension.toUpperCase(Locale.ROOT));
        }
        for (String ext : extensionsToDelete) {
            Files.deleteIfExists(dir.resolve(baseFileName + ext));
        }
    }

    private static String resolveFallbackExtension(String fallbackExtension, byte[] imageBytes) {
        String detected = detectExtensionFromBytes(imageBytes);
        if (detected != null) {
            return detected;
        }
        String normalized = normalizeExtension(fallbackExtension);
        return normalized != null ? normalized : ".bin";
    }

    private static String normalizeExtension(String extension) {
        if (extension == null || extension.isBlank()) {
            return null;
        }
        String trimmed = extension.trim().toLowerCase(Locale.ROOT);
        if (!trimmed.startsWith(".")) {
            trimmed = "." + trimmed;
        }
        return trimmed.length() > 1 ? trimmed : null;
    }

    private static String extractExtension(String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        int queryIdx = filename.indexOf('?');
        String clean = queryIdx >= 0 ? filename.substring(0, queryIdx) : filename;
        int dotIdx = clean.lastIndexOf('.');
        int slashIdx = Math.max(clean.lastIndexOf('/'), clean.lastIndexOf('\\'));
        if (dotIdx > slashIdx && dotIdx < clean.length() - 1) {
            return clean.substring(dotIdx).toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private static String stripKnownExtension(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        for (String ext : KNOWN_EXTENSIONS) {
            if (lower.endsWith(ext) && filename.length() > ext.length()) {
                return filename.substring(0, filename.length() - ext.length());
            }
        }
        return filename;
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
    }

    private static String detectExtensionFromBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            return null;
        }
        if (isJpeg(bytes)) {
            return ".jpg";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return ".png";
        }
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8') {
            return ".gif";
        }
        if (bytes.length >= 12
                && "RIFF".equals(new String(bytes, 0, 4, StandardCharsets.US_ASCII))
                && "WEBP".equals(new String(bytes, 8, 4, StandardCharsets.US_ASCII))) {
            return ".webp";
        }
        return null;
    }

    private static DownloadedImage downloadImage(String imageUrl) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) URI.create(imageUrl).toURL().openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");

        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Failed to download image from " + imageUrl + " (HTTP " + status + ")");
            }

            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = is.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw new IOException("Downloaded image exceeds max allowed size of " + MAX_DOWNLOAD_BYTES + " bytes");
                    }
                    baos.write(buffer, 0, read);
                }

                byte[] bytes = baos.toByteArray();
                String ext = extensionFromContentType(conn.getContentType());
                if (ext == null) {
                    ext = extractExtension(imageUrl);
                }
                return new DownloadedImage(bytes, ext);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String extensionFromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        if (lower.contains("image/webp")) return ".webp";
        if (lower.contains("image/png")) return ".png";
        if (lower.contains("image/jpeg") || lower.contains("image/jpg")) return ".jpg";
        if (lower.contains("image/gif")) return ".gif";
        return null;
    }

    private record DownloadedImage(byte[] bytes, String extension) {
    }
}
