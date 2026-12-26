package com.vietfriendly;

import com.sun.net.httpserver.HttpServer;
import com.vietfriendly.service.MediaStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3StorageDriverTest {

    record CapturedRequest(String method, String path, String authorization, String contentType,
                           String cacheControl, String amzDate, String contentSha256, byte[] body) {}

    @Test
    void uploadsAndDeletesImagesAndVoicesWithAwsSigV4AgainstR2Endpoint() throws Exception {
        List<CapturedRequest> captured = new ArrayList<>();
        Map<String, byte[]> storedObjects = new ConcurrentHashMap<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            captured.add(new CapturedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("Cache-Control"),
                    exchange.getRequestHeaders().getFirst("x-amz-date"),
                    exchange.getRequestHeaders().getFirst("x-amz-content-sha256"),
                    body
            ));

            if ("PUT".equals(exchange.getRequestMethod())) {
                storedObjects.put(exchange.getRequestURI().getPath(), body);
                exchange.sendResponseHeaders(200, -1);
            } else if ("DELETE".equals(exchange.getRequestMethod())) {
                storedObjects.remove(exchange.getRequestURI().getPath());
                exchange.sendResponseHeaders(204, -1);
            } else {
                exchange.sendResponseHeaders(405, -1);
            }
            exchange.close();
        });
        server.start();

        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            MediaStorageService storage = new MediaStorageService(
                    "R2",
                    "./target/unused-local-uploads",
                    "",
                    endpoint,
                    "auto",
                    "vietfriendly-media",
                    "test-access-key",
                    "test-secret-key",
                    "https://cdn.vietfriendly.vn",
                    true,
                    "uploads"
            );

            assertThat(storage.getActiveDriver()).isEqualTo("R2");

            // 1. Upload valid JPEG image
            byte[] jpegBytes = createSampleJpeg();
            MockMultipartFile photoFile = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", jpegBytes);
            MediaStorageService.StoredMediaResult photoRes = storage.storeImage(photoFile, "photos");

            assertThat(photoRes.diskPath()).isNull();
            assertThat(photoRes.decodedImage()).isNotNull();
            assertThat(photoRes.publicUrl()).startsWith("https://cdn.vietfriendly.vn/uploads/photos/").endsWith(".jpg");

            CapturedRequest putPhoto = captured.get(0);
            assertThat(putPhoto.method()).isEqualTo("PUT");
            assertThat(putPhoto.path()).startsWith("/vietfriendly-media/uploads/photos/");
            assertThat(putPhoto.authorization()).startsWith("AWS4-HMAC-SHA256 Credential=test-access-key/");
            assertThat(putPhoto.authorization()).contains("/auto/s3/aws4_request");
            assertThat(putPhoto.contentType()).isEqualTo("image/jpeg");
            assertThat(putPhoto.cacheControl()).isEqualTo("public, max-age=31536000, immutable");
            assertThat(putPhoto.amzDate()).matches("\\d{8}T\\d{6}Z");
            assertThat(putPhoto.contentSha256()).hasSize(64);
            assertThat(storedObjects).containsKey(putPhoto.path());
            CapturedRequest putThumb = captured.get(1);
            assertThat(putThumb.method()).isEqualTo("PUT");
            assertThat(putThumb.path()).endsWith("_thumb.jpg");
            assertThat(putThumb.contentType()).isEqualTo("image/jpeg");

            // 2. Upload valid WebM voice intro
            byte[] webmBytes = new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09};
            MockMultipartFile voiceFile = new MockMultipartFile("file", "intro.webm", "audio/webm", webmBytes);
            MediaStorageService.StoredMediaResult voiceRes = storage.storeVoiceAudio(voiceFile, 12);

            assertThat(voiceRes.publicUrl()).startsWith("https://cdn.vietfriendly.vn/uploads/voices/").endsWith(".webm");
            CapturedRequest putVoice = captured.get(2);
            assertThat(putVoice.contentType()).isEqualTo("audio/webm");

            // 2.5 Upload valid MP4 profile video
            byte[] mp4Bytes = new byte[]{0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 'm', 'p', '4', '2', 0x00, 0x00, 0x00, 0x00};
            MockMultipartFile videoFile = new MockMultipartFile("file", "intro.mp4", "video/mp4", mp4Bytes);
            MediaStorageService.StoredMediaResult videoRes = storage.storeVideo(videoFile, "videos");
            assertThat(videoRes.publicUrl()).startsWith("https://cdn.vietfriendly.vn/uploads/videos/").endsWith(".mp4");
            assertThat(captured.get(3).contentType()).isEqualTo("video/mp4");

            // 3. Delete managed cloud object (and its thumbnail) by CDN URL
            assertThat(storage.deleteLocalMediaIfManaged(photoRes.publicUrl())).isTrue();
            assertThat(captured.get(4).method()).isEqualTo("DELETE");
            assertThat(captured.get(4).path()).isEqualTo(putPhoto.path());
            assertThat(captured.get(5).method()).isEqualTo("DELETE");
            assertThat(captured.get(5).path()).isEqualTo(putThumb.path());
            assertThat(storedObjects).doesNotContainKey(putPhoto.path());
            assertThat(storedObjects).doesNotContainKey(putThumb.path());

            // 4. Ignore unmanaged external URLs without sending requests
            int countBefore = captured.size();
            assertThat(storage.deleteManagedMedia("https://untrusted.example.com/uploads/photos/a.jpg")).isFalse();
            assertThat(captured).hasSize(countBefore);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsMisconfiguredCloudDriverOnStartup() {
        assertThatThrownBy(() -> new MediaStorageService(
                "S3", "./target/unused", "", "", "ap-southeast-1", "bucket", "", "", "", true, "uploads"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("s3-endpoint");
    }

    private byte[] createSampleJpeg() throws Exception {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.PINK);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }
}
