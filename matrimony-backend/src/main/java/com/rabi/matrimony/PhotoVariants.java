package com.rabi.matrimony;

import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

@Component
class PhotoVariants {

    enum Variant {
        BLURRED, WATERMARKED;

        String key(String original) {
            return original + (this == BLURRED ? ".blurred.jpg" : ".watermarked.jpg");
        }
    }

    PhotoSanitizer.CleanPhoto render(byte[] bytes, Variant variant) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unreadable image");
            var reader = readers.next();
            BufferedImage original;
            try {
                reader.setInput(input, true, true);
                original = reader.read(0);
            } finally {
                reader.dispose();
            }
            int longestSide = Math.max(original.getWidth(), original.getHeight());
            int blurSize = Math.max(1, Math.min(24, longestSide / 8));
            BufferedImage source = variant == Variant.BLURRED ? scale(original, blurSize) : original;
            BufferedImage image = scale(source, 900, original.getWidth(), original.getHeight());
            var graphics = image.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(10, Math.min(36, image.getWidth() / 12))));
                graphics.rotate(-Math.PI / 7, image.getWidth() / 2.0, image.getHeight() / 2.0);
                graphics.setComposite(AlphaComposite.SrcOver.derive(0.55f));
                String label = "Matrimony";
                int spacing = graphics.getFontMetrics().stringWidth(label) + 32;
                for (int y = -image.getHeight(); y < image.getHeight() * 2; y += 64) {
                    for (int x = -image.getWidth(); x < image.getWidth() * 2; x += spacing) {
                        graphics.setColor(Color.BLACK);
                        graphics.drawString(label, x + 1, y + 1);
                        graphics.setColor(Color.WHITE);
                        graphics.drawString(label, x, y);
                    }
                }
            } finally {
                graphics.dispose();
            }
            var bytesOut = new ByteArrayOutputStream();
            try (var output = new MemoryCacheImageOutputStream(bytesOut)) {
                if (!ImageIO.write(image, "jpeg", output)) throw new IOException("JPEG encoder unavailable");
            }
            return new PhotoSanitizer.CleanPhoto(bytesOut.toByteArray(), "image/jpeg", ".jpg");
        } catch (IOException e) {
            throw PhotoUploadException.storageUnavailable();
        }
    }

    private BufferedImage scale(BufferedImage source, int maxSide) {
        return scale(source, maxSide, source.getWidth(), source.getHeight());
    }

    private BufferedImage scale(BufferedImage source, int maxSide, int originalWidth, int originalHeight) {
        double factor = Math.min(1.0, maxSide / (double) Math.max(originalWidth, originalHeight));
        int width = Math.max(1, (int) Math.round(originalWidth * factor));
        int height = Math.max(1, (int) Math.round(originalHeight * factor));
        var result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = result.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }
}
