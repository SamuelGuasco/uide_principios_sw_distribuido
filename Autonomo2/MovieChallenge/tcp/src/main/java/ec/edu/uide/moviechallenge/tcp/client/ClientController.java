package ec.edu.uide.moviechallenge.tcp.client;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.tcp.client.ClientViewState.*;

/** Se invoca desde el hilo de presentación; callbacks de red entran por dispatcher. */
public final class ClientController {
    private final String host;
    private final int port;
    private final Executor dispatcher;
    private final Consumer<ClientViewState> view;
    private final Countdown countdown;
    private TcpConnection connection;
    private Screen screen = Screen.WELCOME;
    private String name = "", clue = "", feedback = "Conéctate para comenzar.", result = "";
    private boolean connected, busy, error, awaitingNewGame;
    private int remaining, score, correct, clueNumber;
    private java.awt.image.BufferedImage image;
    private List<LeaderboardRow> leaderboard = List.of();
    private MessageType lastCommand;
    private long generation;

    public ClientController(String host, int port, Executor dispatcher, Consumer<ClientViewState> view) {
        this(host, port, dispatcher, view, new Countdown());
    }
    public ClientController(String host, int port, Executor dispatcher, Consumer<ClientViewState> view, Countdown countdown) {
        this.host = host; this.port = port; this.dispatcher = dispatcher; this.view = view; this.countdown = countdown;
    }
    public ClientViewState snapshot() {
        return new ClientViewState(screen, name, connected, busy, remaining, score, correct, clue, clueNumber,
                image, feedback, error, result, leaderboard);
    }
    private void render() { view.accept(snapshot()); }
    private void problem(String message) { feedback = message; error = true; render(); }

    public void connect(String playerName) {
        if (busy || connected) { return; }
        String valid = validateText(playerName, 40, "nombre");
        if (valid == null) { return; }
        name = valid; busy = true; error = false; feedback = "Conectando con el servidor…";
        long attemptId = ++generation;
        connection = new TcpConnection(host, port, new TcpConnection.Listener() {
            @Override public void onEvent(ServerEvent event) { dispatcher.execute(() -> { if (generation == attemptId) { accept(event); } }); }
            @Override public void onDisconnected(String message) { dispatcher.execute(() -> { if (generation == attemptId) { disconnected(message); } }); }
        });
        TcpConnection attempt = connection;
        attempt.connect().whenComplete((ignored, failure) -> dispatcher.execute(() -> {
            if (connection != attempt || screen == Screen.CLOSING) { return; }
            if (failure != null) { busy = false; return; }
            connected = true; busy = false;
            send(MessageType.HELLO, new JSONObject().put("playerName", name));
        }));
        render();
    }

    public void startGame() { if (screen == Screen.READY && !busy && connected) { awaitingNewGame = true; send(MessageType.START, new JSONObject()); } }
    public void restart() { if (screen == Screen.RESULTS && !busy && connected) { countdown.stop(); awaitingNewGame = true; send(MessageType.RESTART, new JSONObject()); } }
    public void guess(String answer) {
        if (!snapshot().canPlay()) { return; }
        String valid = validateText(answer, 100, "respuesta");
        if (valid != null) { send(MessageType.GUESS, new JSONObject().put("characterName", valid)); }
    }
    public void more() { if (snapshot().canPlay()) { send(MessageType.MORE, new JSONObject()); } }
    public void next() { if (snapshot().canPlay()) { send(MessageType.NEXT, new JSONObject()); } }

    private void send(MessageType type, JSONObject payload) {
        busy = true; error = false; lastCommand = type;
        if (type != MessageType.GUESS) { feedback = "Esperando al servidor…"; }
        TcpConnection active = connection;
        active.send(type, payload).whenComplete((ignored, failure) -> dispatcher.execute(() -> {
            if (active != connection || screen == Screen.CLOSING) { return; }
            busy = false;
            if (failure != null && connected) { disconnected("No se pudo completar la solicitud. Vuelva a conectarse."); }
            else { render(); }
        }));
        render();
    }

