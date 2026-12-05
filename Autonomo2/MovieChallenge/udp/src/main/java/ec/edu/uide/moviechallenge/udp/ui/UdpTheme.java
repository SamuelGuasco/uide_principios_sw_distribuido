package ec.edu.uide.moviechallenge.udp.ui;

import java.awt.*;
import javax.swing.*;
import com.formdev.flatlaf.FlatDarkLaf;

/** Misma identidad visual que TCP, sin depender de su módulo ni modificar su GUI. */
public final class UdpTheme {
    public static final Color BACKGROUND = Color.decode("#101827"), PANEL = Color.decode("#202C40"),
            GOLD = Color.decode("#D6AB57"), TEXT = Color.decode("#F1F5F9"), MUTED = Color.decode("#94A3B8"),
            SUCCESS = Color.decode("#22C55E"), FAILURE = Color.decode("#EF4444");
    private UdpTheme() { }
    public static void install() {
        FlatDarkLaf.setup();
        String family = java.util.Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
                .contains("Segoe UI") ? "Segoe UI" : Font.SANS_SERIF;
        UIManager.put("defaultFont", new Font(family, Font.PLAIN, 15));
        UIManager.put("Panel.background", BACKGROUND); UIManager.put("Label.foreground", TEXT);
        UIManager.put("TextField.background", PANEL); UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", GOLD); UIManager.put("Component.focusColor", GOLD);
        UIManager.put("Button.arc", 16); UIManager.put("TextComponent.arc", 14); UIManager.put("Component.arc", 16);
        UIManager.put("Button.background", PANEL); UIManager.put("Button.foreground", TEXT);
    }
    public static JLabel label(String text, int size, Color color) {
        JLabel label = new JLabel(text); label.putClientProperty("html.disable", true);
        label.setFont(UIManager.getFont("defaultFont").deriveFont((float) size)); label.setForeground(color); return label;
    }
    public static JButton button(String text, boolean primary) {
        JButton button = new JButton(text); button.setMargin(new Insets(12, 18, 12, 18));
        if (primary) { button.setBackground(GOLD); button.setForeground(BACKGROUND); button.setFont(button.getFont().deriveFont(Font.BOLD)); }
        return button;
    }
}
