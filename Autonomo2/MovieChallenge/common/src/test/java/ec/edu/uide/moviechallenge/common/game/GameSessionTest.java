package ec.edu.uide.moviechallenge.common.game;

import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import static org.junit.jupiter.api.Assertions.*;

class GameSessionTest {
    private static GameResources resources;
    private ManualScheduler scheduler;
    private AtomicLong clock;
    private Leaderboard leaderboard;
    private GameSession session;
    private List<Message> messages;

    @BeforeAll static void resources() throws Exception {
        resources = new GameResources(CharacterCatalog.load(Path.of("..")));
    }
    @BeforeEach void setup() {
        scheduler = new ManualScheduler(); clock = new AtomicLong(); leaderboard = new Leaderboard();
        messages = new ArrayList<>(); session = makeSession(42);
    }
    private GameSession makeSession(long seed) {
        return new GameSession(resources, leaderboard, scheduler, messages::add, () -> fail("Error de envío"),
                clock::get, Duration.ofSeconds(60), new Random(seed));
    }
    @AfterEach void cleanup() { session.close(); scheduler.shutdownNow(); }

    private Message command(MessageType type, JSONObject payload) throws Exception {
        Message request = Protocol.request(type, payload); session.handle(request); return request;
    }
    private void command(MessageType type) throws Exception { command(type, new JSONObject()); }
    private void start() throws Exception {
        command(MessageType.HELLO, new JSONObject().put("playerName", "José")); command(MessageType.START);
    }
    private Message last() { return messages.getLast(); }
    private MovieCharacter current() {
        String image = messages.stream().filter(m -> m.type() == MessageType.CHALLENGE)
                .reduce((a, b) -> b).orElseThrow().payload().getString("imageBase64");
        return resources.catalog().characters().stream().filter(c -> resources.image(c.image()).equals(image)).findFirst().orElseThrow();
    }
    private void solve() throws Exception {
        command(MessageType.GUESS, new JSONObject().put("characterName", current().name()));
    }
    private Message lastGuess() {
        return messages.stream().filter(m -> m.type() == MessageType.GUESS_RESULT).reduce((a, b) -> b).orElseThrow();
    }
    private void assertError(String code) {
        assertEquals(MessageType.ERROR, last().type()); assertEquals(code, last().payload().getString("code"));
    }

