package ec.edu.uide.moviechallenge.common.game;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.*;
import java.nio.file.*;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.json.*;
import ec.edu.uide.moviechallenge.common.catalog.AnswerNormalizer;

/** Almacén local de un solo servidor. Un archivo no validado nunca se sobrescribe. */
public class LeaderboardStore {
    public static final String VERSION = "1.0";
    private final Path file;
    private boolean writable;

    public LeaderboardStore(Path file) { this.file = file.toAbsolutePath().normalize(); }
    public Path file() { return file; }

    public synchronized List<Leaderboard.Entry> load() throws IOException {
        writable = false;
        try {
            Files.createDirectories(file.getParent());
            String text;
            try { text = Files.readString(file, StandardCharsets.UTF_8); }
            catch (NoSuchFileException ex) {
                // Un respaldo de fallback puede indicar un reemplazo interrumpido.
                if (Files.exists(backupFile())) {
                    throw new IOException("Falta el archivo principal, pero existe un respaldo. Restaure el respaldo antes de guardar.");
                }
                writable = true; return List.of();
            }
            JSONTokener tokens = new JSONTokener(text, new JSONParserConfiguration().withStrictMode().withMaxNestingDepth(16));
            Object value = tokens.nextValue();
            if (tokens.nextClean() != 0 || !(value instanceof JSONObject root)) {
                throw new IOException("Se requiere un único objeto JSON.");
            }
            if (!VERSION.equals(string(root, "version"))) { throw new IOException("Versión de clasificación no soportada."); }
            JSONArray entries = root.getJSONArray("entries");
            List<Leaderboard.Entry> loaded = new ArrayList<>();
            Set<UUID> ids = new HashSet<>(); Set<Long> sequences = new HashSet<>();
            for (int i = 0; i < entries.length(); i++) {
                try {
                    JSONObject entry = entries.getJSONObject(i);
                    String idText = string(entry, "gameId"); UUID id = UUID.fromString(idText);
                    if (!id.toString().equals(idText)) { throw new IOException("gameId requiere un UUID canónico."); }
                    String result = string(entry, "result");
                    if (!result.equals("victory") && !result.equals("defeat")) { throw new IOException("Resultado no soportado."); }
                    long sequence = integer(entry, "sequence");
                    Leaderboard.Entry record = new Leaderboard.Entry(id, string(entry, "playerName"),
                            Math.toIntExact(integer(entry, "score")), Math.toIntExact(integer(entry, "correctGuesses")),
                            result.equals("victory"), sequence, Instant.parse(string(entry, "completedAt")));
                    validate(record);
                    if (!ids.add(id)) { throw new IOException("gameId duplicado."); }
                    if (!sequences.add(sequence)) { throw new IOException("Secuencia duplicada."); }
                    loaded.add(record);
                } catch (IOException | IllegalArgumentException | JSONException | DateTimeParseException | ArithmeticException ex) {
                    throw new IOException("Registro " + (i + 1) + " inválido: " + ex.getMessage(), ex);
                }
            }
            writable = true;
            return List.copyOf(loaded);
        } catch (IOException | JSONException ex) {
            String preservation = preserveOriginal();
            throw new IOException("No se pudo cargar " + file + ": " + ex.getMessage()
                    + ". Persistencia bloqueada para proteger los datos. " + preservation, ex);
        }
    }

    private String preserveOriginal() {
        if (!Files.isRegularFile(file)) { return "El original no se modificó."; }
        Path recovery = file.resolveSibling(file.getFileName() + ".recovery-" + UUID.randomUUID() + ".bak");
        try {
            Files.copy(file, recovery);
            return "Copia conservada en " + recovery;
        } catch (IOException ex) {
            return "No fue posible copiar el respaldo: " + ex.getMessage() + ". El original no se modificó.";
        }
    }

    public synchronized void save(List<Leaderboard.Entry> entries) throws IOException {
        if (!writable) { throw new IOException("El almacén no fue validado o está bloqueado; repare los datos antes de reiniciar."); }
        JSONArray array = new JSONArray(); Set<UUID> ids = new HashSet<>(); Set<Long> sequences = new HashSet<>();
        for (Leaderboard.Entry entry : entries.stream().sorted(Comparator.comparingLong(Leaderboard.Entry::sequence)).toList()) {
            validate(entry);
            if (!ids.add(entry.gameId()) || !sequences.add(entry.sequence())) { throw new IOException("Registro duplicado al guardar."); }
            array.put(new JSONObject().put("gameId", entry.gameId().toString()).put("playerName", entry.playerName())
                    .put("score", entry.score()).put("correctGuesses", entry.correctGuesses())
                    .put("result", entry.victory() ? "victory" : "defeat").put("sequence", entry.sequence())
                    .put("completedAt", entry.completedAt().toString()));
        }
        byte[] bytes = new JSONObject().put("version", VERSION).put("entries", array).toString(2).getBytes(StandardCharsets.UTF_8);
        Path temporary = Files.createTempFile(file.getParent(), "leaderboard-", ".tmp");
        try {
            writeTemporary(temporary, bytes);
            try { replaceAtomically(temporary); }
            catch (AtomicMoveNotSupportedException ex) { replaceWithBackup(temporary); }
        } finally { Files.deleteIfExists(temporary); }
    }

    protected void writeTemporary(Path temporary, byte[] bytes) throws IOException {
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) { channel.write(buffer); }
            channel.force(true); // El temporal se completa antes de reemplazar el archivo válido.
        }
    }

    protected void replaceAtomically(Path temporary) throws IOException {
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private Path backupFile() { return file.resolveSibling(file.getFileName() + ".backup.bak"); }

    private void replaceWithBackup(Path temporary) throws IOException {
        Path backup = backupFile(); boolean hadOriginal = Files.exists(file);
        // Sin atomicidad se conserva el último archivo completo para una recuperación explícita.
        if (hadOriginal) { Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING); }
        try { replaceNonAtomically(temporary); }
        catch (IOException ex) {
            if (hadOriginal) {
                try { Files.copy(backup, file, StandardCopyOption.REPLACE_EXISTING); }
                catch (IOException restore) { ex.addSuppressed(restore); }
            }
            throw ex;
        }
        System.err.println("Clasificación guardada sin reemplazo atómico; respaldo anterior: "
                + (hadOriginal ? backup : "no existía un archivo previo"));
    }

    protected void replaceNonAtomically(Path temporary) throws IOException {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String string(JSONObject object, String field) throws IOException {
        if (!(object.get(field) instanceof String text)) { throw new IOException("El campo " + field + " debe ser texto."); }
        return text;
    }
    private static long integer(JSONObject object, String field) throws IOException {
        Object value = object.get(field);
        if (!(value instanceof Integer) && !(value instanceof Long)) { throw new IOException("El campo " + field + " debe ser entero."); }
        return ((Number) value).longValue();
    }
    private static void validate(Leaderboard.Entry entry) throws IOException {
        String name = entry.playerName(); int correct = entry.correctGuesses(); int score = entry.score();
        if (entry.gameId() == null || entry.completedAt() == null || entry.sequence() < 0 || entry.sequence() == Long.MAX_VALUE
                || name == null || AnswerNormalizer.normalize(name).isEmpty() || name.codePointCount(0, name.length()) > 40
                || name.codePoints().anyMatch(Character::isISOControl)
                || correct < 0 || correct > 3 || entry.victory() != (correct == 3)
                || score < 25 * correct || score > 100 * correct || score % 25 != 0) {
            throw new IOException("Nombre, puntuación, aciertos, resultado, fecha o secuencia incompatibles con las reglas.");
        }
    }
}