    private void accept(ServerEvent event) {
        if (screen == Screen.CLOSING) { return; }
        JSONObject p = event.message().payload();
        switch (event.message().type()) {
            case WELCOME -> {
                name = p.getString("playerName"); screen = Screen.READY; feedback = "Todo listo. La partida comienza cuando tú decidas.";
                leaderboard = rows(p.getJSONArray("leaderboard")); error = false;
            }
            case LEADERBOARD_RESULT -> leaderboard = rows(p.getJSONArray("entries"));
            case CHALLENGE -> {
                if (screen == Screen.RESULTS && !awaitingNewGame) { return; }
                if (awaitingNewGame) { feedback = "¡Acción! ¿Quién es este personaje?"; result = ""; }
                else if (lastCommand == MessageType.MORE) { feedback = "Una pista más para acercarte a la respuesta."; }
                else if (lastCommand == MessageType.NEXT) { feedback = "Nuevo personaje. Los anteriores conservan tu progreso."; }
                awaitingNewGame = false; screen = Screen.PLAYING; progress(p); image = event.image();
                clue = p.getString("clue"); clueNumber = p.getInt("clueNumber"); error = false;
            }
            case GUESS_RESULT -> {
                if (screen != Screen.PLAYING) { return; }
                progress(p); feedback = p.getString("message"); error = !p.getBoolean("correct");
                if (p.getBoolean("correct")) { feedback += " +" + p.getInt("pointsEarned") + " puntos."; }
            }
            case GAME_RESULT -> {
                if (screen == Screen.RESULTS && !awaitingNewGame) { return; }
                countdown.stop(); screen = Screen.RESULTS; awaitingNewGame = false;
                remaining = p.getInt("remainingSeconds"); score = p.getInt("score"); correct = p.getInt("correctGuesses");
                result = p.getString("result"); image = event.image(); feedback = p.getString("message"); error = false;
                leaderboard = rows(p.getJSONArray("leaderboard"));
            }
            case ERROR -> {
                if (screen == Screen.RESULTS && !awaitingNewGame) { return; }
                awaitingNewGame = false; feedback = p.getString("message"); error = true;
                if (lastCommand == MessageType.HELLO) {
                    connected = false; connection.closeAsync(); screen = Screen.WELCOME;
                }
            }
            case IMAGE_RESPONSE -> { if (screen == Screen.PLAYING) { image = event.image(); } }
            case BYE -> { connected = false; countdown.stop(); }
            default -> { disconnected("El servidor envió una respuesta no compatible."); return; }
        }
        render();
    }

    private void progress(JSONObject p) {
        score = p.getInt("score"); correct = p.getInt("correctGuesses"); remaining = p.getInt("remainingSeconds");
        countdown.synchronize(remaining);
    }
    public void tick() {
        if (screen != Screen.PLAYING) { return; }
        int next = countdown.remaining();
        if (remaining != next) {
            remaining = next;
            if (next == 0) { feedback = "Tiempo agotado. Esperando el resultado del servidor…"; error = false; }
            render();
        }
    }
    private void disconnected(String message) {
        if (screen == Screen.CLOSING) { return; }
        countdown.stop(); connected = false; busy = false; awaitingNewGame = false;
        screen = Screen.WELCOME; image = null; remaining = 0; result = "";
        problem(message);
    }
    public void exit(Runnable afterClose) {
        if (screen == Screen.CLOSING) { return; }
        screen = Screen.CLOSING; countdown.stop(); busy = true; feedback = "Cerrando la conexión…"; render();
        TcpConnection active = connection;
        if (active == null) { afterClose.run(); return; }
        // Se espera asincrónicamente la respuesta pendiente antes de enviar quit.
        active.quitAndClose()
                .whenComplete((ignored, failure) -> dispatcher.execute(afterClose));
    }

    private String validateText(String value, int maximum, String field) {
        if (value == null || value.replaceAll("(?U)\\s+", " ").strip().isEmpty()) { problem("Escribe tu " + field + "."); return null; }
        if (value.codePointCount(0, value.length()) > maximum
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) && !Character.isWhitespace(c))) {
            problem("Tu " + field + " debe tener hasta " + maximum + " caracteres y no contener controles."); return null;
        }
        return value.replaceAll("(?U)\\s+", " ").strip();
    }
    private List<LeaderboardRow> rows(JSONArray array) {
        List<LeaderboardRow> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.getJSONObject(i);
            result.add(new LeaderboardRow(entry.getString("playerName"), entry.getInt("score"),
                    entry.getInt("correctGuesses"), entry.getString("result")));
        }
        return List.copyOf(result);
    }
}
