package ec.edu.uide.moviechallenge.tcp.ui;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import ec.edu.uide.moviechallenge.tcp.client.*;
import ec.edu.uide.moviechallenge.tcp.client.ClientViewState.Screen;
import static ec.edu.uide.moviechallenge.tcp.ui.CinemaTheme.*;

public final class MovieChallengeFrame extends JFrame {
    private final CardLayout layout = new CardLayout();
    private final JPanel screens = new JPanel(layout);
    private final JTextField name = new JTextField(24), answer = new JTextField(24);
    private final JButton connect = button("Conectar", true), start = button("Comenzar partida", true),
            guess = button("Adivinar", true), more = button("Más pistas", false), next = button("Siguiente personaje", false),
            restart = button("Volver a jugar", true), exitGame = button("Salir de la partida", false), exitResult = button("Salir", false);
    private final JLabel status = label("Sin conexión", 14, MUTED), welcomeFeedback = label(" ", 14, MUTED),
            player = label(" ", 16, TEXT), timerText = label("01:00", 30, GOLD),
            score = label("0 puntos", 22, TEXT), correct = label("0 / 3 aciertos", 17, MUTED),
            clueNumber = label("PISTA 1 DE 4", 13, GOLD), resultTitle = label("Resultado", 28, GOLD),
            resultScore = label(" ", 21, TEXT), readyTitle = label("Tu próxima escena empieza aquí", 26, TEXT);
    private final JTextArea clue = textArea(22), gameFeedback = textArea(15), resultFeedback = textArea(16);
    private final ImagePanel characterImage = new ImagePanel(), resultImage = new ImagePanel();
    private final JProgressBar timerBar = new JProgressBar(0, 60);
    private final LeaderboardTable welcomeBoard = new LeaderboardTable(), resultBoard = new LeaderboardTable();
    private final ClientController controller;
    private final Timer visualTimer;
    private Screen displayed = Screen.WELCOME;
    private java.awt.image.BufferedImage displayedImage;
    private boolean previouslyPlayable;

