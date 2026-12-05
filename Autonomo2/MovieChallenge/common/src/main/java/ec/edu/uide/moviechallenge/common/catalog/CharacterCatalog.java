package ec.edu.uide.moviechallenge.common.catalog;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Catálogo compartido por los futuros servidores TCP y UDP, sin estado de partida. */
public final class CharacterCatalog {
    public static final int MAX_CATALOG_BYTES = 1024 * 1024;
    private final List<MovieCharacter> characters;
    private final Map<String, MovieCharacter> answers;
    private final CatalogImages images;

    private CharacterCatalog(Path root, List<MovieCharacter> loaded) throws IOException {
        Map<String, MovieCharacter> lookup = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (MovieCharacter character : loaded) {
            if (!ids.add(character.id())) { throw new IOException("Identificador duplicado: " + character.id()); }
            List<String> names = new ArrayList<>(character.aliases());
            names.add(character.name());
            for (String name : names) {
                String key = AnswerNormalizer.normalize(name);
                MovieCharacter previous = lookup.putIfAbsent(key, character);
                // El nombre canónico puede figurar también en sus propios alias.
                if (previous != null && previous != character) {
                    throw new IOException("Nombre o alias ambiguo: " + name + " ("
                            + previous.id() + " y " + character.id() + ")");
                }
            }
        }
        characters = List.copyOf(loaded);
        answers = Map.copyOf(lookup);
        images = new CatalogImages(root, characters);
    }

    public static CharacterCatalog load(Path projectRoot) throws IOException {
        Path file = projectRoot.resolve("data").resolve("characters.json");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(MAX_CATALOG_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_CATALOG_BYTES) {
                throw new IOException("El catálogo debe ocupar entre 1 byte y 1 MiB.");
            }
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JSONTokener tokens = new JSONTokener(text,
                    new JSONParserConfiguration().withStrictMode().withMaxNestingDepth(16));
            Object value = tokens.nextValue();
            if (tokens.nextClean() != 0) { throw new JSONException("Contenido adicional tras el JSON."); }
            if (!(value instanceof JSONObject object)) { throw new JSONException("Se requiere un objeto raíz."); }
            JSONArray entries = object.getJSONArray("characters");
            if (entries.isEmpty()) { throw new JSONException("La lista characters no puede estar vacía."); }
            List<MovieCharacter> loaded = new ArrayList<>();
            for (int i = 0; i < entries.length(); i++) {
                try {
                    JSONObject entry = entries.getJSONObject(i);
                    loaded.add(new MovieCharacter(entry.getString("id"), entry.getString("name"),
                            entry.getString("franchise"), strings(entry.getJSONArray("aliases"), "aliases"),
                            entry.getString("image"), strings(entry.getJSONArray("clues"), "clues")));
                } catch (JSONException | IllegalArgumentException ex) {
                    throw new IOException("Entrada " + (i + 1) + " inválida: " + ex.getMessage(), ex);
                }
            }
            return new CharacterCatalog(projectRoot, loaded);
        } catch (IOException | JSONException ex) {
            throw new IOException("No se pudo cargar el catálogo " + file + ": " + ex.getMessage(), ex);
        }
    }

    private static List<String> strings(JSONArray array, String field) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            if (!(array.get(i) instanceof String text)) {
                throw new IllegalArgumentException("El campo " + field + " solo admite cadenas de texto.");
            }
            values.add(text);
        }
        return values;
    }

    public List<MovieCharacter> characters() { return characters; }
    public Optional<MovieCharacter> findByAnswer(String answer) {
        return Optional.ofNullable(answers.get(AnswerNormalizer.normalize(answer)));
    }
    public CatalogImages images() { return images; }
}
