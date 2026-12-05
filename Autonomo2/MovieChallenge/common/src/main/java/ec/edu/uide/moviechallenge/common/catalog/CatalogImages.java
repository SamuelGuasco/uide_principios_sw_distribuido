package ec.edu.uide.moviechallenge.common.catalog;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;

/** Instantánea validada de recursos: los llamadores reciben copias de los bytes. */
public final class CatalogImages {
    public enum GameResult {
        VICTORY("victory.jpg"), DEFEAT("defeat.jpg");
        private final String filename;
        GameResult(String filename) { this.filename = filename; }
        public String filename() { return filename; }
    }

    private final Map<String, byte[]> images;

    CatalogImages(Path projectRoot, Collection<MovieCharacter> characters) throws IOException {
        Path root = projectRoot.toRealPath();
        Path imageDirectory = root.resolve("img").toRealPath();
        if (!imageDirectory.startsWith(root)) { throw new IOException("El directorio img sale del proyecto."); }
        Map<String, byte[]> loaded = new HashMap<>();
        for (MovieCharacter character : characters) {
            load(imageDirectory, character.image(), loaded);
        }
        for (GameResult result : GameResult.values()) { load(imageDirectory, result.filename(), loaded); }
        images = Map.copyOf(loaded);
    }

    private static void load(Path directory, String filename, Map<String, byte[]> loaded) throws IOException {
        // Solo nombres simples: rechaza separadores de Windows/Linux, unidades y traversal.
        if (!filename.matches("[a-z0-9]+(?:-[a-z0-9]+)*\\.(jpg|jpeg|png)")) {
            throw new IOException("Nombre de imagen inseguro: " + filename);
        }
        if (loaded.containsKey(filename)) { return; }
        try {
            Path file = directory.resolve(filename).toRealPath();
            if (!file.startsWith(directory) || !Files.isRegularFile(file)) {
                throw new IOException("El recurso sale de img o no es un archivo regular.");
            }
            loaded.put(filename, ImageUtils.read(file));
        } catch (IOException ex) {
            throw new IOException("No se pudo cargar la imagen " + filename + ": " + ex.getMessage(), ex);
        }
    }

    public byte[] bytes(String filename) {
        byte[] image = images.get(filename);
        if (image == null) { throw new IllegalArgumentException("Imagen no catalogada: " + filename); }
        return image.clone();
    }

    public byte[] resultBytes(GameResult result) { return bytes(result.filename()); }
    public String base64(String filename) throws IOException { return ImageUtils.encode(bytes(filename)); }
    public BufferedImage bufferedImage(String filename) throws IOException {
        return ImageUtils.toBufferedImage(bytes(filename));
    }
}
