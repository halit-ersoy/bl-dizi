package com.ses.bldizi.util;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ImageUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultConstantsMatchPosterSpecification() {
        assertEquals(800, ImageUtils.DEFAULT_POSTER_MAX_WIDTH);
        assertEquals(1200, ImageUtils.DEFAULT_POSTER_MAX_HEIGHT);
        assertEquals(0.84f, ImageUtils.DEFAULT_POSTER_QUALITY, 0.0001f);
    }

    @Test
    void saveAsJpgDownscales4kLandscapeImageProportionallyAndWritesProgressiveJpeg() throws IOException {
        byte[] largePng = createPatternPng(3840, 2160);
        Path targetPath = tempDir.resolve("poster-4k.jpg");

        Path saved = ImageUtils.saveAsJpg(largePng, targetPath);

        assertEquals(targetPath, saved);
        assertTrue(Files.exists(saved));

        byte[] savedBytes = Files.readAllBytes(saved);
        assertTrue(containsProgressiveSof2Marker(savedBytes), "Expected progressive JPEG (SOF2 marker 0xFF 0xC2)");

        BufferedImage decoded = ImageIO.read(saved.toFile());
        assertNotNull(decoded);
        assertEquals(800, decoded.getWidth());
        assertEquals(450, decoded.getHeight());
    }

    @Test
    void saveAsJpgDownscalesOversizedPortraitImageToMaxHeight1200() throws IOException {
        byte[] oversizedJpg = createNoisyJpeg(2400, 3600, 0.95f);
        MockMultipartFile multipartFile = new MockMultipartFile(
                "file", "portrait.jpg", "image/jpeg", oversizedJpg);

        Path saved = ImageUtils.saveAsJpg(multipartFile, tempDir, "portrait-poster");

        assertEquals(tempDir.resolve("portrait-poster.jpg"), saved);
        BufferedImage decoded = ImageIO.read(saved.toFile());
        assertNotNull(decoded);
        assertEquals(800, decoded.getWidth());
        assertEquals(1200, decoded.getHeight());
        assertTrue(Files.size(saved) < oversizedJpg.length);
    }

    @Test
    void saveOptimizedImageSkipsReencodingForSmallWithinBoundsJpeg() throws IOException {
        byte[] smallJpeg = createPatternJpeg(600, 900, 0.80f);
        assertTrue(smallJpeg.length <= 150 * 1024,
                "Test fixture should be <= 150 KB; actual=" + smallJpeg.length);

        Path saved = ImageUtils.saveOptimizedImage(
                smallJpeg, tempDir, "small-poster", ".jpg",
                ImageUtils.DEFAULT_POSTER_MAX_WIDTH,
                ImageUtils.DEFAULT_POSTER_MAX_HEIGHT,
                ImageUtils.DEFAULT_POSTER_QUALITY);

        assertEquals(tempDir.resolve("small-poster.jpg"), saved);
        assertArrayEquals(smallJpeg, Files.readAllBytes(saved));
    }

    @Test
    void saveOptimizedImagePreservesOriginalBytesWhenReencodingWouldGrowFile() throws IOException {
        // Create an already-compressed JPEG slightly above 150 KB and within bounds (800x1200)
        byte[] alreadyCompactJpeg = createNoisyJpeg(800, 1200, 0.45f);
        assertTrue(alreadyCompactJpeg.length > 150 * 1024,
                "Test fixture must exceed 150 KB threshold; actual=" + alreadyCompactJpeg.length);

        // Requesting high quality (0.98f) would produce a larger file, so original bytes must be kept
        Path saved = ImageUtils.saveOptimizedImage(
                alreadyCompactJpeg, tempDir, "keep-smaller", ".jpg",
                800, 1200, 0.98f);

        assertArrayEquals(alreadyCompactJpeg, Files.readAllBytes(saved));
    }

    @Test
    void saveOptimizedImageFallsBackToOriginalExtensionForUndecodableWebpAndCleansOldFiles() throws IOException {
        Path oldJpg = tempDir.resolve("media-item.jpg");
        Path oldPng = tempDir.resolve("media-item.png");
        Files.writeString(oldJpg, "stale-jpg");
        Files.writeString(oldPng, "stale-png");

        byte[] fakeWebp = buildFakeWebpBytes();

        Path saved = ImageUtils.saveOptimizedImage(
                fakeWebp, tempDir, "media-item", "webp",
                ImageUtils.DEFAULT_POSTER_MAX_WIDTH,
                ImageUtils.DEFAULT_POSTER_MAX_HEIGHT,
                ImageUtils.DEFAULT_POSTER_QUALITY);

        assertEquals(tempDir.resolve("media-item.webp"), saved);
        assertTrue(Files.exists(saved));
        assertArrayEquals(fakeWebp, Files.readAllBytes(saved));
        assertFalse(Files.exists(oldJpg));
        assertFalse(Files.exists(oldPng));
    }

    @Test
    void saveOptimizedImageFallsBackWithExplicitExtensionWhenFormatIsUnknown() throws IOException {
        byte[] unknownBytes = "not-a-standard-image-payload".getBytes(StandardCharsets.UTF_8);

        Path saved = ImageUtils.saveOptimizedImage(
                unknownBytes, tempDir, "raw-asset", ".webp",
                800, 1200, 0.84f);

        assertEquals(tempDir.resolve("raw-asset.webp"), saved);
        assertArrayEquals(unknownBytes, Files.readAllBytes(saved));
    }

    @Test
    void saveImageFromUrlAsJpgDownloadsDownscalesAndHandlesUndecodableFallback() throws IOException {
        byte[] largePng = createPatternPng(2000, 3000);
        byte[] fakeWebp = buildFakeWebpBytes();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/poster.png", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            exchange.sendResponseHeaders(200, largePng.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(largePng);
            }
        });
        server.createContext("/poster.webp", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "image/webp");
            exchange.sendResponseHeaders(200, fakeWebp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(fakeWebp);
            }
        });
        server.start();

        try {
            int port = server.getAddress().getPort();

            Path jpgSaved = ImageUtils.saveImageFromUrlAsJpg(
                    "http://127.0.0.1:" + port + "/poster.png",
                    tempDir.resolve("downloaded-poster.jpg"));
            assertEquals(tempDir.resolve("downloaded-poster.jpg"), jpgSaved);
            BufferedImage decoded = ImageIO.read(jpgSaved.toFile());
            assertNotNull(decoded);
            assertEquals(800, decoded.getWidth());
            assertEquals(1200, decoded.getHeight());

            Path webpSaved = ImageUtils.saveImageFromUrlAsJpg(
                    "http://127.0.0.1:" + port + "/poster.webp",
                    tempDir, "downloaded-webp");
            assertEquals(tempDir.resolve("downloaded-webp.webp"), webpSaved);
            assertArrayEquals(fakeWebp, Files.readAllBytes(webpSaved));
        } finally {
            server.stop(0);
        }
    }

    private static byte[] createPatternPng(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setPaint(new GradientPaint(0, 0, Color.BLUE, width, height, Color.ORANGE));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(255, 255, 255, 180));
            g.fillOval(width / 4, height / 4, width / 2, height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static byte[] createPatternJpeg(int width, int height, float quality) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setPaint(new GradientPaint(0, 0, Color.DARK_GRAY, width, height, Color.CYAN));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        return writeJpeg(img, quality);
    }

    private static byte[] createNoisyJpeg(int width, int height, float quality) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(42L);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                row[x] = random.nextInt(0x1000000);
            }
            img.setRGB(0, y, width, 1, row, 0, width);
        }
        return writeJpeg(img, quality);
    }

    private static byte[] writeJpeg(BufferedImage img, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        assertTrue(writers.hasNext());
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(img, null, null), param);
            ios.flush();
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    private static byte[] buildFakeWebpBytes() {
        byte[] payload = new byte[24];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, payload, 0, 4);
        payload[4] = 16;
        System.arraycopy("WEBP".getBytes(StandardCharsets.US_ASCII), 0, payload, 8, 4);
        System.arraycopy("VP8 ".getBytes(StandardCharsets.US_ASCII), 0, payload, 12, 4);
        return payload;
    }

    private static boolean containsProgressiveSof2Marker(byte[] jpegBytes) {
        for (int i = 0; i < jpegBytes.length - 1; i++) {
            if ((jpegBytes[i] & 0xFF) == 0xFF && (jpegBytes[i + 1] & 0xFF) == 0xC2) {
                return true;
            }
        }
        return false;
    }
}
