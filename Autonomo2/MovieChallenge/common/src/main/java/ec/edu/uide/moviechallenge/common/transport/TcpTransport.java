package ec.edu.uide.moviechallenge.common.transport;

import java.io.*;
import ec.edu.uide.moviechallenge.common.protocol.*;

public final class TcpTransport {
    private TcpTransport() { }

    /** Todos los escritores de una conexión deben compartir el mismo stream. */
    public static void write(DataOutputStream output, Message message)
            throws IOException, ProtocolException {
        byte[] bytes = Protocol.serialize(message);
        synchronized (output) {
            output.writeInt(bytes.length); // DataOutputStream utiliza big-endian.
            output.write(bytes);
            output.flush();
        }
    }

    /** null significa EOF limpio; EOFException significa una trama incompleta. */
    public static Message read(DataInputStream input) throws IOException, ProtocolException {
        int first = input.read();
        if (first == -1) { return null; }
        byte[] remaining = new byte[3];
        input.readFully(remaining);
        int length = (first << 24) | ((remaining[0] & 255) << 16)
                | ((remaining[1] & 255) << 8) | (remaining[2] & 255);
        if (length < 1 || length > Protocol.MAX_MESSAGE_BYTES) {
            throw new IOException("Longitud TCP inválida: " + length);
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return Protocol.deserialize(bytes);
    }
}
