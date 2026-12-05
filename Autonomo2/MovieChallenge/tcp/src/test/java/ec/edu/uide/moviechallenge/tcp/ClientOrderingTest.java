package ec.edu.uide.moviechallenge.tcp;

import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.json.*;
import org.junit.jupiter.api.Test;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;
import ec.edu.uide.moviechallenge.tcp.client.*;
import ec.edu.uide.moviechallenge.tcp.client.ClientViewState.Screen;
import static org.junit.jupiter.api.Assertions.*;

class ClientOrderingTest {
    private JSONObject challenge() throws Exception {
        return new JSONObject().put("clue", "Pista de prueba.").put("clueNumber", 1).put("totalClues", 4)
                .put("score", 0).put("correctGuesses", 0).put("remainingSeconds", 60)
                .put("imageMimeType", "image/jpeg").put("imageBase64", CharacterCatalog.load(Path.of("..")).images().base64("batman.jpg"));
    }
    @Test void commandStaysPendingUntilSecondResponseAndQuitWaitsForIt() throws Exception {
        JSONObject challenge = challenge();
        CountDownLatch firstResponse = new CountDownLatch(1), release = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0); ExecutorService worker = Executors.newSingleThreadExecutor()) {
            Future<?> script = worker.submit(() -> {
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000); DataInputStream in = new DataInputStream(peer.getInputStream());
                    DataOutputStream out = new DataOutputStream(peer.getOutputStream()); Message request = TcpTransport.read(in);
                    TcpTransport.write(out, Protocol.response(request, MessageType.LEADERBOARD_RESULT, new JSONObject().put("entries", new JSONArray())));
                    assertTrue(release.await(3, TimeUnit.SECONDS));
                    TcpTransport.write(out, Protocol.response(request, MessageType.CHALLENGE, challenge));
                    Message quit = TcpTransport.read(in); assertEquals(MessageType.QUIT, quit.type());
                    TcpTransport.write(out, Protocol.response(quit, MessageType.BYE, new JSONObject().put("message", "Hasta pronto.")));
                } catch (Exception ex) { throw new RuntimeException(ex); }
            });
            try (TcpConnection connection = new TcpConnection("localhost", server.getLocalPort(), new TcpConnection.Listener() {
                @Override public void onEvent(ServerEvent event) { if (event.message().type() == MessageType.LEADERBOARD_RESULT) { firstResponse.countDown(); } }
                @Override public void onDisconnected(String text) { }
            })) {
                connection.connect().get(3, TimeUnit.SECONDS);
                CompletableFuture<Void> start = connection.send(MessageType.START, new JSONObject());
                assertTrue(firstResponse.await(3, TimeUnit.SECONDS)); assertFalse(start.isDone());
                CompletableFuture<Void> close = connection.quitAndClose(); assertFalse(close.isDone());
                release.countDown(); close.get(3, TimeUnit.SECONDS); assertTrue(start.isDone()); assertFalse(connection.isConnected());
            } finally { release.countDown(); }
            script.get(4, TimeUnit.SECONDS);
        }
    }

    @Test void lateChallengeAfterAsynchronousResultCannotReplaceResultsScreen() throws Exception {
        JSONObject challenge = challenge(); JSONObject result = new JSONObject(challenge.toString())
                .put("remainingSeconds", 0).put("result", "defeat").put("message", "Terminó la partida.")
                .put("playAgain", true).put("invitation", "Vuelve a jugar.").put("leaderboard", new JSONArray());
        CountDownLatch ready = new CountDownLatch(1), playing = new CountDownLatch(1), finished = new CountDownLatch(1), closed = new CountDownLatch(1);
        AtomicReference<ClientViewState> latest = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0); ExecutorService worker = Executors.newSingleThreadExecutor()) {
            Future<?> script = worker.submit(() -> {
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(4000); DataInputStream in = new DataInputStream(peer.getInputStream()); DataOutputStream out = new DataOutputStream(peer.getOutputStream());
                    Message hello = TcpTransport.read(in);
                    TcpTransport.write(out, Protocol.response(hello, MessageType.WELCOME, new JSONObject().put("playerName", "Ana")
                            .put("message", "Bienvenida").put("durationSeconds", 60).put("leaderboard", new JSONArray())));
                    Message start = TcpTransport.read(in);
                    TcpTransport.write(out, Protocol.response(start, MessageType.LEADERBOARD_RESULT, new JSONObject().put("entries", new JSONArray())));
                    TcpTransport.write(out, Protocol.response(start, MessageType.CHALLENGE, challenge));
                    Message more = TcpTransport.read(in);
                    TcpTransport.write(out, Protocol.event(MessageType.GAME_RESULT, result));
                    TcpTransport.write(out, Protocol.response(more, MessageType.CHALLENGE, challenge));
                    Message quit = TcpTransport.read(in); assertEquals(MessageType.QUIT, quit.type());
                    TcpTransport.write(out, Protocol.response(quit, MessageType.BYE, new JSONObject().put("message", "Hasta pronto.")));
                } catch (Exception ex) { throw new RuntimeException(ex); }
            });
            ClientController controller = new ClientController("localhost", server.getLocalPort(), SwingUtilities::invokeLater, state -> {
                latest.set(state);
                if (state.screen() == Screen.READY && !state.busy()) { ready.countDown(); }
                if (state.canPlay()) { playing.countDown(); }
                if (state.screen() == Screen.RESULTS && !state.busy()) { finished.countDown(); }
            });
            try {
                SwingUtilities.invokeAndWait(() -> controller.connect("Ana")); assertTrue(ready.await(3, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(controller::startGame); assertTrue(playing.await(3, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(controller::more); assertTrue(finished.await(3, TimeUnit.SECONDS));
                assertEquals(Screen.RESULTS, latest.get().screen()); assertEquals("defeat", latest.get().result());
            } finally {
                SwingUtilities.invokeAndWait(() -> controller.exit(closed::countDown)); assertTrue(closed.await(3, TimeUnit.SECONDS));
            }
            script.get(4, TimeUnit.SECONDS);
        }
    }
}
