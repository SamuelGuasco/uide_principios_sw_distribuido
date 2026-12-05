package ec.edu.uide.moviechallenge.tcp;

import java.net.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.catalog.CharacterCatalog;
import ec.edu.uide.moviechallenge.common.game.GameResources;
import ec.edu.uide.moviechallenge.tcp.client.*;
import ec.edu.uide.moviechallenge.tcp.client.ClientViewState.Screen;
import static org.junit.jupiter.api.Assertions.*;

class ClientControllerTest {
    static GameResources resources;
    TcpGameServer server;
    ClientController controller;
    final BlockingQueue<ClientViewState> updates = new LinkedBlockingQueue<>();
    final AtomicReference<ClientViewState> latest = new AtomicReference<>();
    final AtomicBoolean offEdt = new AtomicBoolean();
    @BeforeAll static void load() throws Exception { resources = new GameResources(CharacterCatalog.load(Path.of(".."))); }
    void setup(Duration duration) throws Exception {
        server = new TcpGameServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), resources, duration); server.start();
        controller = new ClientController("localhost", server.port(), SwingUtilities::invokeLater, state -> {
            if (!SwingUtilities.isEventDispatchThread()) { offEdt.set(true); }
            latest.set(state); updates.add(state);
        });
    }
    void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    ClientViewState await(Predicate<ClientViewState> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            ClientViewState state = updates.poll(100, TimeUnit.MILLISECONDS);
            if (state != null && condition.test(state)) { return state; }
        }
        fail("No llegó el estado esperado. Último: " + latest.get()); return null;
    }
    void connectAndStart() throws Exception {
        edt(() -> controller.connect("José")); await(s -> s.screen() == Screen.READY && !s.busy());
        edt(controller::startGame); await(ClientViewState::canPlay);
    }
    String answer() {
        String clue = latest.get().clue();
        return resources.catalog().characters().stream().filter(c -> c.clues().contains(clue)).findFirst().orElseThrow().name();
    }
    @AfterEach void cleanup() throws Exception {
        if (controller != null) {
            boolean alreadyClosing = latest.get() != null && latest.get().screen() == Screen.CLOSING;
            CountDownLatch closed = new CountDownLatch(1); edt(() -> controller.exit(closed::countDown));
            // Una prueba que ya cerró la ventana no vuelve a invocar su callback.
            if (!alreadyClosing) { assertTrue(closed.await(3, TimeUnit.SECONDS)); }
        }
        if (server != null) { server.close(); }
        assertFalse(offEdt.get());
    }

    @Test void welcomeDoesNotStartTimerAndAllUiCallbacksUseEdt() throws Exception {
        setup(Duration.ofSeconds(10)); edt(() -> controller.connect("José"));
        ClientViewState ready = await(s -> s.screen() == Screen.READY && !s.busy());
        assertEquals(0, ready.remainingSeconds()); assertTrue(ready.leaderboard().isEmpty()); assertFalse(ready.canPlay());
        edt(controller::tick); assertEquals(Screen.READY, latest.get().screen());
        edt(controller::startGame); ClientViewState playing = await(ClientViewState::canPlay);
        assertNotNull(playing.image()); assertEquals(1, playing.clueNumber()); assertEquals(0, playing.score());
    }

    @ParameterizedTest @ValueSource(strings = {"", " ", "x1234567890123456789012345678901234567890"})
    void invalidNamesStayOnWelcome(String name) throws Exception {
        setup(Duration.ofSeconds(10)); edt(() -> controller.connect(name));
        ClientViewState state = await(ClientViewState::error); assertFalse(state.connected()); assertFalse(state.busy());
    }

    @Test void invalidGuessDoesNotSendAndActionsLockUntilResponse() throws Exception {
        setup(Duration.ofSeconds(10)); connectAndStart();
        edt(() -> controller.guess(" ")); ClientViewState invalid = await(ClientViewState::error);
        assertTrue(invalid.canPlay());
        edt(() -> { controller.more(); assertTrue(controller.snapshot().busy()); controller.next(); });
        ClientViewState hint = await(s -> s.canPlay() && s.clueNumber() == 2); assertEquals(0, hint.score());
        edt(() -> controller.guess("Incorrecto"));
        ClientViewState wrong = await(s -> s.canPlay() && s.error()); assertTrue(wrong.feedback().contains("incorrecta"));
        String answer = answer(); edt(() -> controller.guess(answer));
        ClientViewState correct = await(s -> s.canPlay() && s.correctGuesses() == 1); assertEquals(75, correct.score());
    }

    @Test void victoryResultsLeaderboardAndRestartKeepIdentity() throws Exception {
        setup(Duration.ofSeconds(10)); connectAndStart();
        for (int i = 1; i <= 3; i++) {
            String answer = answer(); edt(() -> controller.guess(answer)); int count = i;
            await(s -> s.correctGuesses() == count && !s.busy());
        }
        ClientViewState result = latest.get(); assertEquals(Screen.RESULTS, result.screen()); assertEquals("victory", result.result());
        assertEquals(300, result.score()); assertEquals(1, result.leaderboard().size()); assertNotNull(result.image());
        edt(controller::restart); ClientViewState restarted = await(ClientViewState::canPlay);
        assertEquals("José", restarted.playerName()); assertEquals(0, restarted.score()); assertEquals(0, restarted.correctGuesses());
    }

    @Test void automaticDefeatAndDisconnectReturnToConnectionScreen() throws Exception {
        setup(Duration.ofMillis(350)); connectAndStart();
        ClientViewState result = await(s -> s.screen() == Screen.RESULTS);
        assertEquals("defeat", result.result()); assertFalse(result.canPlay());
        edt(controller::tick); assertEquals(Screen.RESULTS, latest.get().screen());
        server.close(); ClientViewState disconnected = await(s -> s.screen() == Screen.WELCOME && !s.connected());
        assertTrue(disconnected.error()); assertFalse(disconnected.busy());
    }

    @Test void localCountdownAtZeroWaitsForServerResult() throws Exception {
        setup(Duration.ofSeconds(10)); AtomicLong now = new AtomicLong();
        controller = new ClientController("localhost", server.port(), SwingUtilities::invokeLater, state -> {
            latest.set(state); updates.add(state);
        }, new Countdown(now::get));
        connectAndStart(); now.set(TimeUnit.SECONDS.toNanos(61)); edt(controller::tick);
        ClientViewState zero = await(s -> s.screen() == Screen.PLAYING && s.remainingSeconds() == 0);
        assertFalse(zero.canPlay()); assertEquals("", zero.result()); assertTrue(zero.feedback().contains("Esperando"));
    }

    @Test void exitWhileRequestPendingSendsQuitAndClosesWithoutBlockingEdt() throws Exception {
        setup(Duration.ofSeconds(10)); connectAndStart(); CountDownLatch closed = new CountDownLatch(1);
        edt(() -> { controller.more(); controller.exit(closed::countDown); });
        assertTrue(closed.await(3, TimeUnit.SECONDS)); assertEquals(Screen.CLOSING, latest.get().screen());
        assertEquals(0, server.leaderboard().size());
    }
}