    @Test void initializationAndHello() throws Exception {
        assertEquals(SessionState.CONNECTED, session.state());
        Message request = command(MessageType.HELLO, new JSONObject().put("playerName", "  José  Pérez "));
        assertEquals(SessionState.READY, session.state()); assertEquals(request.requestId(), last().requestId());
        assertEquals("José Pérez", last().payload().getString("playerName"));
        assertTrue(last().payload().getJSONArray("leaderboard").isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"", " ", "\u0000", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void invalidPlayerNames(String name) throws Exception {
        command(MessageType.HELLO, new JSONObject().put("playerName", name));
        assertError("INVALID_FIELD"); assertEquals(SessionState.CONNECTED, session.state());
    }

    @Test void missingAndWrongTypes() throws Exception {
        command(MessageType.HELLO); assertError("MISSING_FIELD");
        command(MessageType.HELLO, new JSONObject().put("playerName", 1)); assertError("INVALID_FIELD");
        start(); command(MessageType.GUESS); assertError("MISSING_FIELD");
        command(MessageType.GUESS, new JSONObject().put("characterName", false)); assertError("INVALID_FIELD");
        solve(); assertEquals(100, lastGuess().payload().getInt("pointsEarned"));
    }

    @Test void invalidStatesAndNoOverlappingGames() throws Exception {
        for (MessageType type : List.of(MessageType.START, MessageType.RESTART, MessageType.GUESS,
                MessageType.MORE, MessageType.NEXT, MessageType.LEADERBOARD, MessageType.IMAGE_REQUEST)) {
            command(type); assertError("INVALID_STATE");
        }
        start(); UUID timerGame = sessionTimerId();
        command(MessageType.START); assertError("INVALID_STATE");
        command(MessageType.HELLO, new JSONObject().put("playerName", "Other")); assertError("INVALID_STATE");
        command(MessageType.RESTART); assertError("INVALID_STATE");
        assertEquals(timerGame, sessionTimerId());
        assertEquals(1, scheduler.tasks.size());
    }
    private UUID sessionTimerId() {
        return messages.stream().filter(m -> m.type() == MessageType.CHALLENGE).findFirst().orElseThrow().requestId();
    }

    @Test void fourCluesThenExhaustionWithoutAdvance() throws Exception {
        start(); MovieCharacter initial = current();
        for (int clue = 1; clue < 4; clue++) {
            command(MessageType.MORE); assertEquals(initial.clues().get(clue), last().payload().getString("clue"));
            assertEquals(clue + 1, last().payload().getInt("clueNumber"));
        }
        command(MessageType.MORE); assertError("NO_MORE_HINTS");
        assertEquals(initial, current()); solve(); assertEquals(100, lastGuess().payload().getInt("pointsEarned"));
    }

    @ParameterizedTest @ValueSource(ints = {0, 1, 2, 3, 4, 10})
    void allScoringLevels(int wrong) throws Exception {
        start();
        for (int i = 0; i < wrong; i++) {
            command(MessageType.GUESS, new JSONObject().put("characterName", "Desconocido"));
            assertFalse(last().payload().getBoolean("correct")); assertEquals(0, last().payload().getInt("pointsEarned"));
        }
        solve(); assertEquals(Math.max(25, 100 - 25 * wrong), lastGuess().payload().getInt("pointsEarned"));
    }

    @ParameterizedTest @ValueSource(strings = {"", "  ", "\u0000"})
    void invalidAnswersDoNotConsumeAttempts(String answer) throws Exception {
        start(); command(MessageType.GUESS, new JSONObject().put("characterName", answer)); assertError("INVALID_FIELD");
        solve(); assertEquals(100, lastGuess().payload().getInt("pointsEarned"));
    }

    @Test void tooLongGuessAndServerMessageAreRejected() throws Exception {
        start(); command(MessageType.GUESS, new JSONObject().put("characterName", "x".repeat(101))); assertError("INVALID_FIELD");
        session.handle(Protocol.event(MessageType.WELCOME, new JSONObject())); assertError("UNKNOWN_COMMAND");
        solve(); assertEquals(100, lastGuess().payload().getInt("pointsEarned"));
    }

    @Test void canonicalAliasesAndNormalization() throws Exception {
        start();
        while (!current().id().equals("jack-sparrow")) { command(MessageType.NEXT); }
        command(MessageType.GUESS, new JSONObject().put("characterName", "  CAPITAN\t JACK   SPARROW  "));
        assertTrue(lastGuess().payload().getBoolean("correct"));
    }

    @Test void skippingRevisitsPreserveAttemptsAndCluesAndPrioritizeUnseen() throws Exception {
        start(); MovieCharacter first = current();
        command(MessageType.GUESS, new JSONObject().put("characterName", "Wrong"));
        command(MessageType.GUESS, new JSONObject().put("characterName", "Wrong"));
        command(MessageType.MORE); command(MessageType.MORE);
        Set<String> seen = new HashSet<>(); seen.add(first.id());
        for (int i = 0; i < 5; i++) { command(MessageType.NEXT); assertTrue(seen.add(current().id())); }
        command(MessageType.NEXT); assertEquals(first, current());
        assertEquals(3, last().payload().getInt("clueNumber"));
        assertEquals(0, last().payload().getInt("score"));
        solve(); assertEquals(50, lastGuess().payload().getInt("pointsEarned"));
    }

    @Test void orderIsRandomizedForDifferentSeeds() throws Exception {
        start(); List<String> first = new ArrayList<>();
        for (int i = 0; i < 6; i++) { first.add(current().id()); command(MessageType.NEXT); }
        session.close(); session = makeSession(84); messages.clear(); start();
        List<String> second = new ArrayList<>();
        for (int i = 0; i < 6; i++) { second.add(current().id()); command(MessageType.NEXT); }
        assertNotEquals(first, second); assertEquals(new HashSet<>(first), new HashSet<>(second));
    }

    @Test void victoryAtThreeDistinctAndMaximumScoreAndNoDuplicateResult() throws Exception {
        start(); MovieCharacter first = current(); solve();
        command(MessageType.GUESS, new JSONObject().put("characterName", first.name()));
        assertFalse(lastGuess().payload().getBoolean("correct"));
        solve(); solve();
        assertEquals(SessionState.FINISHED, session.state()); assertEquals(MessageType.GAME_RESULT, last().type());
        assertEquals(275, last().payload().getInt("score")); assertEquals(3, last().payload().getInt("correctGuesses"));
        assertEquals("victory", last().payload().getString("result")); assertEquals(1, leaderboard.size());
        scheduler.tasks.getFirst().action.run(); command(MessageType.GUESS, new JSONObject().put("characterName", first.name()));
        assertError("INVALID_STATE");
        assertEquals(1, messages.stream().filter(m -> m.type() == MessageType.GAME_RESULT).count());
    }

    @Test void perfectGameScoresThreeHundredAndHasCorrectImage() throws Exception {
        start(); solve(); solve(); Message request = command(MessageType.GUESS,
                new JSONObject().put("characterName", current().name()));
        assertEquals(300, last().payload().getInt("score")); assertEquals(request.requestId(), last().requestId());
        assertEquals(resources.image("victory.jpg"), last().payload().getString("imageBase64"));
        assertTrue(last().payload().getBoolean("playAgain"));
        assertEquals(1, last().payload().getJSONArray("leaderboard").length());
        assertTrue(scheduler.tasks.getFirst().isCancelled());
    }

    @Test void timeoutEvenWithoutCommandsAndDeadlineGuessCannotWin() throws Exception {
        start(); solve(); solve(); clock.set(Duration.ofSeconds(60).toNanos());
        Message request = command(MessageType.GUESS, new JSONObject().put("characterName", current().name()));
        assertError("INVALID_STATE"); assertEquals(request.requestId(), last().requestId());
        Message result = messages.stream().filter(m -> m.type() == MessageType.GAME_RESULT).findFirst().orElseThrow();
        assertEquals("defeat", result.payload().getString("result")); assertEquals(200, result.payload().getInt("score"));
        assertEquals(0, result.payload().getInt("remainingSeconds"));
        assertEquals(resources.image("defeat.jpg"), result.payload().getString("imageBase64"));
        scheduler.tasks.getFirst().action.run(); assertEquals(1, leaderboard.size());
    }

    @Test void scheduledExpiryAndRestartIgnoreOldTimer() throws Exception {
        start(); clock.set(Duration.ofSeconds(60).toNanos()); scheduler.tasks.getFirst().action.run();
        assertEquals(SessionState.FINISHED, session.state()); assertEquals(MessageType.GAME_RESULT, last().type());
        command(MessageType.RESTART); assertEquals(SessionState.PLAYING, session.state());
        assertEquals(60, last().payload().getInt("remainingSeconds"));
        assertEquals(0, last().payload().getInt("score")); assertEquals(0, last().payload().getInt("correctGuesses"));
        int before = messages.size(); scheduler.tasks.getFirst().action.run(); assertEquals(before, messages.size());
        assertEquals(1, leaderboard.size()); solve(); assertEquals(100, lastGuess().payload().getInt("pointsEarned"));
    }

    @Test void earlyTimerReschedulesAndRemainingSecondsRoundUp() throws Exception {
        start(); clock.set(1); scheduler.tasks.getFirst().action.run();
        assertEquals(2, scheduler.tasks.size());
        command(MessageType.MORE); assertEquals(60, last().payload().getInt("remainingSeconds"));
        clock.set(Duration.ofSeconds(59).toNanos()); command(MessageType.MORE);
        assertEquals(1, last().payload().getInt("remainingSeconds"));
    }

    @Test void quitCancelsTimerAndDoesNotRecordAbandonedGame() throws Exception {
        start(); command(MessageType.QUIT); assertEquals(SessionState.CLOSED, session.state());
        assertEquals(MessageType.BYE, last().type()); assertTrue(scheduler.tasks.getFirst().isCancelled());
        clock.set(Duration.ofSeconds(100).toNanos()); scheduler.tasks.getFirst().action.run();
        assertEquals(0, leaderboard.size()); assertEquals(MessageType.BYE, last().type());
    }

    @Test void leaderboardSortedLimitedIdempotentAndThreadSafe() throws Exception {
        UUID id = UUID.randomUUID();
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> work = new ArrayList<>();
            for (int i = 0; i < 30; i++) { work.add(pool.submit(() -> leaderboard.record(id, "José", 100, 1, false))); }
            for (Future<?> future : work) { future.get(); }
        }
        assertEquals(1, leaderboard.size());
        leaderboard.record(UUID.randomUUID(), "Zoe", 300, 3, true);
        leaderboard.record(UUID.randomUUID(), "Ana", 300, 3, true);
        for (int i = 0; i < 15; i++) { leaderboard.record(UUID.randomUUID(), "Low", 25, 1, false); }
        assertEquals(10, leaderboard.top().size()); assertEquals("Ana", leaderboard.top().getFirst().playerName());
        assertEquals("Zoe", leaderboard.top().get(1).playerName());
        assertThrows(UnsupportedOperationException.class, () -> leaderboard.top().clear());
    }

    @Test void racingDeadlineAndGuessProduceOneDefeat() throws Exception {
        start(); solve(); solve(); String answer = current().name();
        clock.set(Duration.ofSeconds(60).toNanos());
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> timeout = pool.submit(() -> scheduler.tasks.getFirst().action.run());
            Future<?> guess = pool.submit(() -> {
                try { command(MessageType.GUESS, new JSONObject().put("characterName", answer)); }
                catch (Exception ex) { throw new RuntimeException(ex); }
            });
            timeout.get(2, TimeUnit.SECONDS); guess.get(2, TimeUnit.SECONDS);
        }
        List<Message> results = messages.stream().filter(m -> m.type() == MessageType.GAME_RESULT).toList();
        assertEquals(1, results.size()); assertEquals("defeat", results.getFirst().payload().getString("result"));
        assertEquals(200, results.getFirst().payload().getInt("score")); assertEquals(1, leaderboard.size());
    }

