package ec.edu.uide.moviechallenge.tcp;

import java.net.InetSocketAddress;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.game.GameResources;
import ec.edu.uide.moviechallenge.common.game.Leaderboard;
import ec.edu.uide.moviechallenge.common.game.LeaderboardStore;

public final class TcpServer {
    private TcpServer() {
    }

    public static void main(String[] args) throws Exception {
        int port = args.length == 0 ? 8080 : Integer.parseInt(args[0]);
        if (port < 1 || port > 65535) { throw new IllegalArgumentException("Puerto entre 1 y 65535 requerido."); }
        Path root = Path.of(System.getProperty("moviechallenge.resources", "."));
        // Se validan catálogo e imágenes antes de abrir el puerto.
        GameResources resources = new GameResources(CharacterCatalog.load(root));
        Leaderboard leaderboard = new Leaderboard(new LeaderboardStore(root.resolve("data").resolve("leaderboard.json")));
        try (TcpGameServer server = new TcpGameServer(new InetSocketAddress(port), resources, leaderboard)) {
            Thread hook = new Thread(server::close, "tcp-apagado");
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                server.start();
                System.out.println("Recursos validados. Duración de partida: 60 segundos.");
                System.out.println("Escriba salir o pulse Ctrl+C para detener el servidor.");
                Thread console = new Thread(() -> {
                    // La entrada estándar pertenece a la JVM; no se cierra desde este lector.
                    BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
                    try {
                        String line;
                        while ((line = input.readLine()) != null) {
                            if (line.strip().equalsIgnoreCase("salir")) { server.close(); return; }
                        }
                    } catch (IOException ex) { System.err.println("No se pudo leer la consola."); }
                }, "tcp-consola");
                console.setDaemon(true);
                console.start();
                server.awaitClosed();
            } finally {
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch (IllegalStateException ignored) { /* La JVM ya ejecuta el apagado. */ }
            }
        }
    }
}
