package ec.edu.uide.moviechallenge.tcp;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import ec.edu.uide.moviechallenge.common.game.*;
import ec.edu.uide.moviechallenge.common.protocol.*;
import ec.edu.uide.moviechallenge.common.transport.TcpTransport;

/** Un lector por cliente, ocho plazas y ningún cliente en cola sin atender. */
public final class TcpGameServer implements AutoCloseable {
    public static final int MAX_CLIENTS = 8;
    private final InetSocketAddress address;
    private final GameResources resources;
    private final Duration duration;
    private final Leaderboard leaderboard;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(MAX_CLIENTS, MAX_CLIENTS,
            0, TimeUnit.SECONDS, new SynchronousQueue<>(), new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledThreadPoolExecutor timers = new ScheduledThreadPoolExecutor(MAX_CLIENTS);
    private volatile boolean closed;
    private ServerSocket listener;
    private Thread acceptor;
    private final CountDownLatch stopped = new CountDownLatch(1);

    public TcpGameServer(InetSocketAddress address, GameResources resources) {
        this(address, resources, GameSession.GAME_DURATION);
    }

    public TcpGameServer(InetSocketAddress address, GameResources resources, Leaderboard leaderboard) {
        this(address, resources, GameSession.GAME_DURATION, leaderboard);
    }

    // Visible al paquete para que las pruebas usen plazos cortos y puertos efímeros.
    TcpGameServer(InetSocketAddress address, GameResources resources, Duration duration) {
        this(address, resources, duration, new Leaderboard());
    }

    TcpGameServer(InetSocketAddress address, GameResources resources, Duration duration, Leaderboard leaderboard) {
        this.address = address; this.resources = resources; this.duration = duration;
        this.leaderboard = Objects.requireNonNull(leaderboard);
        timers.setRemoveOnCancelPolicy(true);
    }

    public synchronized void start() throws IOException {
        if (closed || listener != null) { throw new IllegalStateException("Servidor ya iniciado o cerrado."); }
        listener = new ServerSocket();
        try { listener.bind(address); }
        catch (IOException ex) { listener.close(); listener = null; throw ex; }
        acceptor = new Thread(this::acceptClients, "tcp-aceptacion");
        acceptor.start();
        System.out.println("Servidor TCP disponible en puerto " + listener.getLocalPort() + ". Máximo: 8 clientes.");
        System.out.println("Clasificación recuperada: " + leaderboard.size() + " resultados.");
    }

    public synchronized int port() { return listener.getLocalPort(); }
    public Leaderboard leaderboard() { return leaderboard; }
    public void awaitClosed() throws InterruptedException { stopped.await(); }

    private void acceptClients() {
        while (!closed) {
            try {
                Socket socket = listener.accept();
                try {
                    socket.setSoTimeout(120_000);
                    socket.setTcpNoDelay(true);
                } catch (IOException ex) { closeSocket(socket); throw ex; }
                sockets.add(socket);
                if (closed) { closeSocket(socket); sockets.remove(socket); break; }
                try { workers.execute(() -> serve(socket)); }
                catch (RejectedExecutionException ex) {
                    sockets.remove(socket); closeSocket(socket);
                    System.out.println("Conexión rechazada: servidor ocupado o apagándose.");
                }
            } catch (IOException ex) {
                if (!closed) { System.err.println("Error al aceptar conexión: " + ex.getMessage()); close(); }
                break;
            }
        }
    }

    private void serve(Socket socket) {
        System.out.println("Cliente conectado: " + socket.getRemoteSocketAddress());
        try (socket;
             DataInputStream input = new DataInputStream(socket.getInputStream());
             DataOutputStream output = new DataOutputStream(socket.getOutputStream());
             GameSession session = new GameSession(resources, leaderboard, timers,
                     message -> TcpTransport.write(output, message), () -> closeSocket(socket),
                     System::nanoTime, duration, new Random())) {
            while (!closed && session.state() != SessionState.CLOSED) {
                Message request;
                try { request = TcpTransport.read(input); }
                catch (ProtocolException ex) {
                    // El cuerpo completo ya fue consumido: la siguiente trama conserva su límite.
                    TcpTransport.write(output, Protocol.error(ex.requestId() == null ? UUID.randomUUID() : ex.requestId(),
                            ex.code(), ex.getMessage()));
                    continue;
                }
                if (request == null) { break; }
                session.handle(request);
            }
        } catch (IOException ex) {
            if (!closed) { System.out.println("Conexión terminada por E/S: " + ex.getMessage()); }
        } catch (ProtocolException | RuntimeException ex) {
            // Los detalles quedan solo en el servidor; no se envían trazas ni payloads al cliente.
            System.err.println("Se cerró una sesión por un error interno: " + ex.getClass().getSimpleName());
        } finally {
            sockets.remove(socket);
            System.out.println("Cliente desconectado.");
        }
    }

    private static void closeSocket(Socket socket) {
        try { socket.close(); }
        catch (IOException ex) { System.err.println("No se pudo cerrar un socket: " + ex.getMessage()); }
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) { return; }
            closed = true;
            if (listener != null) {
                try { listener.close(); }
                catch (IOException ex) { System.err.println("Error al cerrar el puerto: " + ex.getMessage()); }
            }
        }
        // Cerrar sockets desbloquea lecturas y escrituras antes de esperar a los trabajadores.
        sockets.forEach(TcpGameServer::closeSocket);
        workers.shutdownNow(); timers.shutdownNow();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) { System.err.println("Hay trabajadores terminando."); }
            if (!timers.awaitTermination(5, TimeUnit.SECONDS)) { System.err.println("Hay temporizadores terminando."); }
            if (acceptor != null && acceptor != Thread.currentThread()) { acceptor.join(5000); }
        } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
        leaderboard.close();
        System.out.println("Servidor TCP detenido.");
        stopped.countDown();
    }
}
