package ec.edu.uide.moviechallenge.udp.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;

public final class UdpImagePanel extends JPanel {
    private BufferedImage image;
    public UdpImagePanel() { setOpaque(false); setPreferredSize(new Dimension(400, 400)); setMinimumSize(new Dimension(160, 160)); }
    public void setImage(BufferedImage value) { image = value; repaint(); }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics); Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(UdpTheme.PANEL); g.fillRoundRect(0, 0, getWidth(), getHeight(), 20, 20);
            if (image == null) {
                g.setFont(getFont().deriveFont(16f)); g.setColor(UdpTheme.MUTED);
                String text = "Tu próxima imagen aparece aquí";
                g.drawString(text, Math.max(12, (getWidth() - g.getFontMetrics().stringWidth(text)) / 2), getHeight() / 2); return;
            }
            // Se conserva la proporción; no se recortan ni se leen recursos locales.
            double scale = Math.min((getWidth() - 20.0) / image.getWidth(), (getHeight() - 20.0) / image.getHeight());
            if (scale <= 0) { return; }
            int width = (int) (image.getWidth() * scale), height = (int) (image.getHeight() * scale);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
        } finally { g.dispose(); }
    }
}
