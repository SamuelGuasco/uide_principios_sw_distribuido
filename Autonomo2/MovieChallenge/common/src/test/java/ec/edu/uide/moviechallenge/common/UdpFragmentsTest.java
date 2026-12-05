package ec.edu.uide.moviechallenge.common;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.*;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import static org.junit.jupiter.api.Assertions.*;

class UdpFragmentsTest {
    private final InetSocketAddress remote = new InetSocketAddress("127.0.0.1", 8080);

    private List<byte[]> fragments(byte[] image) throws Exception {
        return UdpFragments.fragment(image, UUID.randomUUID(), UUID.randomUUID());
    }

    private byte[] mutate(byte[] datagram, String field, Object value) {
        JSONObject root = new JSONObject(new String(datagram, StandardCharsets.UTF_8));
        root.getJSONObject("payload").put(field, value);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test void outOfOrderAndDuplicatesRoundTrip() throws Exception {
        byte[] image = ImageUtilsTest.image("png", 45);
        List<byte[]> parts = new ArrayList<>(fragments(image));
        assertTrue(parts.size() > 2);
        Collections.reverse(parts);
        UdpReassembler receiver = new UdpReassembler();
        assertTrue(receiver.accept(remote, parts.getFirst()).isEmpty());
        assertTrue(receiver.accept(remote, parts.getFirst()).isEmpty());
        for (int i = 1; i < parts.size() - 1; i++) {
            assertTrue(receiver.accept(remote, parts.get(i)).isEmpty());
        }
        assertArrayEquals(image, receiver.accept(remote, parts.getLast()).orElseThrow());
        assertEquals(0, receiver.pendingTransfers());
    }

    @ParameterizedTest @ValueSource(ints = {1, 10, 20, 50, 100})
    void countsAndDatagramLimits(int size) throws Exception {
        byte[] image = ImageUtilsTest.image("png", size);
        List<byte[]> parts = fragments(image);
        String base64 = ImageUtils.encode(image);
        assertEquals((base64.length() + UdpFragments.DATA_CHARS - 1) / UdpFragments.DATA_CHARS, parts.size());
        StringBuilder restored = new StringBuilder();
        UUID requestId = Protocol.deserialize(parts.getFirst()).requestId();
        for (int i = 0; i < parts.size(); i++) {
            byte[] datagram = parts.get(i);
            assertTrue(datagram.length <= 1024);
            Message message = Protocol.deserialize(datagram);
            assertEquals(requestId, message.requestId());
            assertEquals(i, message.payload().getInt("chunkIndex"));
            assertEquals(parts.size(), message.payload().getInt("totalChunks"));
            restored.append(message.payload().getString("data"));
        }
        assertEquals(base64, restored.toString());
    }

    @Test void boundariesAroundSegmentCapacity() throws Exception {
        byte[] small = ImageUtilsTest.image("png", 1);
        // Base64 crece de cuatro en cuatro: se prueban ambos lados de diez fronteras.
        for (int multiplier = 1; multiplier <= 10; multiplier++) {
            int boundaryBytes = UdpFragments.DATA_CHARS * multiplier / 4 * 3;
            for (int delta = -3; delta <= 3; delta++) {
                byte[] image = Arrays.copyOf(small, boundaryBytes + delta);
                List<byte[]> parts = fragments(image);
                int chars = ImageUtils.encode(image).length();
                assertEquals((chars + UdpFragments.DATA_CHARS - 1) / UdpFragments.DATA_CHARS, parts.size());
                UdpReassembler receiver = new UdpReassembler();
                Optional<byte[]> result = Optional.empty();
                for (byte[] part : parts) { result = receiver.accept(remote, part); }
                assertArrayEquals(image, result.orElseThrow());
            }
        }
    }

    @Test void missingFragmentStaysIncomplete() throws Exception {
        List<byte[]> parts = fragments(ImageUtilsTest.image("png", 30));
        UdpReassembler receiver = new UdpReassembler();
        for (int i = 1; i < parts.size(); i++) { assertTrue(receiver.accept(remote, parts.get(i)).isEmpty()); }
        assertEquals(1, receiver.pendingTransfers());
    }

    @Test void endpointIsolationIncludesAddressAndPort() throws Exception {
        List<byte[]> parts = fragments(ImageUtilsTest.image("png", 25));
        List<InetSocketAddress> remotes = List.of(remote,
                new InetSocketAddress("127.0.0.1", 8081), new InetSocketAddress("127.0.0.2", 8080));
        UdpReassembler receiver = new UdpReassembler();
        for (InetSocketAddress endpoint : remotes) { receiver.accept(endpoint, parts.getFirst()); }
        assertEquals(3, receiver.pendingTransfers());
        for (int i = 1; i < parts.size(); i++) { receiver.accept(remote, parts.get(i)); }
        assertEquals(2, receiver.pendingTransfers());
    }

    @ParameterizedTest @ValueSource(ints = {-1, 4096})
    void invalidIndexes(int index) throws Exception {
        byte[] part = fragments(ImageUtilsTest.image("png", 20)).getFirst();
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                mutate(part, "chunkIndex", index)));
    }

    @ParameterizedTest @ValueSource(ints = {0, -1, 4097})
    void invalidTotals(int total) throws Exception {
        byte[] part = fragments(ImageUtilsTest.image("png", 20)).getFirst();
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                mutate(part, "totalChunks", total)));
    }

    @Test void fragmentFieldsAndTypesAreRequired() throws Exception {
        byte[] part = fragments(ImageUtilsTest.image("png", 20)).getFirst();
        for (String field : List.of("transferId", "chunkIndex", "totalChunks", "data")) {
            JSONObject root = new JSONObject(new String(part, StandardCharsets.UTF_8));
            root.getJSONObject("payload").remove(field);
            byte[] missing = root.toString().getBytes(StandardCharsets.UTF_8);
            assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote, missing));
            assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                    mutate(part, field, JSONObject.NULL)));
        }
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                mutate(part, "chunkIndex", 0.5)));
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                mutate(part, "data", "%%%%")));
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                mutate(part, "transferId", "invalid")));
    }

    @Test void inconsistentMetadataAndConflictingDuplicates() throws Exception {
        List<byte[]> parts = fragments(ImageUtilsTest.image("png", 20));
        byte[] first = parts.getFirst();
        UdpReassembler receiver = new UdpReassembler(); receiver.accept(remote, first);
        JSONObject root = new JSONObject(new String(first, StandardCharsets.UTF_8));
        root.getJSONObject("header").put("requestId", UUID.randomUUID().toString());
        byte[] wrongId = root.toString().getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> receiver.accept(remote, wrongId));
        assertThrows(IOException.class, () -> receiver.accept(remote,
                mutate(first, "totalChunks", parts.size() + 1)));
        assertThrows(IOException.class, () -> receiver.accept(remote, mutate(first, "data", "AAAA")));
    }

    @Test void invalidRequestIdAndDatagramAndMessageType() throws Exception {
        byte[] first = fragments(ImageUtilsTest.image("png", 2)).getFirst();
        JSONObject root = new JSONObject(new String(first, StandardCharsets.UTF_8));
        root.getJSONObject("header").put("requestId", "invalid");
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                root.toString().getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> new UdpReassembler().accept(remote, new byte[1025]));
        assertThrows(IOException.class, () -> new UdpReassembler().accept(remote, new byte[0]));
        assertThrows(IOException.class, () -> new UdpReassembler().accept(
                InetSocketAddress.createUnresolved("example.invalid", 8080), first));
        assertThrows(ProtocolException.class, () -> new UdpReassembler().accept(remote,
                Protocol.serialize(Protocol.request(MessageType.HELLO, new JSONObject()))));
    }

    @Test void boundsNumberAndSizeOfTransfers() throws Exception {
        UdpReassembler receiver = new UdpReassembler();
        for (int i = 0; i < UdpReassembler.MAX_TRANSFERS; i++) {
            receiver.accept(remote, fragments(ImageUtilsTest.image("png", 20)).getFirst());
        }
        assertThrows(IOException.class, () -> receiver.accept(remote,
                fragments(ImageUtilsTest.image("png", 20)).getFirst()));
        UdpReassembler large = new UdpReassembler();
        UUID requestId = UUID.randomUUID(); String transferId = UUID.randomUUID().toString();
        int accepted = ImageUtils.MAX_BASE64_CHARS / UdpFragments.DATA_CHARS;
        for (int index = 0; index <= accepted; index++) {
            byte[] part = Protocol.serialize(Protocol.create(MessageType.IMAGE_CHUNK, requestId,
                    new JSONObject().put("transferId", transferId).put("chunkIndex", index)
                            .put("totalChunks", Protocol.MAX_CHUNKS)
                            .put("data", "A".repeat(UdpFragments.DATA_CHARS))));
            if (index == accepted) { assertThrows(IOException.class, () -> large.accept(remote, part)); }
            else { assertTrue(large.accept(remote, part).isEmpty()); }
        }
        assertEquals(0, large.pendingTransfers());
    }

    @Test void expirationIsFixedAndReleasesIncompleteTransfers() throws Exception {
        MutableClock clock = new MutableClock();
        UdpReassembler receiver = new UdpReassembler(clock);
        byte[] part = fragments(ImageUtilsTest.image("png", 20)).getFirst();
        receiver.accept(remote, part);
        clock.now = clock.now.plusSeconds(29);
        receiver.accept(remote, part); // Un duplicado no reinicia el plazo.
        assertEquals(1, receiver.pendingTransfers());
        clock.now = clock.now.plusSeconds(1);
        assertEquals(1, receiver.expire()); assertEquals(0, receiver.pendingTransfers());
        assertEquals(0, receiver.expire());
        assertTrue(receiver.accept(remote, part).isEmpty());
    }

    @Test void completeInvalidImageIsRejectedAndStateReleased() throws Exception {
        UdpReassembler receiver = new UdpReassembler();
        byte[] part = fragments(ImageUtilsTest.image("png", 1)).getFirst();
        byte[] invalid = mutate(mutate(part, "totalChunks", 1), "data", "AAAA");
        assertThrows(IOException.class, () -> receiver.accept(remote, invalid));
        assertEquals(0, receiver.pendingTransfers());
    }

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-28T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
