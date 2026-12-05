package ec.edu.uide.moviechallenge.common.transport;

import java.io.IOException;
import java.util.*;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import ec.edu.uide.moviechallenge.common.protocol.*;

public final class UdpFragments {
    public static final int MAX_DATAGRAM_BYTES = 1024;
    // Se reserva el tamaño de los índices más largos permitidos, sin estimar a ojo.
    public static final int DATA_CHARS = calculateCapacity();

    private UdpFragments() { }

    private static int calculateCapacity() {
        try {
            UUID id = new UUID(0, 0);
            Message sample = chunk(id, id, Protocol.MAX_CHUNKS - 1, Protocol.MAX_CHUNKS, "A");
            return MAX_DATAGRAM_BYTES - Protocol.serialize(sample).length + 1;
        } catch (ProtocolException ex) { throw new ExceptionInInitializerError(ex); }
    }

    static Message chunk(UUID requestId, UUID transferId, int index, int total, String data)
            throws ProtocolException {
        return Protocol.create(MessageType.IMAGE_CHUNK, requestId, new JSONObject()
                .put("transferId", transferId.toString()).put("chunkIndex", index)
                .put("totalChunks", total).put("data", data));
    }

    public static List<byte[]> fragment(byte[] image, UUID requestId, UUID transferId)
            throws IOException, ProtocolException {
        String base64 = ImageUtils.encode(image);
        int total = (base64.length() + DATA_CHARS - 1) / DATA_CHARS;
        if (total > Protocol.MAX_CHUNKS) { throw new IOException("Demasiados fragmentos."); }
        List<byte[]> datagrams = new ArrayList<>(total);
        for (int index = 0; index < total; index++) {
            int start = index * DATA_CHARS;
            String data = base64.substring(start, Math.min(start + DATA_CHARS, base64.length()));
            byte[] datagram = Protocol.serialize(chunk(requestId, transferId, index, total, data));
            if (datagram.length > MAX_DATAGRAM_BYTES) { throw new IOException("Datagrama demasiado grande."); }
            datagrams.add(datagram);
        }
        return List.copyOf(datagrams);
    }
}
