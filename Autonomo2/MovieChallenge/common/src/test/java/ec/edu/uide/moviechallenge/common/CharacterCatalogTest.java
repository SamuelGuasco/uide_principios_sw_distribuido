package ec.edu.uide.moviechallenge.common;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.json.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.catalog.CatalogImages.GameResult;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import static org.junit.jupiter.api.Assertions.*;

class CharacterCatalogTest {
    // Gradle ejecuta las pruebas con common como directorio de trabajo.
    private static final Path PROJECT = Path.of("..").toAbsolutePath().normalize();
    private static final List<String> IMAGES = List.of("darth-vader.jpg", "harry-potter.jpg",
            "jack-sparrow.jpg", "iron-man.jpg", "batman.jpg", "shrek.jpg", "victory.jpg", "defeat.jpg");
    private static CharacterCatalog production;
    @TempDir Path temporary;

    @BeforeAll static void loadProduction() throws Exception { production = CharacterCatalog.load(PROJECT); }

    private JSONObject fixture() throws IOException {
        Files.createDirectories(temporary.resolve("data"));
        Files.createDirectories(temporary.resolve("img"));
        for (String image : IMAGES) {
            Files.copy(PROJECT.resolve("img").resolve(image), temporary.resolve("img").resolve(image));
        }
        return new JSONObject(Files.readString(PROJECT.resolve("data/characters.json"), StandardCharsets.UTF_8));
    }

    private void write(JSONObject root) throws IOException {
        Files.writeString(temporary.resolve("data/characters.json"), root.toString(), StandardCharsets.UTF_8);
    }

    private void invalid(JSONObject root, String expected) throws IOException {
        write(root);
        IOException error = assertThrows(IOException.class, () -> CharacterCatalog.load(temporary));
        assertTrue(error.getMessage().contains(expected), error.getMessage());
    }

    @Test void completeCatalogAndAllTwentyFourOrderedClues() {
        List<String> names = List.of("Darth Vader", "Harry Potter", "Jack Sparrow", "Iron Man", "Batman", "Shrek");
        List<String> franchises = List.of("Star Wars", "Harry Potter", "Piratas del Caribe", "Marvel", "The Dark Knight", "Shrek");
        List<List<String>> clues = List.of(
                List.of("Alguna vez fui un caballero Jedi.", "Utilizo un sable de luz rojo.",
                        "Sirvo al Imperio Galáctico.", "Soy el padre de Luke Skywalker."),
                List.of("Estudié en un colegio de magia.", "Mis mejores amigos son Ron y Hermione.",
                        "Tengo una cicatriz en forma de rayo.", "Soy conocido como el niño que sobrevivió."),
                List.of("Navego por los mares del Caribe.", "Tengo una brújula poco convencional.",
                        "Soy capitán de la Perla Negra.", "Siempre insisto en que me llamen capitán."),
                List.of("Soy un inventor multimillonario.", "Construí una armadura para escapar de mi cautiverio.",
                        "Formo parte de los Vengadores.", "Mi verdadero nombre es Tony Stark."),
                List.of("Combato el crimen sin superpoderes.", "Mi mayordomo se llama Alfred.",
                        "Protejo Ciudad Gótica.", "Mi mayor enemigo es el Joker."),
                List.of("Prefiero vivir lejos de los demás.", "Mi mejor amigo es un burro parlante.",
                        "Estoy enamorado de la princesa Fiona.", "Soy un ogro verde que vive en un pantano."));
        assertEquals(6, production.characters().size());
        for (int i = 0; i < 6; i++) {
            MovieCharacter character = production.characters().get(i);
            assertEquals(names.get(i), character.name());
            assertEquals(franchises.get(i), character.franchise());
            assertEquals(IMAGES.get(i), character.image());
            assertEquals(clues.get(i), character.clues());
        }
    }

    @Test void allCanonicalNamesAndApprovedAliasesMatch() {
        List<List<String>> aliases = List.of(List.of("Darth Vader", "Anakin Skywalker"), List.of("Harry Potter"),
                List.of("Jack Sparrow", "Capitán Jack Sparrow"), List.of("Iron Man", "Tony Stark"),
                List.of("Batman", "Bruce Wayne"), List.of("Shrek"));
        for (int i = 0; i < aliases.size(); i++) {
            MovieCharacter character = production.characters().get(i);
            assertEquals(aliases.get(i), character.aliases());
            assertSame(character, production.findByAnswer(character.name()).orElseThrow());
            for (String alias : aliases.get(i)) { assertSame(character, production.findByAnswer(alias).orElseThrow()); }
        }
    }

