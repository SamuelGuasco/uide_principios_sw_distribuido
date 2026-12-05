package ec.edu.uide.moviechallenge.common.game;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class LeaderboardStoreTest {
    @TempDir Path directory;
    private Path file() { return directory.resolve("data/leaderboard.json"); }
    private Leaderboard open() { return new Leaderboard(new LeaderboardStore(file())); }
    private void flush(Leaderboard board) throws IOException { board.flush(Duration.ofSeconds(3)); }
    private Leaderboard.Entry entry(int score, int correct, boolean victory, long sequence) {
        return new Leaderboard.Entry(UUID.randomUUID(), "José Núñez 🎬", score, correct, victory, sequence,
                Instant.parse("2026-11-28T22:00:00Z"));
    }
    private JSONObject document() {
        Leaderboard.Entry entry = entry(300, 3, true, 0);
        return new JSONObject().put("version", "1.0").put("entries", new JSONArray().put(new JSONObject()
                .put("gameId", entry.gameId().toString()).put("playerName", entry.playerName()).put("score", 300)
                .put("correctGuesses", 3).put("result", "victory").put("sequence", 0).put("completedAt", entry.completedAt().toString())));
    }
    private void write(String text) throws IOException {
        Files.createDirectories(file().getParent()); Files.writeString(file(), text, StandardCharsets.UTF_8);
    }
    private void assertNoTemporaryFiles() throws IOException {
        try (var files = Files.list(file().getParent())) { assertTrue(files.noneMatch(path -> path.toString().endsWith(".tmp"))); }
    }
    private void assertProtected(String content) throws Exception {
        write(content); LeaderboardStore store = new LeaderboardStore(file());
        IOException error = assertThrows(IOException.class, store::load);
        assertTrue(error.getMessage().contains("Persistencia bloqueada"));
        assertThrows(IOException.class, () -> store.save(List.of(entry(300, 3, true, 0))));
        assertEquals(content, Files.readString(file(), StandardCharsets.UTF_8));
        try (var paths = Files.list(file().getParent())) {
            List<Path> backups = paths.filter(path -> path.getFileName().toString().contains(".recovery-")).toList();
            assertEquals(1, backups.size()); assertArrayEquals(Files.readAllBytes(file()), Files.readAllBytes(backups.getFirst()));
        }
        assertNoTemporaryFiles();
    }

    @Test void missingFileCreatesDirectoryButNotJsonUntilFirstResult() throws Exception {
        try (Leaderboard board = open()) {
            assertEquals(0, board.size()); assertTrue(board.top().isEmpty()); assertTrue(Files.isDirectory(file().getParent()));
            assertFalse(Files.exists(file())); flush(board); assertFalse(Files.exists(file()));
        }
    }

    @Test void savesAndLoadsVictoryDefeatSamePlayerAndUtf8() throws Exception {
        UUID victory = UUID.randomUUID(), defeat = UUID.randomUUID();
        try (Leaderboard board = open()) {
            board.record(victory, "José Núñez 🎬", 300, 3, true); board.record(defeat, "José Núñez 🎬", 100, 2, false);
            flush(board); assertFalse(board.hasUnsavedResults());
        }
        String text = Files.readString(file(), StandardCharsets.UTF_8); assertTrue(text.contains("José Núñez 🎬"));
        JSONObject json = new JSONObject(text); assertEquals("1.0", json.getString("version")); assertEquals(2, json.getJSONArray("entries").length());
        try (Leaderboard recovered = open()) {
            assertEquals(2, recovered.size()); assertEquals(victory, recovered.top().getFirst().gameId());
            assertEquals(defeat, recovered.top().get(1).gameId());
            assertNotNull(recovered.top().getFirst().completedAt());
        }
        assertNoTemporaryFiles();
    }

    @Test void rankingAndEveryTieBreakSurviveReload() throws Exception {
        List<Leaderboard.Entry> expected;
        try (Leaderboard board = open()) {
            board.record(UUID.randomUUID(), "Zoé", 300, 3, true);
            board.record(UUID.randomUUID(), "Ana", 300, 3, true);
            board.record(UUID.randomUUID(), "ÁNA", 300, 3, true);
            board.record(UUID.randomUUID(), "Beto", 100, 1, false);
            board.record(UUID.randomUUID(), "Celia", 100, 2, false);
            board.record(UUID.randomUUID(), "Diana", 100, 3, true);
            for (int i = 0; i < 12; i++) { board.record(UUID.randomUUID(), "Extra " + i, 0, 0, false); }
            expected = board.top(); flush(board);
            assertEquals("Ana", expected.getFirst().playerName()); assertEquals("ÁNA", expected.get(1).playerName());
            assertEquals("Diana", expected.get(3).playerName()); assertEquals("Celia", expected.get(4).playerName());
        }
        try (Leaderboard recovered = open()) {
            assertEquals(expected, recovered.top()); assertEquals(18, recovered.size()); assertEquals(10, recovered.toJson().length());
            assertEquals(Set.of("playerName", "score", "correctGuesses", "result"), recovered.toJson().getJSONObject(0).keySet());
        }
    }

    @Test void duplicateIdsAreIgnoredBeforeAndAfterRestart() throws Exception {
        UUID id = UUID.randomUUID();
        try (Leaderboard board = open()) {
            board.record(id, "Ana", 300, 3, true); board.record(id, "Changed", 0, 0, false); flush(board); assertEquals(1, board.size());
        }
        try (Leaderboard board = open()) {
            board.record(id, "Changed", 0, 0, false); board.record(UUID.randomUUID(), "Ana", 0, 0, false); flush(board);
            assertEquals(2, board.size()); assertEquals("Ana", board.top().getFirst().playerName());
        }
        assertEquals(2, new LeaderboardStore(file()).load().size());
    }

    @Test void concurrentResultsAreNotLost() throws Exception {
        try (Leaderboard board = open(); ExecutorService clients = Executors.newFixedThreadPool(8)) {
            List<Future<?>> jobs = new ArrayList<>(); UUID duplicate = UUID.randomUUID();
            for (int i = 0; i < 80; i++) {
                jobs.add(clients.submit(() -> { board.record(UUID.randomUUID(), "Jugador", 75, 1, false); board.record(duplicate, "Único", 300, 3, true); }));
            }
            for (Future<?> job : jobs) { job.get(4, TimeUnit.SECONDS); }
            flush(board); assertEquals(81, board.size());
        }
        assertEquals(81, new LeaderboardStore(file()).load().size()); assertNoTemporaryFiles();
    }

    @ParameterizedTest @ValueSource(strings = {"", " ", "{", "[]", "{}", "{'version':'1.0'}", "{\"version\":\"1.0\",\"entries\":[]} trailing"})
    void malformedOrEmptyFilesArePreserved(String content) throws Exception { assertProtected(content); }

    @Test void unsupportedVersionIsNeverOverwritten() throws Exception {
        JSONObject root = document().put("version", "9.0"); assertProtected(root.toString());
    }

    @ParameterizedTest @ValueSource(strings = {"gameId", "playerName", "score", "correctGuesses", "result", "sequence", "completedAt"})
    void missingRequiredRecordFields(String field) throws Exception {
        JSONObject root = document(); root.getJSONArray("entries").getJSONObject(0).remove(field); assertProtected(root.toString());
    }

    @ParameterizedTest @ValueSource(strings = {"gameId", "playerName", "score", "correctGuesses", "result", "sequence", "completedAt"})
    void wrongRecordTypes(String field) throws Exception {
        JSONObject root = document(); root.getJSONArray("entries").getJSONObject(0).put(field, JSONObject.NULL); assertProtected(root.toString());
    }

    @ParameterizedTest @ValueSource(strings = {"uuid", "name", "longName", "control", "scoreNegative", "scoreTooHigh", "fractionalScore", "wrongStep", "count", "result", "date", "sequence", "hugeSequence", "defeatThree", "victoryTwo", "zeroWithScore", "scoreTooLow"})
    void invalidOrInconsistentRecordsAreRejected(String problem) throws Exception {
        JSONObject root = document(); JSONObject entry = root.getJSONArray("entries").getJSONObject(0);
        switch (problem) {
            case "uuid" -> entry.put("gameId", "1-1-1-1-1");
            case "name" -> entry.put("playerName", " \t ");
            case "longName" -> entry.put("playerName", "x".repeat(41));
            case "control" -> entry.put("playerName", "A\u0000B");
            case "scoreNegative" -> entry.put("score", -25);
            case "scoreTooHigh" -> entry.put("score", 325);
            case "fractionalScore" -> entry.put("score", 100.5);
            case "wrongStep" -> entry.put("score", 299);
            case "count" -> entry.put("correctGuesses", 4);
            case "result" -> entry.put("result", "other");
            case "date" -> entry.put("completedAt", "ayer");
            case "sequence" -> entry.put("sequence", -1);
            case "hugeSequence" -> entry.put("sequence", Long.MAX_VALUE);
            case "defeatThree" -> entry.put("result", "defeat");
            case "victoryTwo" -> entry.put("correctGuesses", 2);
            case "zeroWithScore" -> entry.put("result", "defeat").put("correctGuesses", 0).put("score", 25);
            case "scoreTooLow" -> entry.put("score", 50);
            default -> throw new AssertionError();
        }
        assertProtected(root.toString());
    }

    @Test void duplicateIdsOrSequencesInFileRejectWholeDocument() throws Exception {
        JSONObject root = document(); JSONObject duplicate = new JSONObject(root.getJSONArray("entries").getJSONObject(0).toString());
        root.getJSONArray("entries").put(duplicate.put("sequence", 1)); write(root.toString());
        assertThrows(IOException.class, () -> new LeaderboardStore(file()).load());
        duplicate.put("gameId", UUID.randomUUID().toString()).put("sequence", 0); write(root.toString());
        assertThrows(IOException.class, () -> new LeaderboardStore(file()).load());
    }

    @Test void invalidUtf8AndReadFailureDoNotReplaceOriginal() throws Exception {
        Files.createDirectories(file().getParent()); byte[] invalid = {(byte) 0xc3, 0x28}; Files.write(file(), invalid);
        assertThrows(IOException.class, () -> new LeaderboardStore(file()).load()); assertArrayEquals(invalid, Files.readAllBytes(file()));
        Path asDirectory = directory.resolve("directory.json"); Files.createDirectory(asDirectory);
        LeaderboardStore unreadable = new LeaderboardStore(asDirectory);
        assertThrows(IOException.class, unreadable::load); assertThrows(IOException.class, () -> unreadable.save(List.of()));
        assertTrue(Files.isDirectory(asDirectory));
    }

    @Test void temporaryWriteFailureKeepsOldFileAndCleansUp() throws Exception {
        LeaderboardStore good = new LeaderboardStore(file()); good.load(); good.save(List.of(entry(300, 3, true, 0)));
        byte[] original = Files.readAllBytes(file());
        LeaderboardStore broken = new LeaderboardStore(file()) {
            @Override protected void writeTemporary(Path path, byte[] bytes) throws IOException {
                Files.writeString(path, "partial", StandardCharsets.UTF_8); throw new IOException("Fallo de escritura inyectado");
            }
        };
        broken.load(); assertThrows(IOException.class, () -> broken.save(List.of(entry(0, 0, false, 1))));
        assertArrayEquals(original, Files.readAllBytes(file())); assertNoTemporaryFiles();
    }

    @Test void fallbackSavesCompleteJsonAndRetainsPreviousBackup() throws Exception {
        LeaderboardStore store = fallback(false); store.load(); Leaderboard.Entry first = entry(300, 3, true, 0);
        store.save(List.of(first)); store.save(List.of(first, entry(0, 0, false, 1)));
        assertEquals(2, new LeaderboardStore(file()).load().size());
        Path backup = file().resolveSibling("leaderboard.json.backup.bak"); assertEquals(1, new LeaderboardStore(backup).load().size());
        assertNoTemporaryFiles();
    }

    private LeaderboardStore fallback(boolean failMove) {
        return new LeaderboardStore(file()) {
            @Override protected void replaceAtomically(Path path) throws IOException {
                throw new AtomicMoveNotSupportedException(path.toString(), file().toString(), "Prueba del fallback");
            }
            @Override protected void replaceNonAtomically(Path path) throws IOException {
                if (failMove) { throw new IOException("Fallo del reemplazo no atómico"); }
                super.replaceNonAtomically(path);
            }
        };
    }

    @Test void fallbackFailureRestoresOriginalAndLeavesBackup() throws Exception {
        LeaderboardStore good = new LeaderboardStore(file()); good.load(); good.save(List.of(entry(300, 3, true, 0)));
        byte[] original = Files.readAllBytes(file()); LeaderboardStore broken = fallback(true); broken.load();
        assertThrows(IOException.class, () -> broken.save(List.of(entry(0, 0, false, 1))));
        assertArrayEquals(original, Files.readAllBytes(file())); assertNoTemporaryFiles();
    }

    @Test void missingPrimaryWithBackupRequiresExplicitRecovery() throws Exception {
        Files.createDirectories(file().getParent()); Path backup = file().resolveSibling("leaderboard.json.backup.bak");
        Files.writeString(backup, document().toString(), StandardCharsets.UTF_8);
        LeaderboardStore store = new LeaderboardStore(file()); assertThrows(IOException.class, store::load);
        assertThrows(IOException.class, () -> store.save(List.of())); assertFalse(Files.exists(file()));
        Files.copy(backup, file()); assertEquals(1, new LeaderboardStore(file()).load().size()); assertTrue(Files.exists(backup));
    }

    @Test void blockedStorageRetainsNewResultsInMemoryAndManualRecoveryPreservesOriginal() throws Exception {
        write("corrupt");
        try (Leaderboard board = open()) {
            board.record(UUID.randomUUID(), "Ana", 300, 3, true);
            assertThrows(IOException.class, () -> flush(board)); assertTrue(board.hasUnsavedResults());
            assertEquals(1, board.size()); assertEquals("corrupt", Files.readString(file()));
        }
        // Acción administrativa simulada solo sobre una copia temporal de prueba.
        Path preserved = file().resolveSibling("leaderboard.json.manual.bak"); Files.move(file(), preserved);
        try (Leaderboard recovered = open()) {
            recovered.record(UUID.randomUUID(), "Nueva", 0, 0, false); flush(recovered);
        }
        assertEquals("corrupt", Files.readString(preserved)); assertEquals(1, new LeaderboardStore(file()).load().size());
    }

    @Test void slowDiskDoesNotBlockRankingOrOtherCompletions() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        LeaderboardStore slow = new LeaderboardStore(file()) {
            @Override protected void writeTemporary(Path path, byte[] bytes) throws IOException {
                entered.countDown();
                try { if (!release.await(3, TimeUnit.SECONDS)) { throw new IOException("Prueba agotó la espera"); } }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IOException(ex); }
                super.writeTemporary(path, bytes);
            }
        };
        try (Leaderboard board = new Leaderboard(slow)) {
            board.record(UUID.randomUUID(), "Uno", 300, 3, true); assertTrue(entered.await(2, TimeUnit.SECONDS));
            assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
                board.record(UUID.randomUUID(), "Dos", 0, 0, false); assertEquals(2, board.size()); assertEquals(2, board.top().size());
            });
            release.countDown(); flush(board);
        } finally { release.countDown(); }
        assertEquals(2, new LeaderboardStore(file()).load().size());
    }

    @Test void transientFailureCanBeRetriedWithoutLosingResults() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean fail = new java.util.concurrent.atomic.AtomicBoolean(true);
        LeaderboardStore unreliable = new LeaderboardStore(file()) {
            @Override protected void writeTemporary(Path path, byte[] bytes) throws IOException {
                if (fail.get()) { throw new IOException("Disco temporalmente no disponible"); }
                super.writeTemporary(path, bytes);
            }
        };
        try (Leaderboard board = new Leaderboard(unreliable)) {
            board.record(UUID.randomUUID(), "Ana", 300, 3, true); assertThrows(IOException.class, () -> flush(board));
            assertEquals(1, board.size()); assertTrue(board.hasUnsavedResults());
            fail.set(false); flush(board); assertFalse(board.hasUnsavedResults());
        }
        assertEquals(1, new LeaderboardStore(file()).load().size()); assertNoTemporaryFiles();
    }
}
