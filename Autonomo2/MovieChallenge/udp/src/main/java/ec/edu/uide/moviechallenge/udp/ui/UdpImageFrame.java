package ec.edu.uide.moviechallenge.udp.ui;

import java.awt.*;
import java.awt.event.*;
import java.util.Locale;
import java.util.concurrent.CompletionException;
import javax.swing.*;
import ec.edu.uide.moviechallenge.udp.client.*;
import static ec.edu.uide.moviechallenge.udp.ui.UdpTheme.*;

public final class UdpImageFrame extends JFrame {
    private final UdpImageClient client;
    private final JTextField name = new JTextField(24);
    private final JComboBox<String> characters = new JComboBox<>(new String[] {"Selecciona un personaje"});
    private final JButton reloadCatalog = button("Actualizar lista", false);
    private final JTextArea catalogStatus = new JTextArea("Cargando personajes disponibles…");
    private final JButton search = button("Buscar personaje", true), exit = button("Salir", false);
    private final JTextArea status = new JTextArea("Escribe un personaje para descubrir su imagen.");
    private final UdpImagePanel image = new UdpImagePanel();
    private final JLabel format = value(), resolution = value(), size = value(), fragments = value(),
            duration = value(), network = value(), attempts = value();
    private boolean busy, closing, catalogReady;

