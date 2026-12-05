package ec.edu.uide.moviechallenge.common;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;
import static org.junit.jupiter.api.Assertions.*;

class TcpTransportTest {
    private Message message() throws Exception {
        return Protocol.request(MessageType.GUESS, new JSONObject().put("answer", "Corazón"));
    }

    private byte[] frame() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        TcpTransport.write(new DataOutputStream(buffer), message());
        return buffer.toByteArray();
    }

    @Test void lengthIsBigEndianAndCountsUtf8Bytes() throws Exception {
        byte[] frame = frame();
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(frame));
        assertEquals(frame.length - 4, input.readInt());
        assertEquals("Corazón", Protocol.deserialize(input.readAllBytes()).payload().getString("answer"));
    }

    @Test void partialReadsAndConsecutiveFrames() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(buffer);
        Message first = message(); Message second = message();
        TcpTransport.write(output, first); TcpTransport.write(output, second);
        InputStream slow = new FilterInputStream(new ByteArrayInputStream(buffer.toByteArray())) {
            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                return super.read(bytes, offset, Math.min(1, length));
            }
        };
        DataInputStream input = new DataInputStream(slow);
        assertEquals(first.requestId(), TcpTransport.read(input).requestId());
        assertEquals(second.requestId(), TcpTransport.read(input).requestId());
        assertNull(TcpTransport.read(input));
    }

    @ParameterizedTest @ValueSource(ints = {-1, 0, 5242881, Integer.MAX_VALUE})
    void rejectsInvalidLengths(int length) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeInt(length);
        assertThrows(IOException.class, () -> TcpTransport.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))));
    }

    @Test void everyTruncationIsDetectedAndEmptyIsCleanEof() throws Exception {
        byte[] bytes = frame();
        assertNull(TcpTransport.read(new DataInputStream(new ByteArrayInputStream(new byte[0]))));
        for (int size = 1; size < bytes.length; size++) {
            byte[] truncated = Arrays.copyOf(bytes, size);
            assertThrows(EOFException.class, () -> TcpTransport.read(
                    new DataInputStream(new ByteArrayInputStream(truncated))));
        }
    }

    @Test void malformedJsonFrame() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(1); out.write("{".getBytes(StandardCharsets.UTF_8));
        assertThrows(ProtocolException.class, () -> TcpTransport.read(new DataInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))));
    }

    @Test void ioExceptionsPropagate() {
        DataInputStream input = new DataInputStream(new InputStream() {
            @Override public int read() throws IOException { throw new IOException("read failed"); }
        });
        assertEquals("read failed", assertThrows(IOException.class, () -> TcpTransport.read(input)).getMessage());
        DataOutputStream output = new DataOutputStream(new OutputStream() {
            @Override public void write(int value) throws IOException { throw new IOException("write failed"); }
        });
        assertThrows(IOException.class, () -> TcpTransport.write(output, message()));
    }

    @Test void concurrentWritersKeepFramesIntact() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(buffer);
        Set<UUID> expected = new HashSet<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                Message message = message(); expected.add(message.requestId());
                jobs.add(executor.submit(() -> {
                    try { TcpTransport.write(output, message); }
                    catch (Exception ex) { throw new RuntimeException(ex); }
                }));
            }
            for (Future<?> job : jobs) { job.get(); }
        }
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(buffer.toByteArray()));
        Set<UUID> actual = new HashSet<>();
        Message next;
        while ((next = TcpTransport.read(input)) != null) { assertTrue(actual.add(next.requestId())); }
        assertEquals(expected, actual);
    }
}
