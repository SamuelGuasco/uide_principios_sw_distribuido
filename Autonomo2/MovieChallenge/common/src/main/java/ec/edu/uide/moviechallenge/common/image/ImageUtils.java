package ec.edu.uide.moviechallenge.common.image;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Base64;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;

public final class ImageUtils {
    public static final int MAX_IMAGE_BYTES = 1024 * 1024;
    public static final int MAX_BASE64_CHARS = 4 * ((MAX_IMAGE_BYTES + 2) / 3);
    public static final long MAX_PIXELS = 4_000_000;

    private ImageUtils() { }

    public static byte[] read(Path path) throws IOException {
        // La lectura acotada protege incluso si el archivo crece mientras se lee.
        try (InputStream input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(MAX_IMAGE_BYTES + 1);
            validate(bytes);
            return bytes;
        }
    }

    public static String encode(byte[] bytes) throws IOException {
        validate(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    public static byte[] decode(String data) throws IOException {
        if (data == null || data.isEmpty() || data.length() > MAX_BASE64_CHARS) {
            throw new IOException("Tamaño Base64 inválido.");
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(data);
            if (!Base64.getEncoder().encodeToString(bytes).equals(data)) {
                throw new IOException("Base64 no canónico.");
            }
            validate(bytes);
            return bytes;
        } catch (IllegalArgumentException ex) {
            throw new IOException("Base64 inválido.", ex);
        }
    }

    public static void validate(byte[] bytes) throws IOException { toBufferedImage(bytes); }

    public static BufferedImage toBufferedImage(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
            throw new IOException("La imagen debe ocupar entre 1 byte y 1 MiB.");
        }
        // Se comprueban dimensiones antes de reservar el mapa de píxeles.
        try (ImageInputStream input = new javax.imageio.stream.MemoryCacheImageInputStream(
                new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) { throw new IOException("Imagen no reconocida."); }
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) {
                    throw new IOException("Solo se admiten PNG y JPEG.");
                }
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                    throw new IOException("Imagen superior a cuatro millones de píxeles.");
                }
                BufferedImage image = reader.read(0);
                if (image == null) { throw new IOException("No se pudo reconstruir la imagen."); }
                return image;
            } finally { reader.dispose(); }
        }
    }
}