    @ParameterizedTest @ValueSource(strings = {" capitán   JACK sparrow ", "CAPITAN JACK SPARROW",
            "\tCapita\u0301n\nJack\tSparrow\r", "\u00a0CAPITÁN\u2003JACK\u00a0SPARROW\u00a0"})
    void normalizesAccentsCaseAndUnicodeWhitespace(String answer) {
        assertEquals("jack-sparrow", production.findByAnswer(answer).orElseThrow().id());
    }

    @ParameterizedTest @ValueSource(strings = {"", "   ", "Jack", "Harry Poter", "Batman!", "Superman"})
    void unknownAnswersDoNotUseFuzzyMatching(String answer) {
        assertTrue(production.findByAnswer(answer).isEmpty());
    }

    @Test void nullAnswerIsUnknownAndNormalizationIsLocaleIndependent() {
        assertTrue(production.findByAnswer(null).isEmpty());
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("iron-man", production.findByAnswer("IRON MAN").orElseThrow().id());
        } finally { Locale.setDefault(previous); }
    }

    @Test void catalogAndImagesAreImmutableSnapshots() throws Exception {
        JSONObject root = fixture(); write(root);
        CharacterCatalog catalog = CharacterCatalog.load(temporary);
        MovieCharacter character = catalog.characters().getFirst();
        assertThrows(UnsupportedOperationException.class, () -> catalog.characters().clear());
        assertThrows(UnsupportedOperationException.class, () -> character.aliases().clear());
        assertThrows(UnsupportedOperationException.class, () -> character.clues().clear());
        byte[] original = catalog.images().bytes(character.image());
        byte[] changed = catalog.images().bytes(character.image()); changed[0] = 0;
        assertArrayEquals(original, catalog.images().bytes(character.image()));
        var image = catalog.images().bufferedImage(character.image());
        int pixel = image.getRGB(0, 0); image.setRGB(0, 0, ~pixel);
        assertEquals(pixel, catalog.images().bufferedImage(character.image()).getRGB(0, 0));
        Files.delete(temporary.resolve("img").resolve(character.image()));
        Files.writeString(temporary.resolve("data/characters.json"), "broken", StandardCharsets.UTF_8);
        assertArrayEquals(original, catalog.images().bytes(character.image()));
        assertEquals(6, catalog.characters().size());
        List<String> aliases = new ArrayList<>(List.of("Example"));
        List<String> clues = new ArrayList<>(List.of("Uno", "Dos", "Tres", "Cuatro"));
        MovieCharacter model = new MovieCharacter("example", "Example", "Movie", aliases, "example.jpg", clues);
        aliases.clear(); clues.clear();
        assertEquals(1, model.aliases().size()); assertEquals(4, model.clues().size());
    }

    @ParameterizedTest @ValueSource(strings = {"darth-vader.jpg", "harry-potter.jpg", "jack-sparrow.jpg",
            "iron-man.jpg", "batman.jpg", "shrek.jpg", "victory.jpg", "defeat.jpg"})
    void eightJpegsHaveExpectedDimensionsAndBase64Compatibility(String filename) throws Exception {
        byte[] bytes = production.images().bytes(filename);
        assertTrue(bytes.length < 50_000, filename);
        assertEquals(0xff, bytes[0] & 255); assertEquals(0xd8, bytes[1] & 255);
        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = ImageIO.getImageReaders(input).next();
            try { assertEquals("JPEG", reader.getFormatName().toUpperCase(Locale.ROOT)); }
            finally { reader.dispose(); }
        }
        var image = production.images().bufferedImage(filename);
        assertEquals(400, image.getWidth()); assertEquals(400, image.getHeight());
        assertArrayEquals(bytes, ImageUtils.decode(production.images().base64(filename)));
        assertArrayEquals(Files.readAllBytes(PROJECT.resolve("img").resolve(filename)), bytes);
    }

    @Test void resultImagesAndUnlistedResources() {
        assertArrayEquals(production.images().bytes("victory.jpg"), production.images().resultBytes(GameResult.VICTORY));
        assertArrayEquals(production.images().bytes("defeat.jpg"), production.images().resultBytes(GameResult.DEFEAT));
        assertThrows(IllegalArgumentException.class, () -> production.images().bytes("unknown.jpg"));
    }

    @ParameterizedTest @ValueSource(strings = {"id", "name", "franchise", "aliases", "image", "clues"})
    void missingRequiredFields(String field) throws Exception {
        JSONObject root = fixture(); root.getJSONArray("characters").getJSONObject(0).remove(field);
        invalid(root, field);
    }

    @ParameterizedTest @ValueSource(strings = {"id", "name", "franchise", "aliases", "image", "clues"})
    void wrongFieldTypes(String field) throws Exception {
        JSONObject root = fixture(); root.getJSONArray("characters").getJSONObject(0).put(field, 42);
        invalid(root, field);
    }

    @ParameterizedTest @ValueSource(strings = {"id", "name", "franchise", "image"})
    void emptyTextFields(String field) throws Exception {
        JSONObject root = fixture(); root.getJSONArray("characters").getJSONObject(0).put(field, " \t ");
        invalid(root, field);
    }

    @Test void emptyInvalidAndDuplicateAliases() throws Exception {
        JSONObject root = fixture(); JSONObject entry = root.getJSONArray("characters").getJSONObject(0);
        entry.put("aliases", new JSONArray()); invalid(root, "alias");
        entry.put("aliases", new JSONArray().put(" ")); invalid(root, "alias");
        entry.put("aliases", new JSONArray().put(3)); invalid(root, "aliases");
        entry.put("aliases", new JSONArray().put("Vader").put(" VÁDER ")); invalid(root, "duplicado");
    }

    @Test void exactlyFourDistinctNonEmptyStringClues() throws Exception {
        JSONObject root = fixture(); JSONObject entry = root.getJSONArray("characters").getJSONObject(0);
        entry.put("clues", new JSONArray(List.of("Uno", "Dos", "Tres"))); invalid(root, "cuatro");
        entry.getJSONArray("clues").put("Cuatro").put("Cinco"); invalid(root, "cuatro");
        entry.put("clues", new JSONArray(List.of("Uno", "Dos", "Tres", " "))); invalid(root, "pista");
        entry.put("clues", new JSONArray(List.of("Uno", "Dos", "Tres", " ÚNO "))); invalid(root, "duplicado");
        entry.put("clues", new JSONArray().put("Uno").put("Dos").put("Tres").put(4)); invalid(root, "clues");
    }

    @Test void duplicateIdsAndAmbiguousNamesOrAliases() throws Exception {
        JSONObject root = fixture(); JSONArray entries = root.getJSONArray("characters");
        JSONObject first = entries.getJSONObject(0); JSONObject second = entries.getJSONObject(1);
        second.put("id", first.getString("id")); invalid(root, "Identificador duplicado");
        second.put("id", "harry-potter");
        second.put("aliases", new JSONArray().put(" ANÁKIN   SKYWALKER ")); invalid(root, "ambiguo");
        second.put("aliases", new JSONArray().put("Other")); second.put("name", " DARTH VÁDER ");
        invalid(root, "ambiguo");
    }

    @ParameterizedTest @ValueSource(strings = {"../batman.jpg", "..\\batman.jpg", "/tmp/batman.jpg",
            "C:\\img\\batman.jpg", "sub/batman.jpg", "sub\\batman.jpg", "file:batman.jpg", "..", "batman.jpg/.."})
    void rejectsUnsafePathsOnEitherPlatform(String filename) throws Exception {
        JSONObject root = fixture(); root.getJSONArray("characters").getJSONObject(0).put("image", filename);
        invalid(root, "inseguro");
    }

    @ParameterizedTest @ValueSource(strings = {"darth-vader.jpg", "victory.jpg", "defeat.jpg"})
    void missingCharacterAndResultImages(String filename) throws Exception {
        JSONObject root = fixture(); Files.delete(temporary.resolve("img").resolve(filename));
        invalid(root, filename);
    }

    @ParameterizedTest @ValueSource(strings = {"darth-vader.jpg", "victory.jpg", "defeat.jpg"})
    void invalidCharacterAndResultImages(String filename) throws Exception {
        JSONObject root = fixture(); Files.writeString(temporary.resolve("img").resolve(filename), "Not an image");
        invalid(root, filename);
    }

    @Test void missingCatalogAndMalformedUtf8OrJson() throws Exception {
        IOException missing = assertThrows(IOException.class, () -> CharacterCatalog.load(temporary));
        assertTrue(missing.getMessage().contains("characters.json"));
        fixture();
        for (String text : List.of("", "{", "[]", "{}", "{\"characters\": []}",
                "{\"characters\": [null]}", "{\"characters\": [42]}", "{'characters': []}",
                "{\"characters\": []} garbage")) {
            Files.writeString(temporary.resolve("data/characters.json"), text, StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> CharacterCatalog.load(temporary), text);
        }
        Files.write(temporary.resolve("data/characters.json"), new byte[] {(byte) 0xc3, 0x28});
        assertThrows(IOException.class, () -> CharacterCatalog.load(temporary));
        Files.write(temporary.resolve("data/characters.json"), new byte[CharacterCatalog.MAX_CATALOG_BYTES + 1]);
        assertThrows(IOException.class, () -> CharacterCatalog.load(temporary));
    }

    @Test void rootPathCanBeAbsoluteOrRelative() throws Exception {
        assertEquals(production.characters(), CharacterCatalog.load(Path.of("..")).characters());
    }
}
