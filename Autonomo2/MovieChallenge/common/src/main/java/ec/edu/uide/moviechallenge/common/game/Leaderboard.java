package ec.edu.uide.moviechallenge.common.game;

import java.util.*;
import java.io.IOException;
import java.time.*;
import java.util.concurrent.*;
import org.json.*;
import ec.edu.uide.moviechallenge.common.catalog.AnswerNormalizer;

/** Clasificación sincronizada con escritura opcional, serializada y fuera de las sesiones. */
public final class Leaderboard implements AutoCloseable {
    public record Entry(UUID gameId, String playerName, int score, int correctGuesses,
                        boolean victory, long sequence, Instant completedAt) {
        public Entry(UUID gameId, String playerName, int score, int correctGuesses, boolean victory, long sequence) {
            this(gameId, playerName, score, correctGuesses, victory, sequence, Instant.now());
        }
    }
    private final Map<UUID, Entry> completed = new HashMap<>();
    private long sequence;
    private final LeaderboardStore store;
    private final ExecutorService writer;
    private long revision, persistedRevision;
    private boolean scheduled, closed;
    private IOException lastFailure;

    /** Las pruebas anteriores conservan su modalidad exclusivamente en memoria. */
    public Leaderboard() { store = null; writer = null; }

    public Leaderboard(LeaderboardStore store) {
        this.store = Objects.requireNonNull(store);
        writer = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "clasificacion-escritura"); thread.setDaemon(true); return thread;
        });
        try {
            for (Entry entry : store.load()) {
                completed.put(entry.gameId(), entry); sequence = Math.max(sequence, entry.sequence() + 1);
            }
        } catch (IOException ex) {
            lastFailure = ex;
            System.err.println("AVISO: " + ex.getMessage() + " El servidor continúa con clasificación en memoria.");
        }
    }

    public synchronized void record(UUID gameId, String playerName, int score, int correctGuesses, boolean victory) {
        if (closed) { throw new IllegalStateException("Clasificación cerrada."); }
        if (completed.containsKey(gameId)) { return; }
        completed.put(gameId, new Entry(gameId, playerName, score, correctGuesses, victory, sequence++, Instant.now()));
        revision++;
        if (store != null && !scheduled) { scheduleSave(); }
    }

    private void scheduleSave() { scheduled = true; writer.execute(this::savePending); }

    private void savePending() {
        while (true) {
            List<Entry> snapshot; long target;
            synchronized (this) { snapshot = List.copyOf(completed.values()); target = revision; }
            try { store.save(snapshot); }
            catch (IOException ex) {
                synchronized (this) { lastFailure = ex; scheduled = false; notifyAll(); }
                System.err.println("ERROR al guardar clasificación: " + ex.getMessage()
                        + ". Los resultados siguen en memoria; no se confirmó el guardado.");
                return;
            }
            synchronized (this) {
                persistedRevision = target; lastFailure = null;
                if (target == revision) { scheduled = false; notifyAll(); return; }
            }
        }
    }

    /** Espera acotada para apagado y pruebas; no se llama desde una sesión de juego. */
    public synchronized void flush(Duration timeout) throws IOException {
        if (store == null) { return; }
        if (closed) { throw new IOException("Clasificación cerrada."); }
        if (revision > persistedRevision && !scheduled) { scheduleSave(); }
        long deadline = System.nanoTime() + timeout.toNanos();
        while (scheduled) {
            long left = deadline - System.nanoTime();
            if (left <= 0) { throw new IOException("Se agotó el plazo de guardado de la clasificación."); }
            try { TimeUnit.NANOSECONDS.timedWait(this, left); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IOException("Guardado interrumpido.", ex); }
        }
        if (lastFailure != null) { throw new IOException("La clasificación no se guardó: " + lastFailure.getMessage(), lastFailure); }
    }

    public synchronized boolean hasUnsavedResults() { return store != null && revision > persistedRevision; }

    @Override public void close() {
        synchronized (this) { if (closed) { return; } }
        if (store != null) {
            try { flush(Duration.ofSeconds(10)); }
            catch (IOException ex) { System.err.println("ERROR al cerrar clasificación: " + ex.getMessage()); }
        }
        synchronized (this) { closed = true; }
        if (writer != null) {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(2, TimeUnit.SECONDS)) { writer.shutdownNow(); }
            } catch (InterruptedException ex) { writer.shutdownNow(); Thread.currentThread().interrupt(); }
        }
    }

    public synchronized List<Entry> top() {
        return completed.values().stream().sorted(Comparator.comparingInt(Entry::score).reversed()
                .thenComparing(Comparator.comparingInt(Entry::correctGuesses).reversed())
                .thenComparing(entry -> !entry.victory())
                .thenComparing(entry -> AnswerNormalizer.normalize(entry.playerName()))
                .thenComparingLong(Entry::sequence)).limit(10).toList();
    }

    public synchronized int size() { return completed.size(); }

    public synchronized JSONArray toJson() {
        JSONArray array = new JSONArray();
        for (Entry entry : top()) {
            array.put(new JSONObject().put("playerName", entry.playerName()).put("score", entry.score())
                    .put("correctGuesses", entry.correctGuesses()).put("result", entry.victory() ? "victory" : "defeat"));
        }
        return array;
    }
}
