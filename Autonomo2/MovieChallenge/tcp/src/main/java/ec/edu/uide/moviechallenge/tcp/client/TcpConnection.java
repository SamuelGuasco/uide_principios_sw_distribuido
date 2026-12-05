package ec.edu.uide.moviechallenge.tcp.client;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;

/** Un receptor y un escritor serializado. No conoce Swing ni el catálogo de respuestas. */
public final class TcpConnection implements AutoCloseable {
    public interface Listener {
        void onEvent(ServerEvent event);
        void onDisconnected(String message);
    }
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private final String host;
    private final int port;
    private final Listener listener;
    private final long responseTimeoutMillis;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "tcp-cliente-envio"));
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "tcp-cliente-plazos"));
    private final Deque<UUID> completed = new ArrayDeque<>();
    private Socket socket;
    private DataInputStream input;
    private DataOutputStream output;
    private boolean connected;
    private boolean closed;
    private Pending pending;
    private CompletableFuture<Void> connecting;

    private static final class Pending {
        final Message request;
        final CompletableFuture<Void> future = new CompletableFuture<>();
        ScheduledFuture<?> timeout;
        int step;
        Pending(Message request) { this.request = request; }
    }

    public TcpConnection(String host, int port, Listener listener) { this(host, port, listener, Duration.ofSeconds(8)); }
    public TcpConnection(String host, int port, Listener listener, Duration responseTimeout) {
        if (host == null || host.isBlank() || port < 1 || port > 65535 || responseTimeout.isNegative() || responseTimeout.isZero()) {
            throw new IllegalArgumentException("Host, puerto o plazo de conexión inválidos.");
        }
        this.host = host; this.port = port; this.listener = Objects.requireNonNull(listener);
        responseTimeoutMillis = Math.max(1, responseTimeout.toMillis());
    }

    public CompletableFuture<Void> connect() {
        CompletableFuture<Void> result = new CompletableFuture<>();
        synchronized (this) {
            if (closed || socket != null) { return CompletableFuture.failedFuture(new IOException("Conexión ya iniciada o cerrada.")); }
            socket = new Socket();
            connecting = result;
        }
        writer.execute(() -> {
            try {
                socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                socket.setTcpNoDelay(true);
                synchronized (this) {
                    if (closed) { throw new IOException("Conexión cancelada."); }
                    input = new DataInputStream(socket.getInputStream()); output = new DataOutputStream(socket.getOutputStream());
                    connected = true;
                }
                Thread receiver = new Thread(this::receive, "tcp-cliente-receptor");
                receiver.setDaemon(true); receiver.start(); result.complete(null);
            } catch (IOException | RuntimeException ex) {
                result.completeExceptionally(new IOException("No se pudo conectar con el servidor. Revise el host, el puerto y su disponibilidad."));
                fail("No se pudo conectar con el servidor. Revise el host, el puerto y su disponibilidad.");
            }
        });
        return result;
    }

    public CompletableFuture<Void> send(MessageType type, JSONObject payload) {
        Pending command;
        synchronized (this) {
            if (!connected || closed) { return CompletableFuture.failedFuture(new IOException("No hay conexión con el servidor.")); }
            if (pending != null) { return CompletableFuture.failedFuture(new IOException("Espere la respuesta del comando anterior.")); }
            try { command = new Pending(Protocol.request(type, payload)); }
            catch (ProtocolException ex) { return CompletableFuture.failedFuture(ex); }
            pending = command;
            command.timeout = watchdog.schedule(() -> timeout(command),
                    responseTimeoutMillis, TimeUnit.MILLISECONDS);
            writer.execute(() -> {
                try { TcpTransport.write(output, command.request); }
                catch (IOException | ProtocolException ex) { fail("Se perdió la conexión al enviar la solicitud."); }
            });
        }
        return command.future;
    }

    private void receive() {
        try {
            while (isConnected()) {
                Message message = TcpTransport.read(input);
                if (message == null) { fail("El servidor cerró la conexión. Puede volver a conectarse."); return; }
                ServerEvent event = ServerEvent.decode(message);
                Pending command;
                boolean terminal;
                synchronized (this) {
                    if (closed) { return; }
                    if (completed.contains(message.requestId())) { continue; }
                    command = pending;
                    boolean correlated = command != null && command.request.requestId().equals(message.requestId());
                    if (!correlated) {
                        if (message.type() != MessageType.GAME_RESULT) { throw new IOException("Respuesta sin correlación."); }
                        remember(message.requestId()); terminal = false; command = null;
                    } else {
                        terminal = terminal(command, event);
                        if (terminal) { pending = null; command.timeout.cancel(false); remember(message.requestId()); }
                    }
                }
                listener.onEvent(event);
                if (terminal && command != null) {
                    command.future.complete(null);
                    if (message.type() == MessageType.BYE) { close(); return; }
                }
            }
        } catch (IOException | ProtocolException | RuntimeException ex) {
            fail("Se recibió información inválida o se interrumpió la conexión con el servidor.");
        }
    }

    private boolean terminal(Pending command, ServerEvent event) throws IOException {
        MessageType type = event.message().type();
        if (type == MessageType.ERROR) { return true; }
        MessageType request = command.request.type();
        if (request == MessageType.START || request == MessageType.RESTART) {
            if (command.step == 0 && type == MessageType.LEADERBOARD_RESULT) { command.step++; return false; }
            if (command.step == 1 && type == MessageType.CHALLENGE) { return true; }
        } else if (request == MessageType.GUESS) {
            if (command.step == 0 && type == MessageType.GUESS_RESULT) {
                command.step++; return !event.message().payload().getBoolean("correct");
            }
            if (command.step == 1 && (type == MessageType.CHALLENGE || type == MessageType.GAME_RESULT)) { return true; }
        } else if ((request == MessageType.HELLO && type == MessageType.WELCOME)
                || ((request == MessageType.MORE || request == MessageType.NEXT) && type == MessageType.CHALLENGE)
                || (request == MessageType.IMAGE_REQUEST && type == MessageType.IMAGE_RESPONSE)
                || (request == MessageType.LEADERBOARD && type == MessageType.LEADERBOARD_RESULT)
                || (request == MessageType.QUIT && type == MessageType.BYE)) { return true; }
        throw new IOException("Orden de respuestas no compatible con el protocolo.");
    }

    private void remember(UUID id) { completed.addLast(id); if (completed.size() > 32) { completed.removeFirst(); } }
    public synchronized boolean isConnected() { return connected && !closed; }
    public CompletableFuture<Void> closeAsync() { return CompletableFuture.runAsync(this::close); }
    public CompletableFuture<Void> quitAndClose() {
        CompletableFuture<Void> previous;
        synchronized (this) { previous = pending == null ? CompletableFuture.completedFuture(null) : pending.future; }
        return previous.handle((ignored, failure) -> null)
                .thenCompose(ignored -> isConnected() ? send(MessageType.QUIT, new JSONObject()) : CompletableFuture.completedFuture(null))
                .handle((ignored, failure) -> null).thenCompose(ignored -> closeAsync());
    }
    private void timeout(Pending command) {
        synchronized (this) {
            if (pending == command && !closed) { fail("El servidor no respondió a tiempo. Vuelva a conectarse."); }
        }
    }
    private void fail(String message) {
        if (shutdown()) { listener.onDisconnected(message); }
    }
    private boolean shutdown() {
        Socket old;
        Pending command;
        synchronized (this) {
            if (closed) { return false; }
            closed = true; connected = false; old = socket; command = pending; pending = null;
        }
        if (old != null) {
            try { old.close(); }
            catch (IOException ex) { System.err.println("No se pudo cerrar la conexión TCP del cliente."); }
        }
        writer.shutdownNow(); watchdog.shutdownNow();
        if (connecting != null) { connecting.completeExceptionally(new IOException("Conexión cerrada.")); }
        if (command != null) { command.future.completeExceptionally(new IOException("La conexión se cerró.")); }
        return true;
    }
    @Override public void close() { shutdown(); }
}
