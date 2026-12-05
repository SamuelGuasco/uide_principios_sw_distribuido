package ec.edu.uide.moviechallenge.udp;

import java.awt.GraphicsEnvironment;
import javax.swing.SwingUtilities;
import ec.edu.uide.moviechallenge.udp.ui.*;

public final class UdpClient {
    private UdpClient() {
    }

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int port;
        try {
            port = args.length > 1 ? Integer.parseInt(args[1]) : 8080;
            if (host.isBlank() || port < 1 || port > 65535) { throw new IllegalArgumentException(); }
        } catch (IllegalArgumentException ex) { System.err.println("Configure un host válido y un puerto entre 1 y 65535."); return; }
        if (GraphicsEnvironment.isHeadless()) { System.err.println("La interfaz UDP requiere un entorno gráfico; las pruebas no necesitan ventanas."); return; }
        SwingUtilities.invokeLater(() -> { UdpTheme.install(); new UdpImageFrame(host, port).setVisible(true); });
    }
}
