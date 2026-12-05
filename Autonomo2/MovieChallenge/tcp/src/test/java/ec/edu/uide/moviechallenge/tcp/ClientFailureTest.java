package ec.edu.uide.moviechallenge.tcp;

import java.io.*;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;
import ec.edu.uide.moviechallenge.tcp.client.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientFailureTest {
    @FunctionalInterface interface Script { void run(DataInputStream input, DataOutputStream output) throws Exception; }
    private void fakeServer(Script script, java.util.function.Consumer<TcpConnection> check, Duration timeout) throws Exception {
        BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        try (ServerSocket server = new ServerSocket(0); ExecutorService worker = Executors.newSingleThreadExecutor()) {
            Future<?> job = worker.submit(() -> {
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(3000); script.run(new DataInputStream(peer.getInputStream()), new DataOutputStream(peer.getOutputStream()));
                } catch (Exception ex) { throw new RuntimeException(ex); }
            });
            try (TcpConnection connection = new TcpConnection("localhost", server.getLocalPort(), new TcpConnection.Listener() {
                @Override public void onEvent(ServerEvent event) { }
                @Override public void onDisconnected(String text) { errors.add(text); }
            }, timeout)) {
                connection.connect().get(3, TimeUnit.SECONDS); check.accept(connection);
                assertNotNull(errors.poll(3, TimeUnit.SECONDS)); assertFalse(connection.isConnected());
            }
            job.get(4, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"malformed", "unknown", "image", "correlation", "fields"})
    void invalidServerResponsesDisconnectSafely(String kind) throws Exception {
        fakeServer((input, output) -> {
            Message request = TcpTransport.read(input);
            switch (kind) {
                case "malformed" -> { output.writeInt(1); output.writeByte('{'); output.flush(); }
                case "unknown" -> TcpTransport.write(output, Protocol.create(MessageType.IMAGE_CHUNK, request.requestId(),
                        new JSONObject().put("transferId", UUID.randomUUID().toString()).put("chunkIndex", 0).put("totalChunks", 1).put("data", "AAAA")));
                case "image" -> TcpTransport.write(output, Protocol.response(request, MessageType.CHALLENGE,
                        new JSONObject().put("clue", "Pista").put("clueNumber", 1).put("totalClues", 4).put("score", 0)
                                .put("correctGuesses", 0).put("remainingSeconds", 60).put("imageMimeType", "image/jpeg").put("imageBase64", "%%%")));
                case "correlation" -> TcpTransport.write(output, Protocol.event(MessageType.WELCOME,
                        new JSONObject().put("playerName", "Ana").put("message", "Bienvenida").put("durationSeconds", 60).put("leaderboard", new org.json.JSONArray())));
                case "fields" -> TcpTransport.write(output, Protocol.response(request, MessageType.WELCOME, new JSONObject()));
                default -> throw new AssertionError();
            }
        }, connection -> {
            assertThrows(ExecutionException.class, () -> connection.send(MessageType.HELLO,
                    new JSONObject().put("playerName", "Ana")).get(3, TimeUnit.SECONDS));
        }, Duration.ofSeconds(2));
    }

    @Test void stalledResponseTimesOutAndRejectsRepeatedSubmission() throws Exception {
        fakeServer((input, output) -> {
            assertNotNull(TcpTransport.read(input)); assertNull(TcpTransport.read(input));
        }, connection -> {
            CompletableFuture<Void> first = connection.send(MessageType.HELLO, new JSONObject().put("playerName", "Ana"));
            assertThrows(ExecutionException.class, () -> connection.send(MessageType.START, new JSONObject()).get(1, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> first.get(2, TimeUnit.SECONDS));
        }, Duration.ofMillis(200));
    }
}
