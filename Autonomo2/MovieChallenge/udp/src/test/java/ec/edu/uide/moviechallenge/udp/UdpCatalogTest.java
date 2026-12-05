package ec.edu.uide.moviechallenge.udp;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.protocol.ProtocolException;
import ec.edu.uide.moviechallenge.common.transport.UdpFragments;
import ec.edu.uide.moviechallenge.udp.client.UdpImageClient;
import static org.junit.jupiter.api.Assertions.*;

class UdpCatalogTest {
    static CharacterCatalog catalog;
    UdpImageServer server;
    private static final List<String> EXPECTED = List.of("Batman", "Darth Vader", "Harry Potter", "Iron Man", "Jack Sparrow", "Shrek");
    @BeforeAll static void load() throws Exception { catalog = CharacterCatalog.load(Path.of("..")); }
    @BeforeEach void start() throws Exception {
        server = new UdpImageServer(new InetSocketAddress("127.0.0.1", 0), catalog); server.start();
    }
    @AfterEach void close() { server.close(); }
    private UdpImageClient client() { return new UdpImageClient("127.0.0.1", server.port()); }

    @Test void retrievesCanonicalNamesAlphabeticallyAndReturnsImmutableList() throws Exception {
        try (UdpImageClient client = client()) {
            List<String> names = client.catalog().get(3, TimeUnit.SECONDS);
            assertEquals(EXPECTED, names); assertFalse(names.contains("Tony Stark"));
            assertThrows(UnsupportedOperationException.class, () -> names.add("Otro"));
        }
    }

