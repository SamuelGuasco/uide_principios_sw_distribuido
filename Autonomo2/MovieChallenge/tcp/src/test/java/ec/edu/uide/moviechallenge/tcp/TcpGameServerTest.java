package ec.edu.uide.moviechallenge.tcp;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.game.*;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;
import static org.junit.jupiter.api.Assertions.*;

class TcpGameServerTest {
    private static GameResources resources;
    private TcpGameServer server;
    @BeforeAll static void load() throws Exception {
        resources = new GameResources(CharacterCatalog.load(Path.of("..")));
    }
    @AfterEach void cleanup() { if (server != null) { server.close(); } }
    private void start(Duration duration) throws Exception {
        server = new TcpGameServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), resources, duration);
        server.start();
    }
    private Client connect() throws Exception { return new Client(server.port()); }

    private static final class Client implements AutoCloseable {
        final Socket socket;
        final DataInputStream input;
        final DataOutputStream output;
        Message challenge;
        Client(int port) throws Exception {
            socket = new Socket(); socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2000);
            socket.setSoTimeout(3000); input = new DataInputStream(socket.getInputStream());
            output = new DataOutputStream(socket.getOutputStream());
        }
        Message send(MessageType type, JSONObject payload) throws Exception {
            Message request = Protocol.request(type, payload); TcpTransport.write(output, request); return request;
        }
        Message send(MessageType type) throws Exception { return send(type, new JSONObject()); }
        Message read(MessageType type) throws Exception {
            Message message = TcpTransport.read(input); assertNotNull(message); assertEquals(type, message.type());
            if (type == MessageType.CHALLENGE) { challenge = message; }
            return message;
        }
        void hello(String name) throws Exception {
            Message request = send(MessageType.HELLO, new JSONObject().put("playerName", name));
            assertEquals(request.requestId(), read(MessageType.WELCOME).requestId());
        }
        void startGame() throws Exception {
            Message request = send(MessageType.START);
            assertEquals(request.requestId(), read(MessageType.LEADERBOARD_RESULT).requestId());
            assertEquals(request.requestId(), read(MessageType.CHALLENGE).requestId());
        }
        MovieCharacter current() {
            String image = challenge.payload().getString("imageBase64");
            return resources.catalog().characters().stream().filter(c -> resources.image(c.image()).equals(image)).findFirst().orElseThrow();
        }
        Message guess(String answer) throws Exception {
            Message request = send(MessageType.GUESS, new JSONObject().put("characterName", answer));
            Message result = read(MessageType.GUESS_RESULT); assertEquals(request.requestId(), result.requestId()); return result;
        }
        void solveAndAdvance() throws Exception {
            assertTrue(guess(current().aliases().getLast()).payload().getBoolean("correct")); read(MessageType.CHALLENGE);
        }
        Message win() throws Exception {
            solveAndAdvance(); solveAndAdvance();
            assertTrue(guess(current().name()).payload().getBoolean("correct")); return read(MessageType.GAME_RESULT);
        }
        void noMessage() throws Exception {
            socket.setSoTimeout(150);
            try { assertThrows(SocketTimeoutException.class, () -> TcpTransport.read(input)); }
            finally { socket.setSoTimeout(3000); }
        }
        @Override public void close() throws IOException { socket.close(); }
    }

    @Test void helloStartValidJpegAndNoAnswerMetadata() throws Exception {
        start(Duration.ofSeconds(10));
        try (Client client = connect()) {
            client.hello("José"); client.startGame();
            JSONObject payload = client.challenge.payload();
            assertEquals(Set.of("clue", "clueNumber", "totalClues", "score", "correctGuesses", "remainingSeconds",
                    "imageBase64", "imageMimeType"), payload.keySet());
            byte[] image = ImageUtils.decode(payload.getString("imageBase64"));
            assertEquals(400, ImageUtils.toBufferedImage(image).getWidth()); assertEquals("image/jpeg", payload.getString("imageMimeType"));
            String publicText = payload.toString();
            for (MovieCharacter character : resources.catalog().characters()) {
                assertFalse(publicText.contains(character.id())); assertFalse(publicText.contains(character.image()));
                assertFalse(publicText.contains(character.name()));
                for (String alias : character.aliases()) { assertFalse(publicText.contains(alias)); }
            }
        }
    }

    @Test void guessMoreNextImageAndLeaderboard() throws Exception {
        start(Duration.ofSeconds(10));
        try (Client client = connect()) {
            client.hello("Ana"); client.startGame(); MovieCharacter first = client.current();
            assertFalse(client.guess("Nadie").payload().getBoolean("correct"));
            client.send(MessageType.MORE); assertEquals(2, client.read(MessageType.CHALLENGE).payload().getInt("clueNumber"));
            assertEquals(first, client.current());
            client.send(MessageType.IMAGE_REQUEST);
            assertEquals(client.challenge.payload().getString("imageBase64"), client.read(MessageType.IMAGE_RESPONSE).payload().getString("imageBase64"));
            client.send(MessageType.NEXT); client.read(MessageType.CHALLENGE); assertNotEquals(first, client.current());
            client.send(MessageType.LEADERBOARD); assertTrue(client.read(MessageType.LEADERBOARD_RESULT).payload().getJSONArray("entries").isEmpty());
        }
    }

    @Test void allTwentyFourPublicCluesHideAnswersAndExhaustionDoesNotAdvance() throws Exception {
        start(Duration.ofSeconds(20));
        try (Client client = connect()) {
            client.hello("Privacidad"); client.startGame(); Set<String> seen = new HashSet<>();
            for (int characterIndex = 0; characterIndex < 6; characterIndex++) {
                MovieCharacter character = client.current(); assertTrue(seen.add(character.id()));
                for (int clue = 0; clue < 4; clue++) {
                    if (clue > 0) { client.send(MessageType.MORE); client.read(MessageType.CHALLENGE); }
                    String publicClue = client.challenge.payload().getString("clue");
                    assertEquals(clue + 1, client.challenge.payload().getInt("clueNumber"));
                    for (MovieCharacter secret : resources.catalog().characters()) {
                        assertFalse(publicClue.toLowerCase(Locale.ROOT).contains(secret.name().toLowerCase(Locale.ROOT)));
                        for (String alias : secret.aliases()) {
                            assertFalse(publicClue.toLowerCase(Locale.ROOT).contains(alias.toLowerCase(Locale.ROOT)));
                        }
                    }
                    if (character.id().equals("iron-man") && clue == 3) {
                        assertEquals("Mi verdadero nombre es [identidad oculta].", publicClue);
                        assertEquals("Mi verdadero nombre es Tony Stark.", character.clues().get(3));
                    } else { assertEquals(character.clues().get(clue), publicClue); }
                }
                client.send(MessageType.MORE);
                assertEquals("NO_MORE_HINTS", client.read(MessageType.ERROR).payload().getString("code"));
                client.send(MessageType.NEXT); client.read(MessageType.CHALLENGE);
            }
            assertEquals(6, seen.size());
        }
    }

    @Test void fullVictoryCorrectImageRestartAndQuit() throws Exception {
        start(Duration.ofSeconds(10));
        try (Client client = connect()) {
            client.hello("Ganador"); client.startGame();
            Message result = client.win();
            assertEquals("victory", result.payload().getString("result")); assertEquals(300, result.payload().getInt("score"));
            assertEquals(3, result.payload().getInt("correctGuesses")); assertTrue(result.payload().getBoolean("playAgain"));
            assertArrayEquals(resources.catalog().images().bytes("victory.jpg"), ImageUtils.decode(result.payload().getString("imageBase64")));
            assertEquals(1, result.payload().getJSONArray("leaderboard").length());
            client.noMessage(); client.send(MessageType.RESTART);
            client.read(MessageType.LEADERBOARD_RESULT); Message challenge = client.read(MessageType.CHALLENGE);
            assertEquals(0, challenge.payload().getInt("score")); assertEquals(0, challenge.payload().getInt("correctGuesses"));
            client.send(MessageType.QUIT); client.read(MessageType.BYE); assertNull(TcpTransport.read(client.input));
        }
        assertEquals(1, server.leaderboard().size());
    }

    @Test void silentClientAutomaticallyLosesOnceThenCanRestart() throws Exception {
        start(Duration.ofMillis(500));
        try (Client client = connect()) {
            client.hello("Silencio"); client.startGame(); UUID startId = client.challenge.requestId();
            Message result = client.read(MessageType.GAME_RESULT);
            assertNotEquals(startId, result.requestId()); assertEquals("defeat", result.payload().getString("result"));
            assertEquals(0, result.payload().getInt("remainingSeconds"));
            assertArrayEquals(resources.catalog().images().bytes("defeat.jpg"), ImageUtils.decode(result.payload().getString("imageBase64")));
            client.noMessage();
            Message late = client.send(MessageType.GUESS, new JSONObject().put("characterName", "Batman"));
            Message error = client.read(MessageType.ERROR); assertEquals(late.requestId(), error.requestId());
            assertEquals("INVALID_STATE", error.payload().getString("code"));
            client.send(MessageType.RESTART); client.read(MessageType.LEADERBOARD_RESULT); client.read(MessageType.CHALLENGE);
            client.noMessage(); // El temporizador anterior no puede finalizar la partida nueva.
            client.send(MessageType.QUIT); client.read(MessageType.BYE);
            assertNull(TcpTransport.read(client.input));
        }
        assertEquals(1, server.leaderboard().size());
    }

    @Test void simultaneousSessionsAreIndependentAndSecondClientWorksAfterDisconnect() throws Exception {
        start(Duration.ofSeconds(10));
        try (Client one = connect(); Client two = connect()) {
            one.hello("Uno"); two.hello("Dos"); one.startGame(); two.startGame();
            one.solveAndAdvance();
            two.send(MessageType.MORE); Message challenge = two.read(MessageType.CHALLENGE);
            assertEquals(0, challenge.payload().getInt("score")); assertEquals(0, challenge.payload().getInt("correctGuesses"));
            one.send(MessageType.QUIT); one.read(MessageType.BYE); assertNull(TcpTransport.read(one.input));
            two.send(MessageType.NEXT); two.read(MessageType.CHALLENGE);
        }
        try (Client next = connect()) { next.hello("Nuevo"); next.startGame(); }
        assertEquals(0, server.leaderboard().size());
    }

    @Test void malformedJsonUnknownVersionAndCommandRecoverWithCorrelation() throws Exception {
        start(Duration.ofSeconds(10));
        try (Client client = connect()) {
            byte[] invalid = "{".getBytes(StandardCharsets.UTF_8);
            client.output.writeInt(invalid.length); client.output.write(invalid); client.output.flush();
            assertEquals("INVALID_JSON", client.read(MessageType.ERROR).payload().getString("code"));
            for (String field : List.of("type", "version")) {
                UUID id = UUID.randomUUID();
                JSONObject header = new JSONObject().put("version", "1.0").put("type", "hello").put("requestId", id.toString());
                header.put(field, "unknown");
                byte[] bytes = new JSONObject().put("header", header).put("payload", new JSONObject()).toString().getBytes(StandardCharsets.UTF_8);
                client.output.writeInt(bytes.length); client.output.write(bytes); client.output.flush();
                Message error = client.read(MessageType.ERROR); assertEquals(id, error.requestId());
                assertEquals(field.equals("type") ? "UNKNOWN_COMMAND" : "UNSUPPORTED_VERSION", error.payload().getString("code"));
            }
            client.send(MessageType.HELLO); assertEquals("MISSING_FIELD", client.read(MessageType.ERROR).payload().getString("code"));
            client.hello("Recuperado"); client.startGame();
            client.send(MessageType.START); assertEquals("INVALID_STATE", client.read(MessageType.ERROR).payload().getString("code"));
        }
    }

    @ParameterizedTest @ValueSource(ints = {0, -1, 5242881})
    void framingErrorsCloseOnlyOffendingConnection(int length) throws Exception {
        start(Duration.ofSeconds(10));
        try (Client bad = connect()) {
            bad.output.writeInt(length); bad.output.flush(); assertNull(TcpTransport.read(bad.input));
        }
        try (Client good = connect()) { good.hello("Continúa"); }
    }

    @Test void truncatedFrameAndUnexpectedDisconnectDoNotKillServer() throws Exception {
        start(Duration.ofMillis(300));
        try (Client bad = connect()) {
            bad.output.writeInt(100); bad.output.writeByte(123); bad.output.flush(); bad.socket.shutdownOutput();
            assertNull(TcpTransport.read(bad.input));
        }
        try (Client abandoned = connect()) { abandoned.hello("Abandono"); abandoned.startGame(); }
        // Otra partida completa su plazo; esto también da tiempo al temporizador cancelado del abandono.
        try (Client good = connect()) {
            good.hello("Permanece"); good.startGame(); good.read(MessageType.GAME_RESULT);
        }
        assertEquals(1, server.leaderboard().size());
    }

    @Test void boundedClientCapacityAndGracefulShutdown() throws Exception {
        start(Duration.ofSeconds(10)); List<Client> clients = new ArrayList<>();
        try {
            for (int i = 0; i < TcpGameServer.MAX_CLIENTS; i++) { Client client = connect(); clients.add(client); client.hello("P" + i); }
            try (Client excess = connect()) { assertNull(TcpTransport.read(excess.input)); }
            clients.getFirst().startGame(); server.close();
            for (Client client : clients) { assertNull(TcpTransport.read(client.input)); }
        } finally { for (Client client : clients) { client.close(); } }
    }
}
