package ec.edu.uide.moviechallenge.common.game;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.protocol.*;

/** El monitor serializa comandos, vencimiento y envío de todas las respuestas de una sesión. */
public final class GameSession implements AutoCloseable {
    public static final Duration GAME_DURATION = Duration.ofSeconds(60);
    @FunctionalInterface public interface MessageSink { void send(Message message) throws IOException, ProtocolException; }
    private final GameResources resources;
    private final Leaderboard leaderboard;
    private final ScheduledExecutorService scheduler;
    private final MessageSink sink;
    private final Runnable communicationFailure;
    private final LongSupplier clock;
    private final long duration;
    private final Random random;
    private SessionState state = SessionState.CONNECTED;
    private String playerName;
    private List<MovieCharacter> order = List.of();
    private final Set<String> solved = new HashSet<>();
    private final Set<String> presented = new HashSet<>();
    private final Map<String, Integer> attempts = new HashMap<>();
    private final Map<String, Integer> clues = new HashMap<>();
    private MovieCharacter current;
    private int score;
    private long startedAt;
    private long deadline;
    private UUID gameId;
    private Boolean victory;
    private ScheduledFuture<?> timer;

    public GameSession(GameResources resources, Leaderboard leaderboard, ScheduledExecutorService scheduler,
                       MessageSink sink, Runnable communicationFailure) {
        this(resources, leaderboard, scheduler, sink, communicationFailure, System::nanoTime, GAME_DURATION, new Random());
    }

    // Duración, reloj y aleatoriedad se inyectan exclusivamente para pruebas internas.
    public GameSession(GameResources resources, Leaderboard leaderboard, ScheduledExecutorService scheduler,
                       MessageSink sink, Runnable communicationFailure, LongSupplier clock, Duration duration, Random random) {
        if (duration.isZero() || duration.isNegative() || duration.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("Duración inválida.");
        }
        this.resources = resources; this.leaderboard = leaderboard; this.scheduler = scheduler;
        this.sink = sink; this.communicationFailure = communicationFailure;
        this.clock = clock; this.duration = duration.toNanos(); this.random = random;
    }

    public synchronized SessionState state() { return state; }

    public synchronized void handle(Message request) throws IOException, ProtocolException {
        try {
            if (state == SessionState.CLOSED) { throw error(ErrorCode.INVALID_STATE, "La sesión está cerrada."); }
            // Una solicitud tardía nunca puede ganar, aunque el temporizador aún no adquiriera el monitor.
            if (state == SessionState.PLAYING && expired()) { finish(false, null); }
            switch (request.type()) {
                case HELLO -> {
                    require(SessionState.CONNECTED);
                    playerName = text(request.payload(), "playerName", 40);
                    state = SessionState.READY;
                    reply(request, MessageType.WELCOME, new JSONObject().put("message", "Bienvenido, " + playerName)
                            .put("playerName", playerName).put("durationSeconds", 60).put("leaderboard", leaderboard.toJson()));
                }
                case START -> { require(SessionState.READY); start(request); }
                case RESTART -> { require(SessionState.FINISHED); start(request); }
                case GUESS -> { require(SessionState.PLAYING); guess(request); }
                case MORE -> {
                    require(SessionState.PLAYING);
                    int clue = clues.getOrDefault(current.id(), 0);
                    if (clue == 3) { throw error(ErrorCode.NO_MORE_HINTS, "Ya se mostraron las cuatro pistas."); }
                    clues.put(current.id(), clue + 1); challenge(request);
                }
                case NEXT -> { require(SessionState.PLAYING); selectNext(); challenge(request); }
                case IMAGE_REQUEST -> {
                    require(SessionState.PLAYING);
                    reply(request, MessageType.IMAGE_RESPONSE, imagePayload(resources.image(current.image())));
                }
                case LEADERBOARD -> {
                    if (state == SessionState.CONNECTED) { throw error(ErrorCode.INVALID_STATE, "Primero envíe hello."); }
                    reply(request, MessageType.LEADERBOARD_RESULT, new JSONObject().put("entries", leaderboard.toJson()));
                }
                case QUIT -> {
                    close(); reply(request, MessageType.BYE, new JSONObject().put("message", "Hasta pronto."));
                }
                default -> throw error(ErrorCode.UNKNOWN_COMMAND, "El servidor esperaba una solicitud del cliente.");
            }
        } catch (ProtocolException ex) {
            sink.send(Protocol.error(request.requestId(), ex.code(), ex.getMessage()));
        }
    }

    private void start(Message request) throws IOException, ProtocolException {
        cancelTimer();
        solved.clear(); presented.clear(); attempts.clear(); clues.clear(); score = 0; victory = null;
        order = new ArrayList<>(resources.catalog().characters()); Collections.shuffle(order, random);
        current = null; gameId = UUID.randomUUID();
        startedAt = clock.getAsLong(); deadline = startedAt + duration;
        state = SessionState.PLAYING;
        schedule(gameId, duration);
        selectNext();
        reply(request, MessageType.LEADERBOARD_RESULT, new JSONObject().put("entries", leaderboard.toJson()));
        challenge(request);
    }

    private void schedule(UUID expectedGame, long delay) {
        timer = scheduler.schedule(() -> {
            synchronized (this) {
                if (state != SessionState.PLAYING || !expectedGame.equals(gameId)) { return; }
                if (!expired()) { schedule(expectedGame, deadline - clock.getAsLong()); return; }
                try { finish(false, null); }
                catch (IOException | ProtocolException ex) {
                    System.err.println("No se pudo enviar el resultado; se cierra la conexión.");
                    close(); communicationFailure.run();
                }
            }
        }, Math.max(0, delay), TimeUnit.NANOSECONDS);
    }

