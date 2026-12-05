package ec.edu.uide.moviechallenge.tcp;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.game.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.tcp.client.*;
import static org.junit.jupiter.api.Assertions.*;

class LeaderboardPersistenceTest {
    @TempDir Path directory;
    private static GameResources resources;
    private Path file() { return directory.resolve("data/leaderboard.json"); }
    @BeforeAll static void resources() throws Exception { resources = new GameResources(CharacterCatalog.load(Path.of(".."))); }
    private TcpGameServer server(Duration duration) throws Exception {
        TcpGameServer server = new TcpGameServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), resources,
                duration, new Leaderboard(new LeaderboardStore(file())));
        server.start(); return server;
    }

    private static final class Peer implements TcpConnection.Listener, AutoCloseable {
        final BlockingQueue<ServerEvent> events = new LinkedBlockingQueue<>();
        final TcpConnection connection;
        Peer(int port) throws Exception {
            connection = new TcpConnection("localhost", port, this); connection.connect().get(3, TimeUnit.SECONDS);
        }
        @Override public void onEvent(ServerEvent event) { events.add(event); }
        @Override public void onDisconnected(String message) { }
        void send(MessageType type, JSONObject payload) throws Exception { connection.send(type, payload).get(3, TimeUnit.SECONDS); }
        void send(MessageType type) throws Exception { send(type, new JSONObject()); }
        Message read(MessageType type) throws Exception {
            ServerEvent event = events.poll(3, TimeUnit.SECONDS); assertNotNull(event); assertEquals(type, event.message().type()); return event.message();
        }
        Message hello(String name) throws Exception {
            send(MessageType.HELLO, new JSONObject().put("playerName", name)); return read(MessageType.WELCOME);
        }
        Message start() throws Exception { send(MessageType.START); read(MessageType.LEADERBOARD_RESULT); return read(MessageType.CHALLENGE); }
        Message win(Message challenge) throws Exception {
            for (int i = 0; i < 3; i++) {
                String image = challenge.payload().getString("imageBase64");
                String answer = resources.catalog().characters().stream().filter(character -> resources.image(character.image()).equals(image))
                        .findFirst().orElseThrow().name();
                send(MessageType.GUESS, new JSONObject().put("characterName", answer));
                assertTrue(read(MessageType.GUESS_RESULT).payload().getBoolean("correct"));
                if (i < 2) { challenge = read(MessageType.CHALLENGE); }
            }
            return read(MessageType.GAME_RESULT);
        }
        @Override public void close() throws Exception { connection.quitAndClose().get(3, TimeUnit.SECONDS); }
    }

    private JSONObject awaitSavedCount(int count) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Files.isRegularFile(file())) {
                JSONObject saved = new JSONObject(Files.readString(file(), StandardCharsets.UTF_8));
                if (saved.getJSONArray("entries").length() == count) { return saved; }
            }
            Thread.sleep(25);
        }
        fail("No se guardaron automáticamente " + count + " resultados."); return null;
    }

    @Test void realTcpRestartRestoresVictoryThenKeepsDefeatAndExcludesAbandonment() throws Exception {
        UUID firstId;
        // A–E: servidor aislado, cliente TCP real, victoria, guardado y cierre ordenado.
        try (TcpGameServer first = server(Duration.ofSeconds(10)); Peer peer = new Peer(first.port())) {
            assertTrue(peer.hello("José Núñez").payload().getJSONArray("leaderboard").isEmpty());
            Message result = peer.win(peer.start()); assertEquals("victory", result.payload().getString("result"));
            JSONObject saved = awaitSavedCount(1); JSONObject entry = saved.getJSONArray("entries").getJSONObject(0);
            assertEquals(300, entry.getInt("score")); assertEquals("José Núñez", entry.getString("playerName"));
            firstId = UUID.fromString(entry.getString("gameId"));
        }
        // F–J: instancia nueva, mismo archivo, historial visible y una segunda partida completa.
        try (TcpGameServer second = server(Duration.ofMillis(500)); Peer peer = new Peer(second.port())) {
            JSONArray welcome = peer.hello("José Núñez").payload().getJSONArray("leaderboard");
            assertEquals(1, welcome.length()); assertEquals(300, welcome.getJSONObject(0).getInt("score"));
            assertEquals(Set.of("playerName", "score", "correctGuesses", "result"), welcome.getJSONObject(0).keySet());
            peer.start(); Message result = peer.read(MessageType.GAME_RESULT);
            assertEquals("defeat", result.payload().getString("result"));
            assertEquals(2, result.payload().getJSONArray("leaderboard").length());
            JSONObject saved = awaitSavedCount(2); JSONArray entries = saved.getJSONArray("entries");
            assertNotEquals(entries.getJSONObject(0).getString("gameId"), entries.getJSONObject(1).getString("gameId"));
            peer.send(MessageType.RESTART); peer.read(MessageType.LEADERBOARD_RESULT); peer.read(MessageType.CHALLENGE);
            // close envía quit: la tercera partida se abandona y no se registra.
        }
        try (Leaderboard recovered = new Leaderboard(new LeaderboardStore(file()))) {
            assertEquals(2, recovered.size()); recovered.record(firstId, "Duplicado", 0, 0, false);
            recovered.flush(Duration.ofSeconds(2)); assertEquals(2, recovered.size());
        }
        assertEquals(2, new JSONObject(Files.readString(file())).getJSONArray("entries").length());
    }

    @Test void abandonedGameNeverCreatesRuntimeFile() throws Exception {
        try (TcpGameServer server = server(Duration.ofSeconds(10)); Peer peer = new Peer(server.port())) {
            peer.hello("Abandono"); peer.start();
        }
        assertFalse(Files.exists(file())); assertTrue(new LeaderboardStore(file()).load().isEmpty());
    }

    @Test void simultaneousTimeoutsPreserveAllClientResults() throws Exception {
        try (TcpGameServer server = server(Duration.ofSeconds(1)); Peer first = new Peer(server.port());
             Peer second = new Peer(server.port()); Peer third = new Peer(server.port())) {
            first.hello("Uno"); second.hello("Dos"); third.hello("Tres");
            first.start(); second.start(); third.start();
            first.read(MessageType.GAME_RESULT); second.read(MessageType.GAME_RESULT); third.read(MessageType.GAME_RESULT);
            JSONArray entries = awaitSavedCount(3).getJSONArray("entries");
            Set<String> names = new HashSet<>(); for (int i = 0; i < entries.length(); i++) { names.add(entries.getJSONObject(i).getString("playerName")); }
            assertEquals(Set.of("Uno", "Dos", "Tres"), names);
        }
        assertEquals(3, new LeaderboardStore(file()).load().size());
    }

    @Test void writeFailureDoesNotPreventGameResultOrLeaderboardRequests() throws Exception {
        LeaderboardStore broken = new LeaderboardStore(file()) {
            @Override protected void writeTemporary(Path path, byte[] bytes) throws IOException { throw new IOException("Disco no disponible en prueba"); }
        };
        Leaderboard board = new Leaderboard(broken);
        try (TcpGameServer server = new TcpGameServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), resources,
                Duration.ofSeconds(10), board)) {
            server.start();
            try (Peer peer = new Peer(server.port())) {
                peer.hello("En memoria"); assertEquals("victory", peer.win(peer.start()).payload().getString("result"));
                assertThrows(IOException.class, () -> board.flush(Duration.ofSeconds(2)));
                assertTrue(board.hasUnsavedResults()); peer.send(MessageType.LEADERBOARD);
                assertEquals(1, peer.read(MessageType.LEADERBOARD_RESULT).payload().getJSONArray("entries").length());
            }
        }
        assertFalse(Files.exists(file())); assertEquals(1, board.size());
    }

    @Test void serverShutdownFlushesCompletedGameBeforeReturning() throws Exception {
        try (TcpGameServer server = server(Duration.ofSeconds(10)); Peer peer = new Peer(server.port())) {
            peer.hello("Cierre"); peer.win(peer.start());
            // No se llama flush ni se espera al archivo: close del servidor debe drenarlo.
        }
        assertEquals(1, new LeaderboardStore(file()).load().size());
    }
}