    public MovieChallengeFrame(String host, int port) {
        super("MovieChallenge");
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("La ventana se crea en el EDT."); }
        controller = new ClientController(host, port, SwingUtilities::invokeLater, this::render);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        // Respeta el área útil y el escalado HiDPI sin dejar controles fuera de la pantalla.
        Rectangle bounds = getGraphicsConfiguration().getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(getGraphicsConfiguration());
        setMinimumSize(new Dimension(820, 620));
        setSize(Math.min(1000, bounds.width - insets.left - insets.right),
                Math.min(760, bounds.height - insets.top - insets.bottom));
        setLocationRelativeTo(null);
        JPanel root = new JPanel(new BorderLayout(0, 20)); root.setBorder(BorderFactory.createEmptyBorder(20, 28, 16, 28));
        JPanel header = new JPanel(new BorderLayout());
        JLabel brand = label("MOVIE CHALLENGE", 20, GOLD); brand.setFont(brand.getFont().deriveFont(Font.BOLD));
        header.add(brand, BorderLayout.WEST); header.add(status, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);
        screens.add(welcome(host, port), Screen.WELCOME.name()); screens.add(ready(), Screen.READY.name());
        screens.add(game(), Screen.PLAYING.name()); screens.add(results(), Screen.RESULTS.name());
        root.add(screens, BorderLayout.CENTER);
        JLabel footer = label("UIDE · Proyecto académico · TCP / JSON", 12, MUTED);
        footer.setHorizontalAlignment(SwingConstants.CENTER); root.add(footer, BorderLayout.SOUTH); setContentPane(root);
        connect.addActionListener(e -> controller.connect(name.getText())); name.addActionListener(e -> { if (connect.isEnabled()) { connect.doClick(); } });
        start.addActionListener(e -> controller.startGame());
        guess.addActionListener(e -> controller.guess(answer.getText())); answer.addActionListener(e -> { if (guess.isEnabled()) { guess.doClick(); } });
        more.addActionListener(e -> controller.more()); next.addActionListener(e -> controller.next()); restart.addActionListener(e -> controller.restart());
        exitGame.addActionListener(e -> closeWindow()); exitResult.addActionListener(e -> closeWindow());
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent event) { closeWindow(); } });
        visualTimer = new Timer(150, e -> controller.tick());
        render(controller.snapshot());
    }

    private JPanel welcome(String host, int port) {
        JPanel screen = new JPanel(new GridBagLayout()); JPanel column = column();
        JLabel title = label("MOVIE CHALLENGE", 36, TEXT); title.setFont(title.getFont().deriveFont(Font.BOLD));
        column.add(title); column.add(Box.createVerticalStrut(8)); column.add(label("¿Cuánto sabes de cine?", 23, GOLD));
        column.add(Box.createVerticalStrut(32));
        JPanel card = card(); card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.add(label("TU NOMBRE", 12, MUTED)); card.add(Box.createVerticalStrut(8)); name.setMaximumSize(new Dimension(500, 46));
        name.setPreferredSize(new Dimension(440, 46)); name.getAccessibleContext().setAccessibleName("Nombre del jugador"); card.add(name);
        card.add(Box.createVerticalStrut(14)); card.add(label("Servidor: " + host + " · Puerto: " + port, 14, MUTED));
        card.add(Box.createVerticalStrut(22)); card.add(connect); alignLeft(card); column.add(card);
        column.add(Box.createVerticalStrut(18)); welcomeFeedback.setPreferredSize(new Dimension(650, 48)); column.add(welcomeFeedback);
        alignLeft(column); screen.add(column); return screen;
    }
    private JPanel ready() {
        JPanel screen = new JPanel(new BorderLayout(0, 24)); JPanel top = column(); top.add(readyTitle);
        top.add(Box.createVerticalStrut(12)); top.add(label("60 segundos · 3 personajes · Hasta 300 puntos", 17, GOLD));
        top.add(Box.createVerticalStrut(8)); top.add(label("Revisa la clasificación. El reloj comienza al pulsar Comenzar partida.", 15, MUTED));
        alignLeft(top); screen.add(top, BorderLayout.NORTH);
        JPanel center = card(); center.add(label("CLASIFICACIÓN ACTUAL", 14, GOLD), BorderLayout.NORTH); center.add(welcomeBoard, BorderLayout.CENTER);
        screen.add(center, BorderLayout.CENTER); JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT)); actions.add(start);
        JButton exit = button("Salir", false); exit.addActionListener(e -> closeWindow()); actions.add(exit); screen.add(actions, BorderLayout.SOUTH); return screen;
    }
    private JPanel game() {
        JPanel screen = new JPanel(new BorderLayout(0, 18)); JPanel top = new JPanel(new BorderLayout(20, 8));
        JPanel identity = column(); identity.add(player); identity.add(Box.createVerticalStrut(6)); identity.add(correct); alignLeft(identity);
        top.add(identity, BorderLayout.WEST); JPanel clock = column(); clock.add(timerText); timerBar.setPreferredSize(new Dimension(190, 8));
        clock.add(timerBar); alignLeft(clock); top.add(clock, BorderLayout.CENTER); top.add(score, BorderLayout.EAST); screen.add(top, BorderLayout.NORTH);
        JPanel body = new JPanel(new GridLayout(1, 2, 22, 0)); body.add(characterImage);
        JPanel details = card(); JPanel text = column(); text.add(clueNumber); text.add(Box.createVerticalStrut(16));
        clue.setRows(3); text.add(clue); text.add(Box.createVerticalStrut(12)); text.add(label("¿QUIÉN ES EL PERSONAJE?", 12, MUTED));
        text.add(Box.createVerticalStrut(8)); answer.setPreferredSize(new Dimension(320, 44)); answer.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        answer.getAccessibleContext().setAccessibleName("Respuesta del personaje"); text.add(answer); text.add(Box.createVerticalStrut(12)); text.add(guess);
        JPanel hints = new JPanel(new GridLayout(1, 2, 8, 0)); hints.setOpaque(false); hints.add(more); hints.add(next);
        text.add(Box.createVerticalStrut(12)); text.add(hints); alignLeft(text);
        JScrollPane scroll = new JScrollPane(text); scroll.setBorder(null); scroll.setOpaque(false); scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        details.add(scroll, BorderLayout.CENTER); body.add(details); screen.add(body, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(18, 0)); gameFeedback.setRows(2); bottom.add(gameFeedback, BorderLayout.CENTER);
        bottom.add(exitGame, BorderLayout.EAST); screen.add(bottom, BorderLayout.SOUTH); return screen;
    }
    private JPanel results() {
        JPanel screen = new JPanel(new BorderLayout(0, 16)); JPanel hero = new JPanel(new BorderLayout(24, 0));
        resultImage.setPreferredSize(new Dimension(260, 260)); hero.add(resultImage, BorderLayout.WEST);
        JPanel summary = column(); summary.add(resultTitle); summary.add(Box.createVerticalStrut(16)); summary.add(resultScore);
        summary.add(Box.createVerticalStrut(16)); resultFeedback.setRows(4); summary.add(resultFeedback);
        summary.add(Box.createVerticalStrut(10)); summary.add(label("¿Otra toma? Vuelve a jugar con la misma conexión.", 14, MUTED));
        alignLeft(summary); hero.add(summary, BorderLayout.CENTER); screen.add(hero, BorderLayout.NORTH);
        JPanel board = card(); board.add(label("CLASIFICACIÓN", 14, GOLD), BorderLayout.NORTH); board.add(resultBoard, BorderLayout.CENTER); screen.add(board, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0)); actions.add(restart); actions.add(exitResult); screen.add(actions, BorderLayout.SOUTH); return screen;
    }

    private void render(ClientViewState state) {
        if (!SwingUtilities.isEventDispatchThread()) { throw new IllegalStateException("Actualizar Swing requiere el EDT."); }
        if (state.screen() != Screen.CLOSING) { layout.show(screens, state.screen().name()); }
        status.setText(state.screen() == Screen.CLOSING ? "Cerrando…" : state.connected() ? "● Conectado" : "● Sin conexión");
        status.setForeground(state.connected() ? SUCCESS : MUTED);
        connect.setEnabled(!state.connected() && !state.busy()); name.setEnabled(connect.isEnabled());
        start.setEnabled(state.screen() == Screen.READY && state.connected() && !state.busy());
        restart.setEnabled(state.screen() == Screen.RESULTS && state.connected() && !state.busy());
        boolean playable = state.canPlay(); guess.setEnabled(playable); more.setEnabled(playable && state.clueNumber() < 4);
        next.setEnabled(playable); answer.setEnabled(playable);
        exitGame.setEnabled(state.screen() != Screen.CLOSING); exitResult.setEnabled(state.screen() != Screen.CLOSING);
        welcomeFeedback.setText(state.feedback()); welcomeFeedback.setForeground(state.error() ? CinemaTheme.ERROR : MUTED);
        player.setText("En escena: " + state.playerName()); correct.setText(state.correctGuesses() + " / 3 aciertos");
        score.setText(state.score() + " puntos"); timerText.setText(Countdown.format(state.remainingSeconds()));
        timerText.setForeground(state.remainingSeconds() <= 10 ? CinemaTheme.ERROR : GOLD); timerBar.setValue(state.remainingSeconds());
        timerBar.setForeground(state.remainingSeconds() <= 10 ? CinemaTheme.ERROR : GOLD);
        clue.setText(state.clue()); clueNumber.setText("PISTA " + state.clueNumber() + " DE 4");
        gameFeedback.setText(state.feedback()); gameFeedback.setForeground(state.error() ? CinemaTheme.ERROR : state.feedback().startsWith("Respuesta correcta") ? SUCCESS : MUTED);
        boolean won = state.result().equals("victory"); resultTitle.setText(won ? "¡Una actuación de película!" : "Esta vez cayó el telón");
        resultTitle.setForeground(won ? SUCCESS : CinemaTheme.ERROR); resultScore.setText(state.score() + " puntos · " + state.correctGuesses() + " / 3 aciertos");
        resultFeedback.setText(state.feedback()); welcomeBoard.setRows(state.leaderboard()); resultBoard.setRows(state.leaderboard());
        characterImage.setImage(state.image()); resultImage.setImage(state.image());
        boolean newImage = displayedImage != state.image();
        if (newImage && state.screen() == Screen.PLAYING) { answer.setText(""); }
        if (playable && (!answer.hasFocus()) && (displayed != state.screen() || newImage || !previouslyPlayable)) { answer.requestFocusInWindow(); }
        if (state.screen() == Screen.PLAYING && !visualTimer.isRunning()) { visualTimer.start(); }
        if (state.screen() != Screen.PLAYING) { visualTimer.stop(); }
        displayed = state.screen(); displayedImage = state.image(); previouslyPlayable = playable;
    }
    private void closeWindow() { visualTimer.stop(); controller.exit(this::dispose); }
    private static JPanel column() { JPanel panel = new JPanel(); panel.setOpaque(false); panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS)); return panel; }
    private static JPanel card() { JPanel panel = new JPanel(new BorderLayout(0, 14)); panel.setBackground(PANEL); panel.setBorder(BorderFactory.createEmptyBorder(22, 22, 22, 22)); return panel; }
    private static void alignLeft(JPanel panel) { for (Component child : panel.getComponents()) { if (child instanceof JComponent component) { component.setAlignmentX(Component.LEFT_ALIGNMENT); } } }
    private static JTextArea textArea(int size) {
        JTextArea area = new JTextArea(); area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true); area.setOpaque(false);
        area.setForeground(TEXT); area.setFont(UIManager.getFont("defaultFont").deriveFont((float) size)); area.setFocusable(false); return area;
    }
}