    @Test void noAlternativeCharacterReturnsErrorWithoutCorruptingSession(@org.junit.jupiter.api.io.TempDir Path temporary)
            throws Exception {
        java.nio.file.Files.createDirectories(temporary.resolve("data"));
        java.nio.file.Files.createDirectories(temporary.resolve("img"));
        JSONObject source = new JSONObject(java.nio.file.Files.readString(Path.of("../data/characters.json")));
        org.json.JSONArray three = new org.json.JSONArray();
        for (int i = 0; i < 3; i++) { three.put(source.getJSONArray("characters").getJSONObject(i)); }
        java.nio.file.Files.writeString(temporary.resolve("data/characters.json"), new JSONObject().put("characters", three).toString());
        for (String filename : List.of("darth-vader.jpg", "harry-potter.jpg", "jack-sparrow.jpg", "victory.jpg", "defeat.jpg")) {
            java.nio.file.Files.copy(Path.of("../img").resolve(filename), temporary.resolve("img").resolve(filename));
        }
        session.close();
        GameResources small = new GameResources(CharacterCatalog.load(temporary));
        session = new GameSession(small, leaderboard, scheduler, messages::add, () -> fail("Error de envío"),
                clock::get, Duration.ofSeconds(60), new Random(42));
        start(); solve(); solve(); MovieCharacter remaining = current();
        command(MessageType.NEXT); assertError("INVALID_STATE"); assertEquals(remaining, current());
        solve(); assertEquals(300, last().payload().getInt("score"));
    }

    private static final class ManualScheduler extends ScheduledThreadPoolExecutor {
        final List<Task> tasks = new ArrayList<>();
        ManualScheduler() { super(1); }
        @Override public ScheduledFuture<?> schedule(Runnable action, long delay, TimeUnit unit) {
            Task task = new Task(action); tasks.add(task); return task;
        }
    }
    private static final class Task extends FutureTask<Void> implements ScheduledFuture<Void> {
        final Runnable action;
        Task(Runnable action) { super(action, null); this.action = action; }
        @Override public long getDelay(TimeUnit unit) { return 0; }
        @Override public int compareTo(Delayed other) { return 0; }
    }
}
