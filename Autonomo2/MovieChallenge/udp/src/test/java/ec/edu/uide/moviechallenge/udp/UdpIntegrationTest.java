package ec.edu.uide.moviechallenge.udp;

import java.io.IOException;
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
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.protocol.ProtocolException;
import ec.edu.uide.moviechallenge.common.transport.*;
import ec.edu.uide.moviechallenge.udp.client.*;
import static org.junit.jupiter.api.Assertions.*;

class UdpIntegrationTest {
    static CharacterCatalog catalog;
    UdpImageServer server;
    @BeforeAll static void load() throws Exception { catalog = CharacterCatalog.load(Path.of("..")); }
    @BeforeEach void start() throws Exception {
        server = new UdpImageServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), catalog); server.start();
    }
    @AfterEach void close() { server.close(); }
    private UdpImageClient client() { return new UdpImageClient("localhost", server.port()); }
    private InetSocketAddress endpoint() { return new InetSocketAddress(InetAddress.getLoopbackAddress(), server.port()); }

    @ParameterizedTest @ValueSource(strings = {"Darth Vader", "Harry Potter", "Jack Sparrow", "Iron Man", "Batman", "Shrek"})
    void eachCharacterReturnsItsOwnImageAndMeasuredStatistics(String name) throws Exception {
        try (UdpImageClient client = client()) {
            TransferResult result = client.search(name).get(4, TimeUnit.SECONDS);
            MovieCharacter character = catalog.findByAnswer(name).orElseThrow();
            var expected = catalog.images().bufferedImage(character.image());
            assertEquals("JPEG", result.format()); assertEquals(400, result.image().getWidth()); assertEquals(400, result.image().getHeight());
            assertEquals(expected.getRGB(100, 100), result.image().getRGB(100, 100));
            assertEquals(catalog.images().bytes(character.image()).length, result.imageBytes());
            assertEquals(result.expectedFragments(), result.uniqueFragments()); assertTrue(result.uniqueFragments() > 1);
            assertTrue(result.networkPayloadBytes() > result.imageBytes()); assertTrue(result.elapsedMillis() >= 0);
            assertTrue(result.attempts() >= 1 && result.attempts() <= 3);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"ANAKIN SKYWALKER", "  capitan   JACK sparrow  ", "TONY STARK", "brúce wayne"})
    void aliasesAccentsAndWhitespaceAreRecognized(String name) throws Exception {
        try (UdpImageClient client = client()) { assertNotNull(client.search(name).get(4, TimeUnit.SECONDS).image()); }
    }

    @Test void unknownCharacterAndInvalidLocalInputDoNotBreakRepeatedSearches() throws Exception {
        try (UdpImageClient client = client()) {
            ExecutionException unknown = assertThrows(ExecutionException.class, () -> client.search("Superman").get(3, TimeUnit.SECONDS));
            assertInstanceOf(ProtocolException.class, unknown.getCause());
            assertEquals(ErrorCode.CHARACTER_NOT_FOUND, ((ProtocolException) unknown.getCause()).code());
            for (String invalid : List.of("", "  ", "x".repeat(101), "A\u0000B")) {
                assertThrows(ExecutionException.class, () -> client.search(invalid).get(1, TimeUnit.SECONDS));
            }
            assertNotNull(client.search("Shrek").get(4, TimeUnit.SECONDS).image());
            assertNotNull(client.search("Batman").get(4, TimeUnit.SECONDS).image());
        }
    }

    @Test void differentClientsCanSearchConcurrently() throws Exception {
        try (UdpImageClient first = client(); UdpImageClient second = client(); UdpImageClient third = client()) {
            var one = first.search("Batman"); var two = second.search("Harry Potter"); var three = third.search("Iron Man");
            assertEquals(catalog.images().bytes("batman.jpg").length, one.get(4, TimeUnit.SECONDS).imageBytes());
            assertEquals(catalog.images().bytes("harry-potter.jpg").length, two.get(4, TimeUnit.SECONDS).imageBytes());
            assertEquals(catalog.images().bytes("iron-man.jpg").length, three.get(4, TimeUnit.SECONDS).imageBytes());
        }
    }

    @ParameterizedTest @ValueSource(strings = {"json", "utf8", "empty", "oversized", "version", "command", "missing", "field", "name"})
    void invalidRequestsReturnStructuredErrorsAndServerStaysAvailable(String kind) throws Exception {
        Message valid = Protocol.request(MessageType.IMAGE_REQUEST, new JSONObject().put("characterName", "Batman"));
        JSONObject root = new JSONObject(new String(Protocol.serialize(valid), StandardCharsets.UTF_8));
        byte[] request; String code;
        switch (kind) {
            case "json" -> { request = "{".getBytes(StandardCharsets.UTF_8); code = "INVALID_JSON"; }
            case "utf8" -> { request = new byte[] {(byte) 0xc3, 0x28}; code = "INVALID_JSON"; }
            case "empty" -> { request = new byte[0]; code = "INVALID_MESSAGE"; }
            case "oversized" -> { request = new byte[1025]; code = "INVALID_MESSAGE"; }
            case "version" -> { root.getJSONObject("header").put("version", "9.0"); request = root.toString().getBytes(StandardCharsets.UTF_8); code = "UNSUPPORTED_VERSION"; }
            case "command" -> { root.getJSONObject("header").put("type", "dance"); request = root.toString().getBytes(StandardCharsets.UTF_8); code = "UNKNOWN_COMMAND"; }
            case "missing" -> { root.put("payload", new JSONObject()); request = root.toString().getBytes(StandardCharsets.UTF_8); code = "MISSING_FIELD"; }
            case "field" -> { root.getJSONObject("payload").put("characterName", 1); request = root.toString().getBytes(StandardCharsets.UTF_8); code = "INVALID_FIELD"; }
            case "name" -> { root.getJSONObject("payload").put("characterName", " "); request = root.toString().getBytes(StandardCharsets.UTF_8); code = "INVALID_FIELD"; }
            default -> throw new AssertionError();
        }
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(2000); socket.send(new DatagramPacket(request, request.length, endpoint()));
            DatagramPacket reply = new DatagramPacket(new byte[1025], 1025); socket.receive(reply);
            assertTrue(reply.getLength() <= 1024);
            Message error = Protocol.deserialize(Arrays.copyOf(reply.getData(), reply.getLength()));
            assertEquals(MessageType.ERROR, error.type()); assertEquals(code, error.payload().getString("code"));
            if (Set.of("version", "command", "missing", "field", "name").contains(kind)) { assertEquals(valid.requestId(), error.requestId()); }
        }
        try (UdpImageClient client = client()) { assertNotNull(client.search("Batman").get(4, TimeUnit.SECONDS)); }
    }

    @Test void realDatagramsAreJsonBoundedCorrelatedAndReassemble() throws Exception {
        Message request = Protocol.request(MessageType.IMAGE_REQUEST, new JSONObject().put("characterName", "Batman"));
        byte[] bytes = Protocol.serialize(request); UdpReassembler reassembler = new UdpReassembler();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setReceiveBufferSize(1024 * 1024); socket.setSoTimeout(2000);
            socket.send(new DatagramPacket(bytes, bytes.length, endpoint())); Optional<byte[]> complete = Optional.empty(); boolean metadata = false;
            while (complete.isEmpty() || !metadata) {
                DatagramPacket packet = new DatagramPacket(new byte[1025], 1025); socket.receive(packet);
                assertTrue(packet.getLength() <= 1024); byte[] data = Arrays.copyOf(packet.getData(), packet.getLength());
                Message message = Protocol.deserialize(data); assertEquals(request.requestId(), message.requestId());
                if (message.type() == MessageType.IMAGE_RESPONSE) { metadata = true; }
                else { assertEquals(MessageType.IMAGE_CHUNK, message.type()); complete = reassembler.accept(endpoint(), data); }
            }
            assertArrayEquals(catalog.images().bytes("batman.jpg"), complete.orElseThrow());
        }
    }

    @Test void unavailableServerTimesOutAndClosingCancelsPendingSearch() throws Exception {
        int port = server.port(); server.close();
        try (UdpImageClient client = new UdpImageClient("localhost", port, Duration.ofMillis(120), 2)) {
            ExecutionException ex = assertThrows(ExecutionException.class, () -> client.search("Batman").get(2, TimeUnit.SECONDS));
            assertTrue(ex.getCause().getMessage().contains("2 intentos"));
            var pending = client.search("Batman"); client.closeAsync().get(1, TimeUnit.SECONDS);
            assertThrows(ExecutionException.class, () -> pending.get(1, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> client.search("Batman").get(1, TimeUnit.SECONDS));
        }
    }

    @Test void tcpAndUdpCanBindTheSameNumericPort() throws Exception {
        try (ServerSocket tcp = new ServerSocket(0); UdpImageServer udp = new UdpImageServer(new InetSocketAddress(tcp.getLocalPort()), catalog)) {
            udp.start();
            try (UdpImageClient client = new UdpImageClient("localhost", tcp.getLocalPort()); Socket connection = new Socket("localhost", tcp.getLocalPort());
                 Socket accepted = tcp.accept()) {
                assertTrue(connection.isConnected()); assertNotNull(client.search("Batman").get(4, TimeUnit.SECONDS));
            }
        }
    }
}
