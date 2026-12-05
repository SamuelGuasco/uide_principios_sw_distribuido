package ec.edu.uide.moviechallenge.common.game;

import java.io.IOException;
import java.util.*;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.catalog.CatalogImages.GameResult;

/** Las imágenes se codifican antes de aceptar clientes, fuera del tiempo de juego. */
public final class GameResources {
    private final CharacterCatalog catalog;
    private final Map<String, String> images;

    public GameResources(CharacterCatalog catalog) throws IOException {
        if (catalog.characters().size() < 3) { throw new IOException("Se requieren al menos tres personajes."); }
        this.catalog = catalog;
        Map<String, String> encoded = new HashMap<>();
        for (MovieCharacter character : catalog.characters()) {
            encoded.put(character.image(), catalog.images().base64(character.image()));
        }
        for (GameResult result : GameResult.values()) {
            encoded.put(result.filename(), catalog.images().base64(result.filename()));
        }
        images = Map.copyOf(encoded);
    }

    public CharacterCatalog catalog() { return catalog; }
    public String image(String filename) { return images.get(filename); }
}
