package ec.edu.uide.moviechallenge.tcp.client;

import java.awt.image.BufferedImage;
import java.util.List;

/** Instantánea para la vista; no contiene respuestas ni recursos del catálogo local. */
public record ClientViewState(Screen screen, String playerName, boolean connected, boolean busy,
                              int remainingSeconds, int score, int correctGuesses, String clue, int clueNumber,
                              BufferedImage image, String feedback, boolean error, String result,
                              List<LeaderboardRow> leaderboard) {
    public enum Screen { WELCOME, READY, PLAYING, RESULTS, CLOSING }
    public record LeaderboardRow(String playerName, int score, int correctGuesses, String result) { }
    public ClientViewState { leaderboard = List.copyOf(leaderboard); }
    public boolean canPlay() { return screen == Screen.PLAYING && connected && !busy && remainingSeconds > 0; }
}