    public UdpImageFrame(String host, int port) {
        super("MovieChallenge · UDP");
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("La GUI UDP requiere el EDT."); }
        client = new UdpImageClient(host, port); setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(900, 650));
        Rectangle bounds = getGraphicsConfiguration().getBounds(); Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(getGraphicsConfiguration());
        setSize(Math.min(1050, bounds.width - insets.left - insets.right), Math.min(800, bounds.height - insets.top - insets.bottom));
        setLocationRelativeTo(null);
        JPanel root = new JPanel(new BorderLayout(0, 20)); root.setBorder(BorderFactory.createEmptyBorder(20, 28, 16, 28));
        JPanel header = new JPanel(new BorderLayout());
        JLabel brand = label("MOVIE CHALLENGE", 20, GOLD); brand.setFont(brand.getFont().deriveFont(Font.BOLD));
        header.add(brand, BorderLayout.WEST); header.add(label("Modo UDP", 15, MUTED), BorderLayout.EAST); root.add(header, BorderLayout.NORTH);
        JPanel content = new JPanel(new BorderLayout(0, 18)); JPanel intro = column();
        intro.add(label("Explora los personajes", 28, TEXT)); intro.add(Box.createVerticalStrut(6)); intro.add(label("Una búsqueda, una imagen.", 18, GOLD));
        content.add(intro, BorderLayout.NORTH);
        JPanel main = new JPanel(new GridLayout(1, 2, 24, 0)); main.add(image);
        JPanel controls = column(); controls.setBorder(BorderFactory.createEmptyBorder(18, 4, 8, 4));
        controls.add(label("Nombre del personaje", 15, MUTED)); controls.add(Box.createVerticalStrut(10));
        name.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46)); name.setPreferredSize(new Dimension(380, 46));
        name.getAccessibleContext().setAccessibleName("Nombre del personaje"); controls.add(name);
        controls.add(Box.createVerticalStrut(12));
        JLabel available = label("Personajes disponibles", 15, MUTED); available.setLabelFor(characters); controls.add(available);
        controls.add(Box.createVerticalStrut(8));
        characters.setEnabled(false); characters.setMaximumRowCount(8);
        characters.getAccessibleContext().setAccessibleName("Personajes disponibles");
        reloadCatalog.setMargin(new Insets(6, 10, 6, 10));
        JPanel catalogRow = new JPanel(new BorderLayout(8, 0)); catalogRow.setOpaque(false);
        catalogRow.add(characters, BorderLayout.CENTER); catalogRow.add(reloadCatalog, BorderLayout.EAST);
        catalogRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40)); catalogRow.setPreferredSize(new Dimension(380, 40)); controls.add(catalogRow);
        controls.add(Box.createVerticalStrut(6));
        catalogStatus.setEditable(false); catalogStatus.setLineWrap(true); catalogStatus.setWrapStyleWord(true); catalogStatus.setRows(2);
        catalogStatus.setOpaque(false); catalogStatus.setFocusable(false); catalogStatus.setForeground(MUTED);
        catalogStatus.setFont(UIManager.getFont("defaultFont").deriveFont(12f)); controls.add(catalogStatus);
        controls.add(Box.createVerticalStrut(18)); controls.add(search); controls.add(Box.createVerticalStrut(22));
        status.setEditable(false); status.setLineWrap(true); status.setWrapStyleWord(true); status.setRows(4);
        status.setOpaque(false); status.setForeground(MUTED); status.setFont(UIManager.getFont("defaultFont")); status.setFocusable(false);
        controls.add(status); controls.add(Box.createVerticalStrut(12)); controls.add(label("Servidor: " + host + " · Puerto: " + port, 14, MUTED));
        controls.add(Box.createVerticalStrut(18)); controls.add(exit);
        for (Component component : controls.getComponents()) { if (component instanceof JComponent child) { child.setAlignmentX(Component.LEFT_ALIGNMENT); } }
        JScrollPane controlScroll = new JScrollPane(controls); controlScroll.setBorder(null);
        controlScroll.setOpaque(false); controlScroll.getViewport().setOpaque(false);
        controlScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        main.add(controlScroll); content.add(main, BorderLayout.CENTER);
        JPanel technical = new JPanel(new BorderLayout(0, 12)); technical.setBackground(PANEL);
        technical.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18)); technical.add(label("INFORMACIÓN DE LA TRANSFERENCIA", 13, GOLD), BorderLayout.NORTH);
        JPanel measurements = new JPanel(new GridLayout(2, 4, 16, 14)); measurements.setOpaque(false);
        measurements.add(metric("Protocolo", label("UDP / JSON", 17, TEXT))); measurements.add(metric("Formato validado", format));
        measurements.add(metric("Resolución", resolution)); measurements.add(metric("Tamaño de la imagen JPEG", size));
        measurements.add(metric("Fragmentos únicos / esperados", fragments)); measurements.add(metric("Duración de búsqueda", duration));
        measurements.add(metric("Carga JSON recibida", network)); measurements.add(metric("Intentos utilizados", attempts));
        technical.add(measurements, BorderLayout.CENTER);
        technical.add(label("Imagen: archivo JPEG. Carga recibida: datagramas JSON, sin cabeceras IP/UDP.", 12, MUTED), BorderLayout.SOUTH);
        content.add(technical, BorderLayout.SOUTH); root.add(content, BorderLayout.CENTER);
        JLabel footer = label("UIDE · Proyecto académico · UDP / JSON", 12, MUTED); footer.setHorizontalAlignment(SwingConstants.CENTER);
        root.add(footer, BorderLayout.SOUTH); setContentPane(root);
        search.addActionListener(event -> search()); name.addActionListener(event -> { if (search.isEnabled()) { search.doClick(); } });
        characters.addActionListener(event -> {
            // Seleccionar solo completa el campo: la imagen se solicita con el botón o Enter.
            if (characters.getSelectedIndex() > 0) { name.setText((String) characters.getSelectedItem()); }
        });
        reloadCatalog.addActionListener(event -> loadCatalog());
        exit.addActionListener(event -> closeWindow()); addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { closeWindow(); }
        });
        SwingUtilities.invokeLater(this::loadCatalog);
    }

    private void setBusy(boolean value) {
        busy = value; search.setEnabled(!value && !closing); name.setEnabled(!value && !closing);
        characters.setEnabled(!value && !closing && catalogReady); reloadCatalog.setEnabled(!value && !closing);
    }
    private void loadCatalog() {
        if (busy || closing) { return; }
        setBusy(true); catalogStatus.setForeground(MUTED); catalogStatus.setText("Cargando personajes disponibles…");
        client.catalog().whenComplete((names, failure) -> SwingUtilities.invokeLater(() -> {
            if (closing) { return; }
            if (failure == null) {
                DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>(); model.addElement("Selecciona un personaje");
                names.forEach(model::addElement); characters.setModel(model); catalogReady = true;
                catalogStatus.setForeground(MUTED); catalogStatus.setText(names.size() + " personajes disponibles. Selecciona o escribe un nombre.");
                reloadCatalog.setText("Actualizar lista");
            } else {
                catalogStatus.setForeground(FAILURE);
                catalogStatus.setText("No se pudo cargar la lista. Puedes escribir un nombre y reintentar.");
                reloadCatalog.setText("Reintentar lista");
            }
            setBusy(false);
        }));
    }

    private void search() {
        if (busy || closing) { return; }
        setBusy(true); image.setImage(null);
        for (JLabel label : new JLabel[] {format, resolution, size, fragments, duration, network, attempts}) { label.setText("—"); }
        status.setForeground(MUTED); status.setText("Buscando en el servidor… Hasta tres intentos si faltan datagramas.");
        client.search(name.getText()).whenComplete((result, failure) -> SwingUtilities.invokeLater(() -> {
            if (closing) { return; }
            setBusy(false); name.requestFocusInWindow(); name.selectAll();
            if (failure != null) {
                Throwable cause = failure; while (cause instanceof CompletionException && cause.getCause() != null) { cause = cause.getCause(); }
                status.setForeground(FAILURE); status.setText(cause.getMessage()); return;
            }
            image.setImage(result.image()); status.setForeground(SUCCESS); status.setText("Imagen recibida y validada. Puedes buscar otro personaje.");
            format.setText(result.format()); resolution.setText(result.image().getWidth() + " × " + result.image().getHeight() + " px");
            size.setText(String.format(Locale.forLanguageTag("es"), "%.2f KB", result.imageBytes() / 1024.0));
            fragments.setText(result.uniqueFragments() + " / " + result.expectedFragments()); duration.setText(result.elapsedMillis() + " ms");
            network.setText(String.format(Locale.forLanguageTag("es"), "%.2f KB", result.networkPayloadBytes() / 1024.0));
            attempts.setText(String.valueOf(result.attempts()));
        }));
    }
    private void closeWindow() {
        if (closing) { return; } closing = true; setBusy(true); exit.setEnabled(false);
        status.setText("Cerrando el cliente UDP…"); client.closeAsync().whenComplete((ignored, failure) -> SwingUtilities.invokeLater(this::dispose));
    }
    private static JLabel value() { return label("—", 17, TEXT); }
    private static JPanel column() { JPanel panel = new JPanel(); panel.setOpaque(false); panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS)); return panel; }
    private static JPanel metric(String title, JLabel value) {
        JPanel panel = column(); panel.add(label(title, 12, MUTED)); panel.add(Box.createVerticalStrut(4)); panel.add(value); return panel;
    }
}
