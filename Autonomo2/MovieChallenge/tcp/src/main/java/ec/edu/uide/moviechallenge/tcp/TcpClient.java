package ec.edu.uide.moviechallenge.tcp;

import java.awt.GraphicsEnvironment;
import javax.swing.*;
import ec.edu.uide.moviechallenge.tcp.ui.CinemaTheme;
import ec.edu.uide.moviechallenge.tcp.ui.MovieChallengeFrame;

public final class TcpClient {
    private TcpClient() {
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int port;
        try {
            port = args.length > 1 ? Integer.parseInt(args[1]) : 8080;
            if (host.isBlank() || port < 1 || port > 65535) { throw new IllegalArgumentException(); }
        } catch (IllegalArgumentException ex) {
            System.err.println("Configure un host válido y un puerto entre 1 y 65535."); return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("La interfaz Swing requiere un entorno gráfico. Las pruebas automatizadas no necesitan ventanas."); return;
        }
        SwingUtilities.invokeLater(() -> {
            CinemaTheme.install(); new MovieChallengeFrame(host, port).setVisible(true);
        });
    }
}
