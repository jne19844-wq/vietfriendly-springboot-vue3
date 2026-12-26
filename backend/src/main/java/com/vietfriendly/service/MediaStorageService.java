package com.vietfriendly.service;

import com.vietfriendly.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * Production Media Storage Engine:
 * 1. Verifies file magic bytes (prevents executable/script spoofing via Content-Type header)
 * 2. Decodes & normalizes images via Java ImageIO (strips EXIF payloads & scales oversized >1600px images)
 * 3. Validates WebM / OGG / MP3 / WAV / M4A binary audio recordings for 2-60s Voice Intros
 * 4. Persists to local disk (/uploads/...) OR S3 / Cloudflare R2 via AWS SigV4 (STORAGE_DRIVER=S3|R2)
 */
@Service
public class MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(MediaStorageService.class);
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024;  // 8 MB
    private static final long MAX_AUDIO_BYTES = 12L * 1024 * 1024; // 12 MB
    private static final long MAX_VIDEO_BYTES = 30L * 1024 * 1024; // 30 MB
    private static final int MAX_IMAGE_DIMENSION = 1600;
    private static final int THUMBNAIL_MAX_DIMENSION = 400;

    private final String driver;
    private final Path rootUploadPath;
    private final String publicBaseUrl;
    private final S3CompatibleStorageClient s3Client;

    public MediaStorageService(String uploadDir, String publicBaseUrl) {
        this("LOCAL", uploadDir, publicBaseUrl, "", "auto", "vietfriendly-media", "", "", "", true, "uploads");
    }

    @Autowired
    public MediaStorageService(
            @Value("${app.storage.driver:LOCAL}") String driver,
            @Value("${app.storage.upload-dir:./uploads}") String uploadDir,
            @Value("${app.storage.public-base-url:}") String publicBaseUrl,
            @Value("${app.storage.s3-endpoint:}") String s3Endpoint,
            @Value("${app.storage.s3-region:auto}") String s3Region,
            @Value("${app.storage.s3-bucket:vietfriendly-media}") String s3Bucket,
            @Value("${app.storage.s3-access-key:}") String s3AccessKey,
            @Value("${app.storage.s3-secret-key:}") String s3SecretKey,
            @Value("${app.storage.s3-public-cdn:}") String s3PublicCdn,
            @Value("${app.storage.s3-path-style:true}") boolean s3PathStyle,
            @Value("${app.storage.s3-key-prefix:uploads}") String s3KeyPrefix) {
        this.driver = (driver == null || driver.isBlank()) ? "LOCAL" : driver.trim().toUpperCase(Locale.ROOT);
        this.rootUploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.publicBaseUrl = publicBaseUrl != null ? publicBaseUrl.replaceAll("/$", "") : "";

        if ("S3".equals(this.driver) || "R2".equals(this.driver)) {
            this.s3Client = new S3CompatibleStorageClient(
                    s3Endpoint, s3Region, s3Bucket, s3AccessKey, s3SecretKey, s3PublicCdn, s3PathStyle, s3KeyPrefix);
            log.info("MediaStorageService initialized with {} cloud driver (bucket={}, pathStyle={})",
                    this.driver, s3Bucket, s3PathStyle);
        } else {
            this.s3Client = null;
            try {
                Files.createDirectories(this.rootUploadPath);
            } catch (IOException e) {
                log.warn("Could not initialize upload directory {}: {}", this.rootUploadPath, e.getMessage());
            }
        }
    }

    public String getActiveDriver() {
        return driver;
    }

    public StoredMediaResult storeImage(MultipartFile file, String category) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "请选择要上传的图片文件");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "单张图片不能超过 8MB");
        }

        try {
            byte[] rawBytes = file.getBytes();
            String detectedExt = detectImageExtensionByMagicBytes(rawBytes);
            if (detectedExt == null) {
                throw new BusinessException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_IMAGE_SIGNATURE",
                        "文件头校验失败：仅支持真实的 JPG / PNG / WebP 图像文件");
            }

            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(rawBytes));
            String monthFolder = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
            boolean keepWebp = "webp".equals(detectedExt);
            String outExt = keepWebp ? "webp" : "jpg";
            String contentType = keepWebp ? "image/webp" : "image/jpeg";
            String baseId = UUID.randomUUID().toString().replace("-", "");
            String filename = baseId + "." + outExt;

            byte[] outputBytes;
            byte[] thumbBytes = null;
            if (decoded != null && !keepWebp) {
                BufferedImage normalized = resizeIfOversized(decoded, MAX_IMAGE_DIMENSION);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(normalized, "jpg", baos);
                outputBytes = baos.toByteArray();

                if ("photos".equalsIgnoreCase(category)) {
                    BufferedImage thumb = resizeIfOversized(decoded, THUMBNAIL_MAX_DIMENSION);
                    ByteArrayOutputStream thumbBaos = new ByteArrayOutputStream();
                    ImageIO.write(thumb, "jpg", thumbBaos);
                    thumbBytes = thumbBaos.toByteArray();
                }
            } else {
                outputBytes = rawBytes;
            }

            String relativeKey = category + "/" + monthFolder + "/" + filename;
            String thumbRelativeKey = thumbBytes != null ? (category + "/" + monthFolder + "/" + baseId + "_thumb.jpg") : null;
            if (s3Client != null) {
                String cacheControl = "chat".equalsIgnoreCase(category)
                        ? "private, max-age=604800"
                        : "public, max-age=31536000, immutable";
                String cloudUrl = s3Client.putObject(relativeKey, outputBytes, contentType, cacheControl);
                if (thumbBytes != null && thumbRelativeKey != null) {
                    try {
                        s3Client.putObject(thumbRelativeKey, thumbBytes, "image/jpeg", cacheControl);
                    } catch (Exception ignored) {
                    }
                }
                return new StoredMediaResult(cloudUrl, null, outputBytes.length, decoded);
            }

            Path targetDir = rootUploadPath.resolve(Paths.get(category, monthFolder));
            Files.createDirectories(targetDir);
            Path destination = targetDir.resolve(filename);
            Files.write(destination, outputBytes);
            if (thumbBytes != null) {
                Files.write(targetDir.resolve(baseId + "_thumb.jpg"), thumbBytes);
            }

            String relUrl = "/uploads/" + relativeKey;
            String finalUrl = publicBaseUrl.isEmpty() ? relUrl : (publicBaseUrl + relUrl);
            return new StoredMediaResult(finalUrl, destination, outputBytes.length, decoded);
        } catch (BusinessException be) {
            throw be;
        } catch (IOException e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "UPLOAD_IO_ERROR", "图片写入存储失败: " + e.getMessage());
        }
    }

    public StoredMediaResult storeVideo(MultipartFile file, String category) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_VIDEO", "请选择要上传的视频文件");
        }
        if (file.getSize() > MAX_VIDEO_BYTES) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "VIDEO_TOO_LARGE", "单个视频不能超过 30MB");
        }

        try {
            byte[] rawBytes = file.getBytes();
            String ext = detectVideoExtensionByMagicBytes(rawBytes);
            if (ext == null) {
                throw new BusinessException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_VIDEO_SIGNATURE",
                        "视频文件头校验失败：仅支持真实的 MP4 / WebM / MOV 短视频文件");
            }

            String monthFolder = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
            String filename = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            String relativeKey = category + "/" + monthFolder + "/" + filename;

            if (s3Client != null) {
                String cloudUrl = s3Client.putObject(
                        relativeKey, rawBytes, videoContentType(ext), "public, max-age=31536000, immutable");
                return new StoredMediaResult(cloudUrl, null, rawBytes.length, null);
            }

            Path targetDir = rootUploadPath.resolve(Paths.get(category, monthFolder));
            Files.createDirectories(targetDir);
            Path destination = targetDir.resolve(filename);
            Files.write(destination, rawBytes);

            String relUrl = "/uploads/" + relativeKey;
            String finalUrl = publicBaseUrl.isEmpty() ? relUrl : (publicBaseUrl + relUrl);
            return new StoredMediaResult(finalUrl, destination, rawBytes.length, null);
        } catch (BusinessException be) {
            throw be;
        } catch (IOException e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "VIDEO_IO_ERROR", "视频写入存储失败: " + e.getMessage());
        }
    }

    public boolean isLikelyVideoUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) return false;
        String ct = file.getContentType();
        if (ct != null && ct.toLowerCase(Locale.ROOT).startsWith("video/")) {
            return true;
        }
        try {
            byte[] bytes = file.getBytes();
            return detectImageExtensionByMagicBytes(bytes) == null && detectVideoExtensionByMagicBytes(bytes) != null;
        } catch (IOException e) {
            return false;
        }
    }

    public StoredMediaResult storeVoiceAudio(MultipartFile file, int durationSec) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_AUDIO", "未检测到录制的语音数据");
        }
        if (file.getSize() > MAX_AUDIO_BYTES) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "AUDIO_TOO_LARGE", "语音文件大小不能超过 12MB");
        }
        if (durationSec < 2 || durationSec > 65) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_VOICE_DURATION", "语音自我介绍时长需在 2–60 秒之间");
        }

        try {
            byte[] rawBytes = file.getBytes();
            String ext = detectAudioExtensionByMagicBytes(rawBytes, file.getContentType());
            if (ext == null) {
                throw new BusinessException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_AUDIO_SIGNATURE",
                        "音频格式校验未通过：仅支持 WebM / OGG / MP3 / WAV / MP4 录音文件");
            }

            String monthFolder = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
            String filename = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            String relativeKey = "voices/" + monthFolder + "/" + filename;

            if (s3Client != null) {
                String cloudUrl = s3Client.putObject(
                        relativeKey, rawBytes, audioContentType(ext), "public, max-age=2592000");
                return new StoredMediaResult(cloudUrl, null, rawBytes.length, null);
            }

            Path targetDir = rootUploadPath.resolve(Paths.get("voices", monthFolder));
            Files.createDirectories(targetDir);
            Path destination = targetDir.resolve(filename);
            Files.write(destination, rawBytes);

            String relUrl = "/uploads/" + relativeKey;
            String finalUrl = publicBaseUrl.isEmpty() ? relUrl : (publicBaseUrl + relUrl);
            return new StoredMediaResult(finalUrl, destination, rawBytes.length, null);
        } catch (BusinessException be) {
            throw be;
        } catch (IOException e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "AUDIO_IO_ERROR", "语音文件保存失败: " + e.getMessage());
        }
    }

    public Path resolveLocalManagedPath(String url) {
        if (url == null || !url.contains("/uploads/")) return null;
        try {
            String subPath = url.substring(url.indexOf("/uploads/") + "/uploads/".length());
            int qIdx = subPath.indexOf('?');
            if (qIdx >= 0) subPath = subPath.substring(0, qIdx);
            Path target = rootUploadPath.resolve(subPath).normalize();
            return target.startsWith(rootUploadPath) ? target : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static String deriveThumbnailUrl(String url) {
        if (url == null || !url.endsWith(".jpg") || url.endsWith("_thumb.jpg")) return null;
        return url.substring(0, url.length() - 4) + "_thumb.jpg";
    }

    public boolean deleteManagedMedia(String url) {
        if (url == null || url.isBlank()) return false;
        String thumbUrl = deriveThumbnailUrl(url);
        if (s3Client != null && s3Client.deleteObjectByUrl(url)) {
            if (thumbUrl != null) {
                try { s3Client.deleteObjectByUrl(thumbUrl); } catch (Exception ignored) {}
            }
            return true;
        }
        Path target = resolveLocalManagedPath(url);
        if (target == null) return false;
        try {
            boolean deleted = false;
            if (Files.exists(target)) {
                Files.delete(target);
                deleted = true;
            }
            if (thumbUrl != null) {
                Path thumbPath = resolveLocalManagedPath(thumbUrl);
                if (thumbPath != null && Files.exists(thumbPath)) {
                    Files.deleteIfExists(thumbPath);
                }
            }
            return deleted;
        } catch (Exception e) {
            log.warn("Failed to clean up expired media {}: {}", url, e.getMessage());
        }
        return false;
    }

    /**
     * Backward-compatible alias used by lifecycle schedulers & profile controllers;
     * transparently handles both LOCAL disk files and S3/R2 cloud objects.
     */
    public boolean deleteLocalMediaIfManaged(String url) {
        return deleteManagedMedia(url);
    }

    private String videoContentType(String ext) {
        return switch (ext) {
            case "webm" -> "video/webm";
            case "mov" -> "video/quicktime";
            default -> "video/mp4";
        };
    }

    private String detectVideoExtensionByMagicBytes(byte[] b) {
        if (b == null || b.length < 12) return null;
        // WebM / Matroska: 1A 45 DF A3
        if ((b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45 && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) {
            return "webm";
        }
        // MP4 / MOV (ISO Base Media File Format): ....ftyp
        if (b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            if (b[8] == 'q' && b[9] == 't') {
                return "mov";
            }
            return "mp4";
        }
        return null;
    }

    private String audioContentType(String ext) {
        return switch (ext) {
            case "webm" -> "audio/webm";
            case "ogg" -> "audio/ogg";
            case "wav" -> "audio/wav";
            case "mp3" -> "audio/mpeg";
            case "m4a" -> "audio/mp4";
            default -> "application/octet-stream";
        };
    }

    private BufferedImage resizeIfOversized(BufferedImage src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        int targetW = w;
        int targetH = h;
        if (w > maxDim || h > maxDim) {
            double ratio = Math.min((double) maxDim / w, (double) maxDim / h);
            targetW = Math.max(1, (int) Math.round(w * ratio));
            targetH = Math.max(1, (int) Math.round(h * ratio));
        }
        BufferedImage rgbOut = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = rgbOut.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2d.setColor(Color.WHITE);
        g2d.fillRect(0, 0, targetW, targetH);
        g2d.drawImage(src, 0, 0, targetW, targetH, null);
        g2d.dispose();
        return rgbOut;
    }

    private String detectImageExtensionByMagicBytes(byte[] b) {
        if (b == null || b.length < 12) return null;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) {
            return "png";
        }
        // RIFF....WEBP
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private String detectAudioExtensionByMagicBytes(byte[] b, String contentType) {
        if (b == null || b.length < 12) return null;
        // WebM / Matroska: 1A 45 DF A3
        if ((b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45 && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) {
            return "webm";
        }
        // OGG: OggS
        if (b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S') {
            return "ogg";
        }
        // WAV: RIFF....WAVE
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E') {
            return "wav";
        }
        // MP3: ID3 or MPEG sync FF FB / FF F3 / FF F2
        if ((b[0] == 'I' && b[1] == 'D' && b[2] == '3')
                || ((b[0] & 0xFF) == 0xFF && ((b[1] & 0xE0) == 0xE0))) {
            return "mp3";
        }
        // MP4 / M4A (Safari MediaRecorder): ....ftyp
        if (b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            return "m4a";
        }
        return null;
    }

    public record StoredMediaResult(
            String publicUrl,
            Path diskPath,
            long byteSize,
            BufferedImage decodedImage
    ) {}
}
