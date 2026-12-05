package ec.edu.uide.moviechallenge.udp;

import java.io.IOException;
import java.net.*;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.catalog.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.protocol.ProtocolException;
import ec.edu.uide.moviechallenge.common.transport.UdpFragments;

/** Peticiones independientes, un receptor y un trabajador con cola acotada; no hay sesiones. */
public final class UdpImageServer implements AutoCloseable {
    private final InetSocketAddress address;
    private final CharacterCatalog catalog;
    private final Map<String, byte[]> images;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16), new ThreadPoolExecutor.AbortPolicy());
    private final CountDownLatch stopped = new CountDownLatch(1);
    private DatagramSocket socket;
    private Thread receiver;
    private volatile boolean closed;

    public UdpImageServer(InetSocketAddress address, CharacterCatalog catalog) throws IOException {
        this.address = address; this.catalog = catalog;
        Map<String, byte[]> loaded = new HashMap<>();
        for (MovieCharacter character : catalog.characters()) {
            byte[] image = catalog.images().bytes(character.image());
            if (image.length < 2 || (image[0] & 255) != 255 || (image[1] & 255) != 216) {
                throw new IOException("El servidor UDP requiere imágenes JPEG.");
            }
            loaded.put(character.id(), image);
        }
        images = Map.copyOf(loaded);
    }

    public synchronized void start() throws SocketException {
        if (closed || socket != null) { throw new IllegalStateException("Servidor UDP ya iniciado o cerrado."); }
        DatagramSocket created = new DatagramSocket(null);
        try { created.setReceiveBufferSize(256 * 1024); created.bind(address); }
        catch (SocketException ex) { created.close(); throw ex; }
        socket = created;
        receiver = new Thread(this::receive, "udp-servidor-receptor"); receiver.start();
        System.out.println("Servidor UDP disponible en puerto " + socket.getLocalPort() + ". Catálogo e imágenes validados.");
    }
    public synchronized int port() { return socket.getLocalPort(); }
    public void awaitClosed() throws InterruptedException { stopped.await(); }

    private void receive() {
        while (!closed) {
            byte[] buffer = new byte[UdpFragments.MAX_DATAGRAM_BYTES + 1];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
                InetSocketAddress remote = (InetSocketAddress) packet.getSocketAddress();
                byte[] bytes = Arrays.copyOf(packet.getData(), packet.getLength());
                try { worker.execute(() -> process(remote, bytes)); }
                catch (RejectedExecutionException ex) {
                    UUID id = UUID.randomUUID();
                    try { if (bytes.length <= 1024) { id = Protocol.deserialize(bytes).requestId(); } }
                    catch (ProtocolException invalid) { if (invalid.requestId() != null) { id = invalid.requestId(); } }
                    sendError(remote, id, ErrorCode.INVALID_STATE, "Servidor ocupado. Intente nuevamente.");
                }
            } catch (IOException ex) {
                if (!closed) { System.err.println("Error de recepción UDP: " + ex.getMessage()); close(); }
                break;
            }
        }
    }

    private void process(InetSocketAddress remote, byte[] bytes) {
        UUID requestId = UUID.randomUUID();
        try {
            if (bytes.length == 0 || bytes.length > UdpFragments.MAX_DATAGRAM_BYTES) {
                throw new ProtocolException(ErrorCode.INVALID_MESSAGE, "El datagrama debe ocupar entre 1 y 1024 bytes.");
            }
            Message request = Protocol.deserialize(bytes); requestId = request.requestId();
            if (request.type() == MessageType.CATALOG_REQUEST) {
                if (!request.payload().isEmpty()) {
                    throw new ProtocolException(ErrorCode.INVALID_FIELD, "catalog_request debe llevar un payload vacío.");
                }
                List<String> names = new ArrayList<>(catalog.characters().stream().map(MovieCharacter::name).toList());
                names.sort(Collator.getInstance(Locale.forLanguageTag("es")));
                // Solo nombres canónicos: no se publican pistas, alias ni imágenes en esta consulta.
                byte[] response = Protocol.serialize(Protocol.response(request, MessageType.CATALOG_RESPONSE,
                        new JSONObject().put("characters", new org.json.JSONArray(names))));
                if (response.length > UdpFragments.MAX_DATAGRAM_BYTES) {
                    throw new ProtocolException(ErrorCode.INVALID_MESSAGE, "El catálogo supera el límite de 1024 bytes.");
                }
                send(remote, response); return;
            }
            if (request.type() != MessageType.IMAGE_REQUEST) {
                throw new ProtocolException(ErrorCode.UNKNOWN_COMMAND, "UDP solo admite image_request y catalog_request.");
            }
            String name = Protocol.required(request.payload(), "characterName", String.class);
            if (name.codePointCount(0, name.length()) > 100 || AnswerNormalizer.normalize(name).isEmpty()
                    || name.codePoints().anyMatch(c -> Character.isISOControl(c) && !Character.isWhitespace(c))) {
                throw new ProtocolException(ErrorCode.INVALID_FIELD, "Escriba un nombre de personaje válido, de hasta 100 caracteres.");
            }
            MovieCharacter character = catalog.findByAnswer(name).orElseThrow(() ->
                    new ProtocolException(ErrorCode.CHARACTER_NOT_FOUND, "No se encontró el personaje solicitado."));
            byte[] image = images.get(character.id()); UUID transferId = UUID.randomUUID();
            List<byte[]> fragments = UdpFragments.fragment(image, requestId, transferId);
            Message metadata = Protocol.response(request, MessageType.IMAGE_RESPONSE, new JSONObject()
                    .put("transferId", transferId.toString()).put("totalChunks", fragments.size())
                    .put("imageMimeType", "image/jpeg").put("imageBytes", image.length));
            send(remote, Protocol.serialize(metadata));
            int sent = 0;
            for (byte[] fragment : fragments) {
                if (closed || Thread.currentThread().isInterrupted()) { return; }
                send(remote, fragment);
                // Pausa por lotes: Windows puede redondear pausas muy pequeñas a varios milisegundos.
                // Reduce ráfagas, pero no implementa control de congestión ni garantiza entrega.
                if (++sent % 8 == 0) { LockSupport.parkNanos(1_000_000); }
            }
            System.out.println("Imagen UDP enviada: " + image.length + " bytes, " + fragments.size() + " fragmentos a " + remote);
        } catch (ProtocolException ex) {
            sendError(remote, ex.requestId() == null ? requestId : ex.requestId(), ex.code(), ex.getMessage());
        } catch (IOException ex) {
            if (!closed) { System.err.println("No se pudo completar un envío UDP: " + ex.getMessage()); }
        } catch (RuntimeException ex) {
            System.err.println("Error interno UDP: " + ex.getClass().getSimpleName());
            sendError(remote, requestId, ErrorCode.INTERNAL_ERROR, "No se pudo procesar la solicitud.");
        }
    }

    private void send(InetSocketAddress remote, byte[] bytes) throws IOException {
        if (bytes.length > UdpFragments.MAX_DATAGRAM_BYTES) { throw new IOException("Datagrama de salida demasiado grande."); }
        socket.send(new DatagramPacket(bytes, bytes.length, remote));
    }
    private void sendError(InetSocketAddress remote, UUID id, ErrorCode code, String text) {
        try { send(remote, Protocol.serialize(Protocol.error(id, code, text))); }
        catch (IOException | ProtocolException ex) { if (!closed) { System.err.println("No se pudo enviar un error UDP."); } }
    }
    @Override public void close() {
        synchronized (this) { if (closed) { return; } closed = true; if (socket != null) { socket.close(); } }
        worker.shutdownNow();
        try {
            if (!worker.awaitTermination(3, TimeUnit.SECONDS)) { System.err.println("Hay un envío UDP terminando."); }
            if (receiver != null && receiver != Thread.currentThread()) { receiver.join(3000); }
        } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        System.out.println("Servidor UDP detenido."); stopped.countDown();
    }
}
