package ec.edu.uide.moviechallenge.tcp;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import ec.edu.uide.moviechallenge.tcp.client.Countdown;
import static org.junit.jupiter.api.Assertions.*;

class CountdownTest {
    @Test void displaySynchronizesRoundsUpAndNeverGoesNegative() {
        AtomicLong now = new AtomicLong(); Countdown countdown = new Countdown(now::get);
        countdown.synchronize(60); assertEquals(60, countdown.remaining());
        now.set(1_000_000_001L); assertEquals(59, countdown.remaining());
        countdown.synchronize(10); assertEquals(10, countdown.remaining());
        now.addAndGet(11_000_000_000L); assertEquals(0, countdown.remaining());
        countdown.synchronize(60); assertEquals("01:00", Countdown.format(countdown.remaining()));
        countdown.stop(); assertEquals(0, countdown.remaining());
        assertEquals("00:09", Countdown.format(9));
    }
}