    @Test void actualResponseIsCorrelatedJsonUnder1024WithOnlyNames() throws Exception {
        Message request = Protocol.request(MessageType.CATALOG_REQUEST, new JSONObject()); byte[] bytes = Protocol.serialize(request);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(2000); socket.send(new DatagramPacket(bytes, bytes.length, new InetSocketAddress("127.0.0.1", server.port())));
            DatagramPacket packet = new DatagramPacket(new byte[1025], 1025); socket.receive(packet);
            assertTrue(packet.getLength() <= 1024);
            Message reply = Protocol.deserialize(Arrays.copyOf(packet.getData(), packet.getLength()));
            assertEquals(MessageType.CATALOG_RESPONSE, reply.type()); assertEquals(request.requestId(), reply.requestId());
            assertEquals(Set.of("characters"), reply.payload().keySet());
            assertEquals(EXPECTED, reply.payload().getJSONArray("characters").toList());
        }
    }

    @Test void repeatedCatalogAndImageRequestsRemainCompatibleIncludingAliasesAndUnknownNames() throws Exception {
        try (UdpImageClient client = client()) {
            for (String name : EXPECTED) {
                assertEquals(EXPECTED, client.catalog().get(3, TimeUnit.SECONDS));
                assertEquals("JPEG", client.search(name).get(3, TimeUnit.SECONDS).format());
            }
            assertNotNull(client.search("Tony Stark").get(3, TimeUnit.SECONDS));
            ExecutionException missing = assertThrows(ExecutionException.class, () -> client.search("Desconocido").get(3, TimeUnit.SECONDS));
            assertEquals(ErrorCode.CHARACTER_NOT_FOUND, ((ProtocolException) missing.getCause()).code());
            assertEquals(EXPECTED, client.catalog().get(3, TimeUnit.SECONDS));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"extra", "missingPayload", "payloadType", "version", "uuid"})
    void invalidCatalogRequestsProduceErrorsWithoutStoppingServer(String kind) throws Exception {
        Message request = Protocol.request(MessageType.CATALOG_REQUEST, new JSONObject());
        JSONObject root = new JSONObject(new String(Protocol.serialize(request), StandardCharsets.UTF_8));
        String code = switch (kind) {
            case "extra" -> { root.getJSONObject("payload").put("characterName", "Batman"); yield "INVALID_FIELD"; }
            case "missingPayload" -> { root.remove("payload"); yield "MISSING_FIELD"; }
            case "payloadType" -> { root.put("payload", "text"); yield "INVALID_FIELD"; }
            case "version" -> { root.getJSONObject("header").put("version", "9.0"); yield "UNSUPPORTED_VERSION"; }
            case "uuid" -> { root.getJSONObject("header").put("requestId", "bad"); yield "INVALID_FIELD"; }
            default -> throw new AssertionError();
        };
        byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(2000); socket.send(new DatagramPacket(bytes, bytes.length, new InetSocketAddress("127.0.0.1", server.port())));
            DatagramPacket packet = new DatagramPacket(new byte[1025], 1025); socket.receive(packet);
            Message error = Protocol.deserialize(Arrays.copyOf(packet.getData(), packet.getLength()));
            assertEquals(MessageType.ERROR, error.type()); assertEquals(code, error.payload().getString("code"));
            if (!kind.equals("uuid")) { assertEquals(request.requestId(), error.requestId()); }
        }
        try (UdpImageClient client = client()) { assertEquals(EXPECTED, client.catalog().get(3, TimeUnit.SECONDS)); }
    }

    @Test void unavailableCatalogCanBeRetriedAndManualImageSearchStillWorks() throws Exception {
        int port = server.port(); server.close();
        try (UdpImageClient client = new UdpImageClient("127.0.0.1", port, Duration.ofMillis(120), 2)) {
            ExecutionException ex = assertThrows(ExecutionException.class, () -> client.catalog().get(2, TimeUnit.SECONDS));
            assertTrue(ex.getCause().getMessage().contains("2 intentos"));
            server = new UdpImageServer(new InetSocketAddress("127.0.0.1", port), catalog); server.start();
            assertNotNull(client.search("Tony Stark").get(3, TimeUnit.SECONDS));
            assertEquals(EXPECTED, client.catalog().get(2, TimeUnit.SECONDS));
        }
    }

    @FunctionalInterface interface Script { void run(Peer peer) throws Exception; }
    record Request(Message message, InetSocketAddress remote) { }
    private static final class Peer implements AutoCloseable {
        final DatagramSocket socket;
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final Future<?> task;
        Peer(Script script) throws Exception {
            socket = new DatagramSocket(new InetSocketAddress("127.0.0.1", 0)); socket.setSoTimeout(3000);
            task = worker.submit(() -> { try { script.run(this); } catch (Exception ex) { throw new RuntimeException(ex); } });
        }
        Request request() throws Exception {
            DatagramPacket packet = new DatagramPacket(new byte[1025], 1025); socket.receive(packet);
            return new Request(Protocol.deserialize(Arrays.copyOf(packet.getData(), packet.getLength())), (InetSocketAddress) packet.getSocketAddress());
        }
        void send(Request request, byte[] bytes) throws Exception { socket.send(new DatagramPacket(bytes, bytes.length, request.remote())); }
        void names(Request request, String... names) throws Exception {
            send(request, Protocol.serialize(Protocol.response(request.message(), MessageType.CATALOG_RESPONSE,
                    new JSONObject().put("characters", new JSONArray(List.of(names))))));
        }
        UdpImageClient client() { return new UdpImageClient("127.0.0.1", socket.getLocalPort(), Duration.ofMillis(200), 2); }
        @Override public void close() throws Exception {
            try { task.get(4, TimeUnit.SECONDS); }
            finally { socket.close(); worker.shutdownNow(); assertTrue(worker.awaitTermination(2, TimeUnit.SECONDS)); }
        }
    }

    @Test void retriesUseFreshIdsAndIgnoreWrongEndpointAndStaleCatalogResponses() throws Exception {
        List<UUID> ids = new CopyOnWriteArrayList<>();
        try (Peer peer = new Peer(fake -> {
            Request first = fake.request(); ids.add(first.message().requestId());
            Request second = fake.request(); ids.add(second.message().requestId());
            try (DatagramSocket other = new DatagramSocket()) {
                byte[] bad = "{".getBytes(StandardCharsets.UTF_8); other.send(new DatagramPacket(bad, bad.length, second.remote()));
            }
            fake.send(second, Protocol.serialize(Protocol.response(first.message(), MessageType.CATALOG_RESPONSE,
                    new JSONObject().put("characters", new JSONArray().put("Antiguo")))));
            fake.names(second, "Zeta", "Águila");
        }); UdpImageClient client = peer.client()) {
            assertEquals(List.of("Águila", "Zeta"), client.catalog().get(3, TimeUnit.SECONDS));
            assertEquals(2, ids.size()); assertNotEquals(ids.getFirst(), ids.getLast());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"missing", "extra", "wrongType", "empty", "null", "blank", "duplicate", "unexpected", "oversized"})
    void malformedResponsesDoNotDisableFollowingImageSearch(String kind) throws Exception {
        try (Peer peer = new Peer(fake -> {
            Request request = fake.request(); JSONObject payload = new JSONObject().put("characters", new JSONArray().put("Batman"));
            MessageType type = MessageType.CATALOG_RESPONSE;
            switch (kind) {
                case "missing" -> payload.remove("characters");
                case "extra" -> payload.put("aliases", new JSONArray().put("Bruce Wayne"));
                case "wrongType" -> payload.put("characters", "Batman");
                case "empty" -> payload.put("characters", new JSONArray());
                case "null" -> payload.put("characters", new JSONArray().put(JSONObject.NULL));
                case "blank" -> payload.put("characters", new JSONArray().put(" "));
                case "duplicate" -> payload.put("characters", new JSONArray().put("Batman").put(" BÁTMAN "));
                case "unexpected" -> type = MessageType.IMAGE_RESPONSE;
                case "oversized" -> { fake.send(request, new byte[1025]); }
                default -> throw new AssertionError();
            }
            if (!kind.equals("oversized")) { fake.send(request, Protocol.serialize(Protocol.response(request.message(), type, payload))); }
            Request imageRequest = fake.request(); assertEquals(MessageType.IMAGE_REQUEST, imageRequest.message().type());
            byte[] image = catalog.images().bytes("batman.jpg"); UUID transfer = UUID.randomUUID();
            var parts = UdpFragments.fragment(image, imageRequest.message().requestId(), transfer);
            fake.send(imageRequest, Protocol.serialize(Protocol.response(imageRequest.message(), MessageType.IMAGE_RESPONSE, new JSONObject()
                    .put("transferId", transfer.toString()).put("totalChunks", parts.size()).put("imageMimeType", "image/jpeg").put("imageBytes", image.length))));
            for (byte[] part : parts) { fake.send(imageRequest, part); }
        }); UdpImageClient client = peer.client()) {
            assertThrows(ExecutionException.class, () -> client.catalog().get(2, TimeUnit.SECONDS));
            assertNotNull(client.search("Batman").get(3, TimeUnit.SECONDS));
        }
    }

    @Test void catalogAndImageRequestsCannotOverlapAndCloseCancelsPendingCatalog() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        try (Peer peer = new Peer(fake -> { fake.request(); received.countDown(); }); UdpImageClient client = peer.client()) {
            var catalogRequest = client.catalog(); assertTrue(received.await(2, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> client.search("Batman").get(1, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> client.catalog().get(1, TimeUnit.SECONDS));
            client.closeAsync().get(1, TimeUnit.SECONDS);
            assertThrows(ExecutionException.class, () -> catalogRequest.get(1, TimeUnit.SECONDS));
        }
    }

    @Test void serverRejectsCatalogThatCannotFitOneDatagram(@TempDir Path temporary) throws Exception {
        Files.createDirectories(temporary.resolve("data")); Files.createDirectories(temporary.resolve("img"));
        JSONObject source = new JSONObject(Files.readString(Path.of("../data/characters.json"), StandardCharsets.UTF_8));
        JSONObject first = source.getJSONArray("characters").getJSONObject(0); JSONArray many = new JSONArray();
        for (int i = 0; i < 30; i++) {
            String name = "Personaje " + i + " " + "x".repeat(40);
            JSONObject entry = new JSONObject(first.toString()).put("id", "personaje-" + i).put("name", name).put("aliases", new JSONArray().put(name));
            many.put(entry);
        }
        Files.writeString(temporary.resolve("data/characters.json"), new JSONObject().put("characters", many).toString(), StandardCharsets.UTF_8);
        for (String file : List.of("darth-vader.jpg", "victory.jpg", "defeat.jpg")) {
            Files.copy(Path.of("../img").resolve(file), temporary.resolve("img").resolve(file));
        }
        try (UdpImageServer large = new UdpImageServer(new InetSocketAddress("127.0.0.1", 0), CharacterCatalog.load(temporary))) {
            large.start();
            try (UdpImageClient client = new UdpImageClient("127.0.0.1", large.port())) {
                ExecutionException ex = assertThrows(ExecutionException.class, () -> client.catalog().get(3, TimeUnit.SECONDS));
                assertEquals(ErrorCode.INVALID_MESSAGE, ((ProtocolException) ex.getCause()).code());
            }
        }
    }
}
