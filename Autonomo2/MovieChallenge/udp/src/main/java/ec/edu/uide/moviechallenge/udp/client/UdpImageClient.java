package ec.edu.uide.moviechallenge.udp.client;

import java.io.*;
import java.net.*;
import java.time.Duration;
import java.text.Collator;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.catalog.AnswerNormalizer;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.protocol.ProtocolException;
import ec.edu.uide.moviechallenge.common.transport.*;

/** Una búsqueda activa por cliente; socket y decodificación viven en un trabajador. */
public final class UdpImageClient implements AutoCloseable {
    public static final Duration ATTEMPT_TIMEOUT = Duration.ofMillis(1500);
    public static final int MAX_ATTEMPTS = 3;
    private final String host;
    private final int port, maxAttempts;
    private final long timeoutNanos;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "udp-cliente-busqueda"); thread.setDaemon(true); return thread;
    });
    private DatagramSocket activeSocket;
    private CompletableFuture<?> active;
    private boolean closed;

    public UdpImageClient(String host, int port) { this(host, port, ATTEMPT_TIMEOUT, MAX_ATTEMPTS); }
    public UdpImageClient(String host, int port, Duration timeout, int attempts) {
        if (host == null || host.isBlank() || port < 1 || port > 65535 || timeout.isNegative() || timeout.isZero()
                || timeout.compareTo(Duration.ofSeconds(10)) > 0 || attempts < 1 || attempts > MAX_ATTEMPTS) {
            throw new IllegalArgumentException("Host, puerto o estrategia UDP inválidos.");
        }
        this.host = host; this.port = port; timeoutNanos = timeout.toNanos(); maxAttempts = attempts;
    }

    public synchronized CompletableFuture<TransferResult> search(String characterName) {
        if (closed) { return CompletableFuture.failedFuture(new IOException("El cliente UDP está cerrado.")); }
        if (active != null && !active.isDone()) { return CompletableFuture.failedFuture(new IOException("Espere a que termine la búsqueda actual.")); }
        if (characterName == null || AnswerNormalizer.normalize(characterName).isEmpty()
                || characterName.codePointCount(0, characterName.length()) > 100
                || characterName.codePoints().anyMatch(c -> Character.isISOControl(c) && !Character.isWhitespace(c))) {
            return CompletableFuture.failedFuture(new ProtocolException(ErrorCode.INVALID_FIELD, "Escriba un nombre de personaje válido, de hasta 100 caracteres."));
        }
        return submit(() -> fetch(characterName), "No se pudo recibir una imagen UDP válida. Revise el servidor y vuelva a buscar.");
    }

    public CompletableFuture<List<String>> catalog() {
        return submit(this::fetchCatalog, "No se pudo obtener el catálogo UDP. Puede seguir buscando por nombre.");
    }

    /** Catálogo e imágenes comparten trabajador y exclusión; nunca hay dos solicitudes activas. */
    private synchronized <T> CompletableFuture<T> submit(Callable<T> operation, String errorText) {
        if (closed) { return CompletableFuture.failedFuture(new IOException("El cliente UDP está cerrado.")); }
        if (active != null && !active.isDone()) { return CompletableFuture.failedFuture(new IOException("Espere a que termine la solicitud actual.")); }
        CompletableFuture<T> result = new CompletableFuture<>(); active = result;
        worker.execute(() -> {
            try { result.complete(operation.call()); }
            catch (ProtocolException ex) { result.completeExceptionally(ex); }
            catch (Exception ex) {
                String text = ex instanceof SocketTimeoutException ? ex.getMessage() : errorText;
                result.completeExceptionally(new IOException(text));
            }
        });
        return result;
    }

    private TransferResult fetch(String name) throws IOException, ProtocolException {
        InetSocketAddress server = new InetSocketAddress(InetAddress.getByName(host), port);
        try (DatagramSocket socket = openSocket()) {
            long started = System.nanoTime(); long[] networkBytes = {0};
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                Message request = sendRequest(socket, server, MessageType.IMAGE_REQUEST, new JSONObject().put("characterName", name));
                long deadline = System.nanoTime() + timeoutNanos;
                UdpReassembler reassembler = new UdpReassembler();
                UUID transferId = null; int total = 0, imageSize = 0;
                boolean metadata = false; byte[] complete = null; BitSet unique = new BitSet();
                while (System.nanoTime() - deadline < 0) {
                    Received received = receiveResponse(socket, server, request.requestId(), deadline, networkBytes);
                    if (received == null) { break; }
                    Message response = received.message(); byte[] datagram = received.bytes();
                    JSONObject payload = response.payload();
                    if (response.type() != MessageType.IMAGE_RESPONSE && response.type() != MessageType.IMAGE_CHUNK) {
                        throw new ProtocolException(ErrorCode.INVALID_MESSAGE, "Respuesta UDP inesperada.");
                    }
                    UUID incomingTransfer = Protocol.uuid(Protocol.required(payload, "transferId", String.class));
                    int incomingTotal = Protocol.required(payload, "totalChunks", Integer.class);
                    if (incomingTotal < 1 || incomingTotal > Protocol.MAX_CHUNKS || (total != 0 && total != incomingTotal)
                            || (transferId != null && !transferId.equals(incomingTransfer))) {
                        throw new IOException("Metadatos y fragmentos inconsistentes.");
                    }
                    transferId = incomingTransfer; total = incomingTotal;
                    if (response.type() == MessageType.IMAGE_RESPONSE) {
                        String mime = Protocol.required(payload, "imageMimeType", String.class);
                        int bytes = Protocol.required(payload, "imageBytes", Integer.class);
                        if (!mime.equals("image/jpeg") || bytes < 1 || bytes > ImageUtils.MAX_IMAGE_BYTES || (metadata && imageSize != bytes)) {
                            throw new IOException("Metadatos de imagen inválidos.");
                        }
                        metadata = true; imageSize = bytes;
                    } else if (complete == null) {
                        Optional<byte[]> image = reassembler.accept(server, datagram);
                        unique.set(payload.getInt("chunkIndex"));
                        if (image.isPresent()) { complete = image.get(); }
                    }
                    if (metadata && complete != null) {
                        if (complete.length != imageSize || unique.cardinality() != total) { throw new IOException("Tamaño de imagen inconsistente."); }
                        var image = ImageUtils.toBufferedImage(complete);
                        String format;
                        try (var input = new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(complete))) {
                            var readers = ImageIO.getImageReaders(input);
                            if (!readers.hasNext()) { throw new IOException("Formato desconocido."); }
                            var reader = readers.next();
                            try { format = reader.getFormatName().toUpperCase(Locale.ROOT); }
                            finally { reader.dispose(); }
                        }
                        if (!format.equals("JPEG")) { throw new IOException("El contenido recibido no es JPEG."); }
                        return new TransferResult(image, format, complete.length, unique.cardinality(), total,
                                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), networkBytes[0], attempt);
                    }
                }
                // Un intento nuevo descarta ensamblador, memoria y contadores; usa otro requestId.
            }
            throw new SocketTimeoutException("No se completó la imagen tras " + maxAttempts + " intentos. El servidor puede no estar disponible o faltaron datagramas.");
        } finally { synchronized (this) { activeSocket = null; } }
    }

    private List<String> fetchCatalog() throws IOException, ProtocolException {
        InetSocketAddress server = new InetSocketAddress(InetAddress.getByName(host), port);
        try (DatagramSocket socket = openSocket()) {
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                Message request = sendRequest(socket, server, MessageType.CATALOG_REQUEST, new JSONObject());
                Received reply = receiveResponse(socket, server, request.requestId(), System.nanoTime() + timeoutNanos, new long[1]);
                if (reply == null) { continue; }
                if (reply.message().type() != MessageType.CATALOG_RESPONSE) {
                    throw new ProtocolException(ErrorCode.INVALID_MESSAGE, "Se esperaba catalog_response.");
                }
                JSONObject payload = reply.message().payload();
                if (!payload.keySet().equals(Set.of("characters"))) {
                    throw new ProtocolException(ErrorCode.INVALID_FIELD, "El catálogo solo debe contener nombres de personajes.");
                }
                org.json.JSONArray array = Protocol.required(payload, "characters", org.json.JSONArray.class);
                if (array.isEmpty() || array.length() > 100) { throw new ProtocolException(ErrorCode.INVALID_FIELD, "Cantidad de personajes inválida."); }
                List<String> names = new ArrayList<>(); Set<String> seen = new HashSet<>();
                for (int i = 0; i < array.length(); i++) {
                    Object item = array.get(i);
                    if (!(item instanceof String text) || AnswerNormalizer.normalize(text).isEmpty()
                            || text.codePointCount(0, text.length()) > 100 || text.codePoints().anyMatch(Character::isISOControl)
                            || !seen.add(AnswerNormalizer.normalize(text))) {
                        throw new ProtocolException(ErrorCode.INVALID_FIELD, "Nombre de personaje inválido o duplicado en el catálogo.");
                    }
                    names.add(text);
                }
                names.sort(Collator.getInstance(Locale.forLanguageTag("es")));
                return List.copyOf(names);
            }
            throw new SocketTimeoutException("No se pudo cargar la lista tras " + maxAttempts + " intentos. Puede escribir el nombre manualmente y reintentar.");
        } finally { synchronized (this) { activeSocket = null; } }
    }

    private DatagramSocket openSocket() throws IOException {
        DatagramSocket socket = new DatagramSocket();
        try {
            socket.setReceiveBufferSize(1024 * 1024);
            synchronized (this) { if (closed) { throw new IOException("Solicitud cancelada."); } activeSocket = socket; }
            return socket;
        } catch (IOException ex) { socket.close(); throw ex; }
    }
    private Message sendRequest(DatagramSocket socket, InetSocketAddress server, MessageType type, JSONObject payload)
            throws IOException, ProtocolException {
        Message request = Protocol.request(type, payload); byte[] outgoing = Protocol.serialize(request);
        if (outgoing.length > UdpFragments.MAX_DATAGRAM_BYTES) { throw new IOException("Solicitud UDP demasiado grande."); }
        socket.send(new DatagramPacket(outgoing, outgoing.length, server)); return request;
    }
    private record Received(Message message, byte[] bytes) { }

    /** Comparte endpoint, UUID, tamaño y plazo absoluto entre ambos tipos de consulta. */
    private Received receiveResponse(DatagramSocket socket, InetSocketAddress server, UUID requestId, long deadline, long[] networkBytes)
            throws IOException, ProtocolException {
        while (System.nanoTime() - deadline < 0) {
            socket.setSoTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
            DatagramPacket packet = new DatagramPacket(new byte[UdpFragments.MAX_DATAGRAM_BYTES + 1], UdpFragments.MAX_DATAGRAM_BYTES + 1);
            try { socket.receive(packet); } catch (SocketTimeoutException ex) { return null; }
            if (!server.equals(packet.getSocketAddress())) { continue; }
            networkBytes[0] += packet.getLength();
            if (packet.getLength() > UdpFragments.MAX_DATAGRAM_BYTES) { throw new IOException("Datagrama demasiado grande."); }
            byte[] bytes = Arrays.copyOf(packet.getData(), packet.getLength()); Message response = Protocol.deserialize(bytes);
            if (!response.requestId().equals(requestId)) { continue; }
            if (response.type() == MessageType.ERROR) {
                JSONObject payload = response.payload();
                throw new ProtocolException(ErrorCode.valueOf(payload.getString("code")), payload.getString("message"));
            }
            return new Received(response, bytes);
        }
        return null;
    }
    public CompletableFuture<Void> closeAsync() { return CompletableFuture.runAsync(this::close); }
    @Override public synchronized void close() {
        if (closed) { return; } closed = true;
        if (activeSocket != null) { activeSocket.close(); }
        worker.shutdownNow();
        if (active != null && !active.isDone()) { active.completeExceptionally(new IOException("Búsqueda cancelada.")); }
    }
}