    private void guess(Message request) throws IOException, ProtocolException {
        String answer = text(request.payload(), "characterName", 100);
        boolean correct = resources.catalog().findByAnswer(answer)
                .map(character -> character.id().equals(current.id())).orElse(false);
        // Se vuelve a comprobar antes de modificar puntos, usando el reloj monotónico.
        if (expired()) { finish(false, null); throw error(ErrorCode.INVALID_STATE, "El tiempo de juego terminó."); }
        int points = 0;
        if (correct) {
            if (solved.add(current.id())) {
                int wrong = attempts.getOrDefault(current.id(), 0);
                points = wrong >= 3 ? 25 : 100 - 25 * wrong;
                score += points;
            }
        } else {
            attempts.compute(current.id(), (id, count) -> count == null ? 1 : Math.min(1_000_000, count + 1));
        }
        reply(request, MessageType.GUESS_RESULT, progress().put("correct", correct)
                .put("message", correct ? "Respuesta correcta." : "Respuesta incorrecta. Inténtalo de nuevo.")
                .put("pointsEarned", points));
        if (correct) {
            if (solved.size() == 3) { finish(true, request); }
            else { selectNext(); challenge(request); }
        }
    }

    private void selectNext() throws ProtocolException {
        for (MovieCharacter character : order) {
            if (!solved.contains(character.id()) && !presented.contains(character.id())) {
                current = character; presented.add(character.id()); return;
            }
        }
        int previous = order.indexOf(current);
        for (int offset = 1; offset < order.size(); offset++) {
            MovieCharacter character = order.get((previous + offset) % order.size());
            if (!solved.contains(character.id())) { current = character; return; }
        }
        throw error(ErrorCode.INVALID_STATE, "No existe otro personaje sin resolver.");
    }

    private void challenge(Message request) throws IOException, ProtocolException {
        if (state != SessionState.PLAYING) { return; }
        int clue = clues.getOrDefault(current.id(), 0);
        reply(request, MessageType.CHALLENGE, progress().put("clue", publicClue(current.clues().get(clue)))
                .put("clueNumber", clue + 1).put("totalClues", 4)
                .put("imageBase64", resources.image(current.image())).put("imageMimeType", "image/jpeg"));
    }

    private String publicClue(String clue) {
        // El catálogo aprobado contiene un alias literal en una pista; no se publica la respuesta.
        for (MovieCharacter character : resources.catalog().characters()) {
            List<String> secrets = new ArrayList<>(character.aliases());
            secrets.add(character.name());
            for (String secret : secrets) {
                clue = clue.replaceAll("(?iu)" + java.util.regex.Pattern.quote(secret), "[identidad oculta]");
            }
        }
        return clue;
    }

    private void finish(boolean won, Message request) throws IOException, ProtocolException {
        if (state != SessionState.PLAYING) { return; }
        state = SessionState.FINISHED; victory = won; cancelTimer();
        leaderboard.record(gameId, playerName, score, solved.size(), won);
        JSONObject payload = progress().put("result", victory ? "victory" : "defeat")
                .put("message", won ? "¡Ganaste! Adivinaste tres personajes." : "El tiempo terminó. Inténtalo nuevamente.")
                .put("playAgain", true).put("invitation", "¿Quieres jugar de nuevo? Envía restart.")
                .put("imageMimeType", "image/jpeg")
                .put("imageBase64", resources.image(won ? "victory.jpg" : "defeat.jpg"))
                .put("leaderboard", leaderboard.toJson());
        sink.send(request == null ? Protocol.event(MessageType.GAME_RESULT, payload)
                : Protocol.response(request, MessageType.GAME_RESULT, payload));
    }

    private JSONObject progress() {
        return new JSONObject().put("score", score).put("correctGuesses", solved.size())
                .put("remainingSeconds", remainingSeconds());
    }

    private JSONObject imagePayload(String image) {
        return new JSONObject().put("imageBase64", image).put("imageMimeType", "image/jpeg");
    }

    private int remainingSeconds() {
        long left = Math.max(0, deadline - clock.getAsLong());
        return (int) ((left + 999_999_999L) / 1_000_000_000L);
    }
    private boolean expired() { return clock.getAsLong() - deadline >= 0; }
    private void require(SessionState expected) throws ProtocolException {
        if (state != expected) { throw error(ErrorCode.INVALID_STATE, "Comando no permitido en el estado " + state + "."); }
    }
    private void reply(Message request, MessageType type, JSONObject payload) throws IOException, ProtocolException {
        sink.send(Protocol.response(request, type, payload));
    }
    private static String text(JSONObject payload, String field, int maximum) throws ProtocolException {
        String value = Protocol.required(payload, field, String.class);
        if (value.codePointCount(0, value.length()) > maximum
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) && !Character.isWhitespace(c))) {
            throw error(ErrorCode.INVALID_FIELD, "El campo " + field + " es demasiado largo o contiene controles.");
        }
        value = value.replaceAll("(?U)\\s+", " ").strip();
        if (AnswerNormalizer.normalize(value).isEmpty()) { throw error(ErrorCode.INVALID_FIELD, "El campo " + field + " está vacío."); }
        return value;
    }
    private static ProtocolException error(ErrorCode code, String text) { return new ProtocolException(code, text); }
    private void cancelTimer() { if (timer != null) { timer.cancel(false); timer = null; } }
    @Override public synchronized void close() { cancelTimer(); state = SessionState.CLOSED; }
}
