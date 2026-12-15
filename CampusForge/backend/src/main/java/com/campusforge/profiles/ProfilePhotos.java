package com.campusforge.profiles;

import com.campusforge.api.ApiException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
class ProfilePhotos {
    private static final int MAX_FILE_SIZE = 2 * 1024 * 1024;
    private static final int MAX_DIMENSION = 4096;
    private static final int PHOTO_SIZE = 256;
    private final JdbcClient jdbc;

    ProfilePhotos(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    byte[] get(UUID userId) {
        return jdbc.sql("SELECT photo FROM profile WHERE user_id = :id AND photo IS NOT NULL")
            .param("id", userId).query(byte[].class).optional()
            .orElseThrow(() -> new ApiException(404, "PHOTO_NOT_FOUND", "No profile photo has been uploaded."));
    }

    UUID replace(UUID userId, MultipartFile file) {
        byte[] photo = normalize(file);
        UUID version = UUID.randomUUID();
        update(userId, photo, version);
        return version;
    }

    void remove(UUID userId) {
        update(userId, null, null);
    }

    private void update(UUID userId, byte[] photo, UUID version) {
        int changed = jdbc.sql("UPDATE profile SET photo = :photo, photo_version = :version WHERE user_id = :id")
            .param("photo", photo, java.sql.Types.BINARY).param("version", version).param("id", userId).update();
        if (changed == 0) {
            throw new ApiException(404, "PROFILE_NOT_FOUND", "Profile could not be found.");
        }
    }

    private static byte[] normalize(MultipartFile file) {
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ApiException(413, "UPLOAD_TOO_LARGE", "Choose a photo up to 2 MB.");
        }
        try (var input = file.getInputStream(); var imageInput = new MemoryCacheImageInputStream(input)) {
            var readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) {
                throw invalidPhoto();
            }
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) {
                    throw invalidPhoto();
                }
                reader.setInput(imageInput, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
                    throw invalidPhoto();
                }
                return squarePhoto(reader.read(0), width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw invalidPhoto();
        }
    }

    private static byte[] squarePhoto(BufferedImage original, int width, int height) throws IOException {
        int side = Math.min(width, height);
        int size = Math.min(side, PHOTO_SIZE);
        var square = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int x = (width - side) / 2;
        int y = (height - side) / 2;
        Graphics2D graphics = square.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(original, 0, 0, size, size, x, y, x + side, y + side, null);
        } finally {
            graphics.dispose();
        }
        var normalized = new ByteArrayOutputStream();
        ImageIO.write(square, "PNG", normalized);
        return normalized.toByteArray();
    }

    private static ApiException invalidPhoto() {
        return new ApiException(400, "INVALID_PROFILE_PHOTO", "Choose a valid JPEG or PNG up to 4096 × 4096 pixels.");
    }
}
