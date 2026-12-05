package ec.edu.uide.moviechallenge.udp;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;

public final class UdpServer {
    private UdpServer() {
    }

    public static void main(String[] args) throws Exception {
        int port = args.length == 0 ? 8080 : Integer.parseInt(args[0]);
        if (port < 1 || port > 65535) { throw new IllegalArgumentException("Puerto entre 1 y 65535 requerido."); }
        Path root = Path.of(System.getProperty("moviechallenge.resources", "."));
        CharacterCatalog catalog = CharacterCatalog.load(root);
        try (UdpImageServer server = new UdpImageServer(new InetSocketAddress(port), catalog)) {
            Thread hook = new Thread(server::close, "udp-apagado"); Runtime.getRuntime().addShutdownHook(hook);
            try {
                server.start(); System.out.println("Escriba salir o pulse Ctrl+C para detener el servidor UDP.");
                Thread console = new Thread(() -> {
                    BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
                    try {
                        String line; while ((line = input.readLine()) != null) {
                            if (line.strip().equalsIgnoreCase("salir")) { server.close(); return; }
                        }
                    } catch (IOException ex) { System.err.println("No se pudo leer la consola UDP."); }
                }, "udp-consola");
                console.setDaemon(true); console.start(); server.awaitClosed();
            } finally {
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch (IllegalStateException ignored) { /* La JVM ya está cerrándose. */ }
            }
        }
    }
}
