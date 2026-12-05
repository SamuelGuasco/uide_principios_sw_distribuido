package ec.edu.uide.moviechallenge.tcp;

import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.game.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.tcp.client.*;
import static org.junit.jupiter.api.Assertions.*;

class TcpConnectionTest {
    static GameResources resources;
    TcpGameServer server;
    @BeforeAll static void resources() throws Exception { resources = new GameResources(CharacterCatalog.load(Path.of(".."))); }
    @AfterEach void cleanup() { if (server != null) { server.close(); } }
    private void start(Duration duration) throws Exception {
        server = new TcpGameServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), resources, duration); server.start();
    }
    private Probe connect() throws Exception { return new Probe(server.port()); }

    static final class Probe implements TcpConnection.Listener, AutoCloseable {
        final BlockingQueue<ServerEvent> events = new LinkedBlockingQueue<>();
        final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        final TcpConnection connection;
        Probe(int port) throws Exception {
            connection = new TcpConnection("localhost", port, this); connection.connect().get(3, TimeUnit.SECONDS);
        }
        @Override public void onEvent(ServerEvent event) { events.add(event); }
        @Override public void onDisconnected(String message) { errors.add(message); }
        void send(MessageType type, JSONObject payload) throws Exception { connection.send(type, payload).get(3, TimeUnit.SECONDS); }
        void send(MessageType type) throws Exception { send(type, new JSONObject()); }
        ServerEvent read(MessageType type) throws Exception {
            ServerEvent event = events.poll(3, TimeUnit.SECONDS); assertNotNull(event); assertEquals(type, event.message().type()); return event;
        }
        void hello() throws Exception { send(MessageType.HELLO, new JSONObject().put("playerName", "José 🎬")); read(MessageType.WELCOME); }
        ServerEvent start() throws Exception { send(MessageType.START); read(MessageType.LEADERBOARD_RESULT); return read(MessageType.CHALLENGE); }
        MovieCharacter character(ServerEvent challenge) {
            return resources.catalog().characters().stream().filter(c -> resources.image(c.image())
                    .equals(challenge.message().payload().getString("imageBase64"))).findFirst().orElseThrow();
        }
        ServerEvent solve(ServerEvent challenge, boolean last) throws Exception {
            send(MessageType.GUESS, new JSONObject().put("characterName", character(challenge).aliases().getLast()));
            ServerEvent guess = read(MessageType.GUESS_RESULT); assertTrue(guess.message().payload().getBoolean("correct"));
            ServerEvent next = read(last ? MessageType.GAME_RESULT : MessageType.CHALLENGE);
            assertEquals(guess.message().requestId(), next.message().requestId()); return next;
        }
        @Override public void close() { connection.close(); }
    }

    @Test void helloStartCorrelationImagesAndLeaderboard() throws Exception {
        start(Duration.ofSeconds(10));
        try (Probe probe = connect()) {
            assertTrue(probe.connection.isConnected()); probe.hello();
            probe.send(MessageType.START);
            ServerEvent board = probe.read(MessageType.LEADERBOARD_RESULT), challenge = probe.read(MessageType.CHALLENGE);
            assertEquals(board.message().requestId(), challenge.message().requestId());
            assertTrue(board.message().payload().getJSONArray("entries").isEmpty());
            assertNotNull(challenge.image()); assertEquals(400, challenge.image().getWidth());
            probe.send(MessageType.QUIT); probe.read(MessageType.BYE);
        }
    }

    @Test void incorrectCorrectMoreNextAndExhaustedClues() throws Exception {
        start(Duration.ofSeconds(10));
        try (Probe probe = connect()) {
            probe.hello(); ServerEvent challenge = probe.start();
            probe.send(MessageType.GUESS, new JSONObject().put("characterName", "No existe"));
            assertFalse(probe.read(MessageType.GUESS_RESULT).message().payload().getBoolean("correct"));
            for (int clue = 2; clue <= 4; clue++) {
                probe.send(MessageType.MORE); ServerEvent hint = probe.read(MessageType.CHALLENGE);
                assertEquals(clue, hint.message().payload().getInt("clueNumber"));
                assertEquals(probe.character(challenge), probe.character(hint));
            }
            probe.send(MessageType.MORE); assertEquals("NO_MORE_HINTS", probe.read(MessageType.ERROR).message().payload().getString("code"));
            probe.send(MessageType.NEXT); ServerEvent next = probe.read(MessageType.CHALLENGE);
            assertNotEquals(probe.character(challenge), probe.character(next)); probe.solve(next, false);
        }
    }

    @Test void victoryRestartSameConnectionAndQuitCleanup() throws Exception {
        start(Duration.ofSeconds(10));
        try (Probe probe = connect()) {
            probe.hello(); ServerEvent challenge = probe.start();
            challenge = probe.solve(challenge, false); challenge = probe.solve(challenge, false);
            ServerEvent result = probe.solve(challenge, true);
            assertEquals("victory", result.message().payload().getString("result"));
            assertEquals(300, result.message().payload().getInt("score"));
            assertEquals(1, result.message().payload().getJSONArray("leaderboard").length());
            assertEquals(resources.image("victory.jpg"), result.message().payload().getString("imageBase64"));
            assertNotNull(result.image()); probe.send(MessageType.RESTART);
            probe.read(MessageType.LEADERBOARD_RESULT); assertEquals(0, probe.read(MessageType.CHALLENGE).message().payload().getInt("score"));
            probe.connection.quitAndClose().get(3, TimeUnit.SECONDS); probe.read(MessageType.BYE);
            assertFalse(probe.connection.isConnected()); assertTrue(probe.errors.isEmpty());
        }
    }

    @Test void asynchronousDefeatWithoutRequest() throws Exception {
        start(Duration.ofMillis(400));
        try (Probe probe = connect()) {
            probe.hello(); ServerEvent initial = probe.start();
            ServerEvent result = probe.read(MessageType.GAME_RESULT);
            assertNotEquals(initial.message().requestId(), result.message().requestId());
            assertEquals("defeat", result.message().payload().getString("result"));
            assertEquals(resources.image("defeat.jpg"), result.message().payload().getString("imageBase64"));
            assertNull(probe.events.poll(150, TimeUnit.MILLISECONDS));
            probe.send(MessageType.RESTART); probe.read(MessageType.LEADERBOARD_RESULT); probe.read(MessageType.CHALLENGE);
            probe.connection.quitAndClose().get(3, TimeUnit.SECONDS); probe.read(MessageType.BYE);
        }
    }

    @Test void unexpectedServerShutdownIsReportedAndPendingOperationsFail() throws Exception {
        start(Duration.ofSeconds(10));
        try (Probe probe = connect()) {
            probe.hello(); probe.start(); server.close();
            assertNotNull(probe.errors.poll(3, TimeUnit.SECONDS)); assertFalse(probe.connection.isConnected());
            assertThrows(ExecutionException.class, () -> probe.connection.send(MessageType.MORE, new JSONObject()).get(2, TimeUnit.SECONDS));
        }
    }

    @Test void refusedConnectionAndExplicitCleanup() throws Exception {
        int port;
        try (ServerSocket reservation = new ServerSocket(0)) { port = reservation.getLocalPort(); }
        BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        try (TcpConnection connection = new TcpConnection("localhost", port, new TcpConnection.Listener() {
            @Override public void onEvent(ServerEvent event) { fail("No debe recibir datos"); }
            @Override public void onDisconnected(String message) { errors.add(message); }
        })) {
            assertThrows(ExecutionException.class, () -> connection.connect().get(4, TimeUnit.SECONDS));
            assertNotNull(errors.poll(2, TimeUnit.SECONDS)); assertFalse(connection.isConnected());
            connection.close(); assertThrows(ExecutionException.class, () -> connection.connect().get(2, TimeUnit.SECONDS));
        }
    }
}
