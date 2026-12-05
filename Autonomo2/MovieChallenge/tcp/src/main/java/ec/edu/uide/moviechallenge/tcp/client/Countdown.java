package ec.edu.uide.moviechallenge.tcp.client;

import java.util.function.LongSupplier;

/** Estimación visual: llegar a cero no decide el resultado de la partida. */
public final class Countdown {
    private final LongSupplier clock;
    private long deadline;
    private boolean running;
    public Countdown() { this(System::nanoTime); }
    public Countdown(LongSupplier clock) { this.clock = clock; }
    public void synchronize(int seconds) { deadline = clock.getAsLong() + seconds * 1_000_000_000L; running = true; }
    public int remaining() {
        if (!running) { return 0; }
        return (int) ((Math.max(0, deadline - clock.getAsLong()) + 999_999_999L) / 1_000_000_000L);
    }
    public void stop() { running = false; }
    public static String format(int seconds) { return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60); }
}
