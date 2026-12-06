package com.rabi.matrimony.service;

import com.rabi.matrimony.exception.PhotoUploadException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;

@Component
public class PhotoSanitizer {

    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_PIXELS = 12_000_000;

    CleanPhoto sanitize(MultipartFile file) {
        if (file.isEmpty()) {
            throw new PhotoUploadException(HttpStatus.BAD_REQUEST, "PHOTO_REQUIRED", "Select a photo to upload.", true);
        }
        if (file.getSize() > MAX_BYTES) {
            throw PhotoUploadException.tooLarge();
        }

        try (var source = file.getInputStream(); var input = new MemoryCacheImageInputStream(source)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw unsupported();
            }

            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) {
                    throw unsupported();
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw new PhotoUploadException(HttpStatus.BAD_REQUEST, "PHOTO_DIMENSIONS_INVALID",
                            "Use an image with no more than 12 megapixels.", true);
                }
                return reencode(reader.read(0), format);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new PhotoUploadException(HttpStatus.BAD_REQUEST, "PHOTO_INVALID",
                    "This image could not be read. Upload a valid JPEG or PNG.", true);
        }
    }

    private CleanPhoto reencode(BufferedImage source, String format) throws IOException {
        boolean png = format.equals("png");
        var pixels = new BufferedImage(source.getWidth(), source.getHeight(),
                png ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = pixels.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }

        if (png && source.getColorModel().hasAlpha() && isTransparent(pixels)) {
            throw new PhotoUploadException(HttpStatus.BAD_REQUEST, "PHOTO_TRANSPARENT",
                    "Choose a photo with visible content.", true);
        }
        var buffer = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(buffer)) {
            if (!ImageIO.write(pixels, format, output)) {
                throw new IOException("Image encoder is unavailable");
            }
        }
        if (buffer.size() > MAX_BYTES) {
            throw PhotoUploadException.tooLarge();
        }
        return new CleanPhoto(buffer.toByteArray(), png ? "image/png" : "image/jpeg", png ? ".png" : ".jpg");
    }

    private static boolean isTransparent(BufferedImage pixels) {
        var alpha = pixels.getAlphaRaster();
        int[] row = new int[pixels.getWidth()];
        for (int y = 0; y < pixels.getHeight(); y++) {
            alpha.getSamples(0, y, row.length, 1, 0, row);
            for (int value : row) {
                if (value != 0) return false;
            }
        }
        return true;
    }

    private PhotoUploadException unsupported() {
        return new PhotoUploadException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PHOTO_TYPE_UNSUPPORTED",
                "Upload a JPEG or PNG image.", true);
    }

    public record CleanPhoto(byte[] content, String contentType, String extension) {
    }
}
