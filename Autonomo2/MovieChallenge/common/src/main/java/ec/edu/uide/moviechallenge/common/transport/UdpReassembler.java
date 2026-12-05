package ec.edu.uide.moviechallenge.common.transport;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.*;
import java.util.*;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import ec.edu.uide.moviechallenge.common.protocol.*;

/** Estado acotado por instancia. No abre sockets ni garantiza la entrega UDP. */
public final class UdpReassembler {
    public static final Duration TIMEOUT = Duration.ofSeconds(30);
    public static final int MAX_TRANSFERS = 8;
    private final Clock clock;
    private final Map<Key, Transfer> transfers = new HashMap<>();

    private record Key(InetSocketAddress remote, UUID transferId) { }

    private static final class Transfer {
        final UUID requestId;
        final String[] parts;
        final Instant expiresAt;
        int received;
        int characters;

        Transfer(UUID requestId, int total, Instant now) {
            this.requestId = requestId;
            parts = new String[total];
            expiresAt = now.plus(TIMEOUT);
        }
    }

    public UdpReassembler() { this(Clock.systemUTC()); }
    public UdpReassembler(Clock clock) { this.clock = Objects.requireNonNull(clock); }

    /** Vacío indica transferencia incompleta; el resultado completo contiene bytes validados. */
    public synchronized Optional<byte[]> accept(InetSocketAddress remote, byte[] datagram)
            throws IOException, ProtocolException {
        expire();
        if (remote == null || remote.isUnresolved() || remote.getPort() == 0) {
            throw new IOException("Se requiere dirección y puerto de origen resueltos.");
        }
        if (datagram == null || datagram.length == 0
                || datagram.length > UdpFragments.MAX_DATAGRAM_BYTES) {
            throw new IOException("El datagrama debe ocupar entre 1 y 1024 bytes.");
        }
        Message message = Protocol.deserialize(datagram);
        if (message.type() != MessageType.IMAGE_CHUNK) {
            throw new ProtocolException(ErrorCode.INVALID_MESSAGE, "Se esperaba image_chunk.");
        }
        JSONObject payload = message.payload();
        UUID transferId = Protocol.uuid(payload.getString("transferId"));
        int index = payload.getInt("chunkIndex");
        int total = payload.getInt("totalChunks");
        String data = payload.getString("data");
        if (data.length() > UdpFragments.DATA_CHARS) { throw new IOException("Segmento demasiado largo."); }
        Key key = new Key(remote, transferId);
        Transfer transfer = transfers.get(key);
        if (transfer == null) {
            if (transfers.size() >= MAX_TRANSFERS) { throw new IOException("Límite de transferencias activas."); }
            transfer = new Transfer(message.requestId(), total, clock.instant());
            transfers.put(key, transfer);
        } else if (!transfer.requestId.equals(message.requestId()) || transfer.parts.length != total) {
            throw new IOException("Identificador de solicitud o total inconsistente.");
        }
        if (transfer.parts[index] != null) {
            if (!transfer.parts[index].equals(data)) { throw new IOException("Duplicado con datos diferentes."); }
            return Optional.empty();
        }
        if (transfer.characters + data.length() > ImageUtils.MAX_BASE64_CHARS) {
            transfers.remove(key);
            throw new IOException("Transferencia superior al límite de imagen.");
        }
        transfer.parts[index] = data;
        transfer.characters += data.length();
        transfer.received++;
        if (transfer.received != total) { return Optional.empty(); }
        transfers.remove(key);
        return Optional.of(ImageUtils.decode(String.join("", transfer.parts)));
    }

    /** Plazo fijo desde el primer fragmento; duplicados no prolongan la reserva. */
    public synchronized int expire() {
        int before = transfers.size();
        Instant now = clock.instant();
        transfers.values().removeIf(transfer -> !now.isBefore(transfer.expiresAt));
        return before - transfers.size();
    }

    public synchronized int pendingTransfers() { expire(); return transfers.size(); }
}
