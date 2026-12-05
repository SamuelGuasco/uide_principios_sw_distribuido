package ec.edu.uide.moviechallenge.common;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import static org.junit.jupiter.api.Assertions.*;

class ImageUtilsTest {
    @TempDir Path directory;

    static byte[] image(String format, int size) throws IOException {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(42);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) { image.setRGB(x, y, random.nextInt(0x1000000)); }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, output));
        return output.toByteArray();
    }

    @ParameterizedTest @ValueSource(strings = {"png", "jpeg"})
    void base64AndLocalFileRoundTrip(String format) throws Exception {
        byte[] bytes = image(format, 20);
        String base64 = ImageUtils.encode(bytes);
        assertArrayEquals(bytes, ImageUtils.decode(base64));
        BufferedImage restored = ImageUtils.toBufferedImage(bytes);
        assertEquals(20, restored.getWidth()); assertEquals(20, restored.getHeight());
        Path file = directory.resolve("image." + format); Files.write(file, bytes);
        assertArrayEquals(bytes, ImageUtils.read(file));
    }

    @ParameterizedTest @ValueSource(strings = {"", "%%%", "AAAA", "YQ", "YQ==\n"})
    void invalidBase64OrImage(String value) {
        assertThrows(IOException.class, () -> ImageUtils.decode(value));
    }

    @Test void rejectsInvalidFormatsAndSizeLimits() throws Exception {
        assertThrows(IOException.class, () -> ImageUtils.validate(new byte[0]));
        assertThrows(IOException.class, () -> ImageUtils.validate(new byte[ImageUtils.MAX_IMAGE_BYTES + 1]));
        assertThrows(IOException.class, () -> ImageUtils.decode("A".repeat(ImageUtils.MAX_BASE64_CHARS + 1)));
        assertThrows(IOException.class, () -> ImageUtils.validate(image("gif", 2)));
        Path file = directory.resolve("oversize.png");
        Files.write(file, new byte[ImageUtils.MAX_IMAGE_BYTES + 1]);
        assertThrows(IOException.class, () -> ImageUtils.read(file));
    }

    @Test void rejectsExcessiveDimensionsBeforeDecoding() throws Exception {
        BufferedImage large = new BufferedImage(2001, 2000, BufferedImage.TYPE_BYTE_BINARY);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(large, "png", output);
        assertTrue(output.size() < ImageUtils.MAX_IMAGE_BYTES);
        assertThrows(IOException.class, () -> ImageUtils.toBufferedImage(output.toByteArray()));
    }
}
