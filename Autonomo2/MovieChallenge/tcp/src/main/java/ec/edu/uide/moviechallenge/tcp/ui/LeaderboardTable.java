package ec.edu.uide.moviechallenge.tcp.ui;

import java.awt.*;
import java.util.List;
import javax.swing.*;
import javax.swing.table.*;
import ec.edu.uide.moviechallenge.tcp.client.ClientViewState.LeaderboardRow;

public final class LeaderboardTable extends JPanel {
    private final DefaultTableModel model = new DefaultTableModel(new String[] {"Posición", "Jugador", "Puntos", "Aciertos", "Resultado"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JLabel empty = CinemaTheme.label("Todavía no hay partidas completadas.", 14, CinemaTheme.MUTED);
    private List<LeaderboardRow> previous = List.of();
    public LeaderboardTable() {
        super(new BorderLayout(0, 10)); setOpaque(false);
        JTable table = new JTable(model); table.setRowHeight(32); table.setFillsViewportHeight(true);
        table.setShowGrid(false); table.getTableHeader().setReorderingAllowed(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.getColumnModel().getColumn(1).setPreferredWidth(180);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer(); renderer.putClientProperty("html.disable", true);
        table.setDefaultRenderer(Object.class, renderer);
        JScrollPane scroll = new JScrollPane(table); scroll.setPreferredSize(new Dimension(600, 170));
        scroll.setBorder(BorderFactory.createLineBorder(new Color(49, 64, 86)));
        add(scroll, BorderLayout.CENTER); add(empty, BorderLayout.SOUTH);
    }
    public void setRows(List<LeaderboardRow> rows) {
        empty.setVisible(rows.isEmpty());
        if (previous.equals(rows)) { return; }
        previous = List.copyOf(rows); model.setRowCount(0); int position = 1;
        for (LeaderboardRow row : rows) {
            model.addRow(new Object[] {position++, row.playerName(), row.score(), row.correctGuesses() + " / 3",
                    row.result().equals("victory") ? "Victoria" : "Derrota"});
        }
    }
}
