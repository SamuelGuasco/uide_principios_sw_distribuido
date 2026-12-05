package ec.edu.uide.moviechallenge.udp;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.UdpFragments;
import ec.edu.uide.moviechallenge.udp.client.*;
import static org.junit.jupiter.api.Assertions.*;

class UdpReliabilityTest {
    static byte[] image;
    @BeforeAll static void load() throws Exception { image = CharacterCatalog.load(Path.of("..")).images().bytes("batman.jpg"); }
    @FunctionalInterface interface Script { void run(Peer peer) throws Exception; }
    record Request(Message message, InetSocketAddress remote) { }
    private static final class Peer implements AutoCloseable {
        final DatagramSocket socket;
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final Future<?> task;
        Peer(Script script) throws Exception {
            socket = new DatagramSocket(new InetSocketAddress("127.0.0.1", 0)); socket.setSoTimeout(2500);
            task = worker.submit(() -> { try { script.run(this); } catch (Exception ex) { throw new RuntimeException(ex); } });
        }
        Request request() throws Exception {
            DatagramPacket packet = new DatagramPacket(new byte[1025], 1025); socket.receive(packet);
            return new Request(Protocol.deserialize(Arrays.copyOf(packet.getData(), packet.getLength())), (InetSocketAddress) packet.getSocketAddress());
        }
        void send(InetSocketAddress remote, byte[] bytes) throws Exception {
            // El socket receptor tiene capacidad suficiente para estos lotes locales acotados.
            socket.send(new DatagramPacket(bytes, bytes.length, remote));
        }
        void complete(Request request, UUID transfer, boolean reverse, boolean duplicate) throws Exception {
            List<byte[]> parts = new ArrayList<>(UdpFragments.fragment(image, request.message().requestId(), transfer));
            if (reverse) { Collections.reverse(parts); }
            for (byte[] part : parts) { send(request.remote(), part); if (duplicate) { send(request.remote(), part); } }
            send(request.remote(), metadata(request.message(), transfer, parts.size(), image.length));
        }
        UdpImageClient client(int milliseconds, int attempts) {
            return new UdpImageClient("127.0.0.1", socket.getLocalPort(), Duration.ofMillis(milliseconds), attempts);
        }
        @Override public void close() throws Exception {
            try { task.get(4, TimeUnit.SECONDS); }
            finally { socket.close(); worker.shutdownNow(); assertTrue(worker.awaitTermination(2, TimeUnit.SECONDS)); }
        }
    }
    private static byte[] metadata(Message request, UUID transfer, int total, int bytes) throws Exception {
        return Protocol.serialize(Protocol.response(request, MessageType.IMAGE_RESPONSE, new JSONObject()
                .put("transferId", transfer.toString()).put("totalChunks", total).put("imageMimeType", "image/jpeg").put("imageBytes", bytes)));
    }
    private byte[] mutate(byte[] bytes, String field, Object value) {
        JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8)); root.getJSONObject("payload").put(field, value);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test void reversedDuplicatesAndMetadataLastCountOnlyUniqueChunks() throws Exception {
        try (Peer peer = new Peer(server -> server.complete(server.request(), UUID.randomUUID(), true, true)); UdpImageClient client = peer.client(1000, 1)) {
            TransferResult result = client.search("Batman").get(3, TimeUnit.SECONDS);
            int expected = UdpFragments.fragment(image, UUID.randomUUID(), UUID.randomUUID()).size();
            assertEquals(expected, result.uniqueFragments()); assertEquals(expected, result.expectedFragments());
            assertEquals(image.length, result.imageBytes()); assertEquals(1, result.attempts());
            assertTrue(result.networkPayloadBytes() > image.length * 2L);
        }
    }

    @Test void missingLastChunkRetriesWithNewIdAndDiscardsOldResponses() throws Exception {
        List<UUID> ids = new CopyOnWriteArrayList<>();
        try (Peer peer = new Peer(server -> {
            Request first = server.request(); ids.add(first.message().requestId()); UUID oldTransfer = UUID.randomUUID();
            List<byte[]> parts = UdpFragments.fragment(image, first.message().requestId(), oldTransfer);
            server.send(first.remote(), metadata(first.message(), oldTransfer, parts.size(), image.length));
            for (int i = 0; i < parts.size() - 1; i++) { server.send(first.remote(), parts.get(i)); }
            Request second = server.request(); ids.add(second.message().requestId());
            server.send(second.remote(), parts.getLast()); // Último fragmento de la solicitud vencida.
            server.complete(second, UUID.randomUUID(), true, false);
        }); UdpImageClient client = peer.client(250, 2)) {
            TransferResult result = client.search("Batman").get(3, TimeUnit.SECONDS);
            assertEquals(2, result.attempts()); assertTrue(result.elapsedMillis() >= 200);
            assertEquals(2, ids.size()); assertNotEquals(ids.getFirst(), ids.getLast());
            assertEquals(result.expectedFragments(), result.uniqueFragments());
        }
    }

    @Test void staleResponsesFromEarlierSearchAreIgnored() throws Exception {
        try (Peer peer = new Peer(server -> {
            Request first = server.request(); UUID old = UUID.randomUUID(); server.complete(first, old, false, false);
            Request second = server.request();
            server.send(second.remote(), metadata(first.message(), old, 1, 1));
            server.complete(second, UUID.randomUUID(), false, false);
        }); UdpImageClient client = peer.client(1000, 1)) {
            assertNotNull(client.search("Batman").get(3, TimeUnit.SECONDS));
            assertNotNull(client.search("Batman").get(3, TimeUnit.SECONDS));
        }
    }

    @Test void wrongSenderIsIgnoredBeforeParsingMalformedJson() throws Exception {
        try (Peer peer = new Peer(server -> {
            Request request = server.request();
            try (DatagramSocket attacker = new DatagramSocket()) {
                byte[] bad = "{".getBytes(StandardCharsets.UTF_8); attacker.send(new DatagramPacket(bad, bad.length, request.remote()));
            }
            server.complete(request, UUID.randomUUID(), false, false);
        }); UdpImageClient client = peer.client(1000, 1)) {
            assertEquals(image.length, client.search("Batman").get(3, TimeUnit.SECONDS).imageBytes());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"missingChunk", "missingMetadata"})
    void incompleteTransfersHaveBoundedTimeouts(String missing) throws Exception {
        try (Peer peer = new Peer(server -> {
            for (int attempt = 0; attempt < 2; attempt++) {
                Request request = server.request(); UUID transfer = UUID.randomUUID();
                List<byte[]> parts = UdpFragments.fragment(image, request.message().requestId(), transfer);
                if (missing.equals("missingChunk")) {
                    server.send(request.remote(), metadata(request.message(), transfer, parts.size(), image.length));
                    server.send(request.remote(), parts.getFirst());
                } else { for (byte[] part : parts) { server.send(request.remote(), part); } }
            }
        }); UdpImageClient client = peer.client(250, 2)) {
            ExecutionException failure = assertThrows(ExecutionException.class, () -> client.search("Batman").get(3, TimeUnit.SECONDS));
            assertTrue(failure.getCause().getMessage().contains("2 intentos"));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"index", "transfer", "total", "base64", "image", "oversized", "json", "type", "imageBytes", "mime"})
    void malformedResponsesFailSafelyAndClientCanSearchAgain(String kind) throws Exception {
        try (Peer peer = new Peer(server -> {
            Request first = server.request(); UUID transfer = UUID.randomUUID();
            List<byte[]> parts = UdpFragments.fragment(image, first.message().requestId(), transfer);
            byte[] meta = metadata(first.message(), transfer, parts.size(), image.length);
            switch (kind) {
                case "oversized" -> server.send(first.remote(), new byte[1025]);
                case "json" -> server.send(first.remote(), "{".getBytes(StandardCharsets.UTF_8));
                case "type" -> server.send(first.remote(), Protocol.serialize(Protocol.response(first.message(), MessageType.WELCOME, new JSONObject())));
                case "imageBytes" -> server.send(first.remote(), mutate(meta, "imageBytes", -1));
                case "mime" -> server.send(first.remote(), mutate(meta, "imageMimeType", "text/plain"));
                case "image" -> {
                    server.send(first.remote(), metadata(first.message(), transfer, 1, 3));
                    server.send(first.remote(), mutate(mutate(parts.getFirst(), "totalChunks", 1), "data", "AAAA"));
                }
                default -> {
                    server.send(first.remote(), meta);
                    byte[] bad = switch (kind) {
                        case "index" -> mutate(parts.getFirst(), "chunkIndex", -1);
                        case "transfer" -> mutate(parts.getFirst(), "transferId", UUID.randomUUID().toString());
                        case "total" -> mutate(parts.getFirst(), "totalChunks", parts.size() + 1);
                        case "base64" -> mutate(parts.getFirst(), "data", "%%%invalid");
                        default -> throw new AssertionError();
                    };
                    server.send(first.remote(), bad);
                }
            }
            server.complete(server.request(), UUID.randomUUID(), false, false);
        }); UdpImageClient client = peer.client(1000, 1)) {
            assertThrows(ExecutionException.class, () -> client.search("Batman").get(3, TimeUnit.SECONDS));
            assertNotNull(client.search("Batman").get(3, TimeUnit.SECONDS));
        }
    }

    @Test void duplicateSubmissionsAreRejectedAndClosingCancelsSocketRead() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        try (Peer peer = new Peer(server -> { server.request(); received.countDown(); }); UdpImageClient client = peer.client(1000, 1)) {
            var pending = client.search("Batman"); assertTrue(received.await(2, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> client.search("Shrek").get(1, TimeUnit.SECONDS));
            client.closeAsync().get(1, TimeUnit.SECONDS);
            assertThrows(ExecutionException.class, () -> pending.get(1, TimeUnit.SECONDS));
        }
    }
}
