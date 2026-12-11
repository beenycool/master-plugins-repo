package gg.guab.items;

import gg.guab.core.ActivityService;
import gg.guab.core.PointsService;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The pub quiz. A question goes out in chat; the first correct answer wins points.
 */
public final class PubQuiz implements Listener {

    private final GuabItemsPlugin plugin;
    private final List<QuizQuestion> questions = new ArrayList<>();
    private BukkitTask task;
    /** The live question and its per-question two-guess budget. */
    private final AtomicReference<Round> active = new AtomicReference<>();
    private volatile long startedAt;
    private volatile long lastFinishedAt;
    private String lastQuestion;

    public PubQuiz(GuabItemsPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        loadQuestions();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        lastFinishedAt = System.currentTimeMillis();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        active.set(null);
    }

    public boolean isActive() {
        return active.get() != null;
    }

    /** Re-reads the question list without interrupting a question already asked. */
    public void reloadQuestions() {
        loadQuestions();
    }

    public void begin(CommandSender sender) {
        if (!plugin.getConfig().getBoolean("pub.quiz.enabled", true)) {
            sender.sendMessage(prefix().append(Component.text("The pub quiz is closed.", NamedTextColor.RED)));
            return;
        }
        if (active.get() != null) {
            sender.sendMessage(prefix().append(Component.text("A question is already running.",
                    NamedTextColor.YELLOW)));
            return;
        }
        if (questions.isEmpty()) {
            sender.sendMessage(prefix().append(Component.text("The quiz sheet is blank tonight.",
                    NamedTextColor.RED)));
            return;
        }
        ask(true);
    }

    /** {@code /quiz stop}: cancel the current question without replacing it. */
    public void stopBy(CommandSender sender, String sourceName) {
        Round round = active.getAndSet(null);
        if (round == null) {
            sender.sendMessage(prefix().append(Component.text("No question is running.",
                    NamedTextColor.YELLOW)));
            return;
        }
        QuizQuestion question = round.question();
        lastFinishedAt = System.currentTimeMillis();
        Bukkit.broadcast(prefix().append(Component.text(
                "Quiz stopped by " + sourceName + ". The answer was " + question.displayAnswer() + ".",
                NamedTextColor.GRAY)));
    }

    /** {@code /quiz skip}: reveal the current answer and ask the next question. */
    public void skip(CommandSender sender) {
        if (!plugin.getConfig().getBoolean("pub.quiz.enabled", true)) {
            sender.sendMessage(prefix().append(Component.text("The pub quiz is closed.", NamedTextColor.RED)));
            return;
        }
        Round round = active.getAndSet(null);
        if (round != null) {
            Bukkit.broadcast(prefix().append(Component.text(
                    "Question skipped. The answer was " + round.question().displayAnswer() + ".",
                    NamedTextColor.GRAY)));
        }
        lastFinishedAt = System.currentTimeMillis();
        if (questions.isEmpty()) {
            sender.sendMessage(prefix().append(Component.text("The quiz sheet is blank tonight.",
                    NamedTextColor.RED)));
            return;
        }
        ask(true);
    }

    /** {@code /quiz status}: report the live question or the countdown to the next one. */
    public void status(CommandSender sender) {
        long now = System.currentTimeMillis();
        Round round = active.get();
        if (round != null) {
            QuizQuestion question = round.question();
            int timeout = timeoutSeconds();
            long remaining = Math.max(0L, startedAt + timeout * 1000L - now) / 1000L;
            sender.sendMessage(prefix().append(Component.text(
                    "Running: " + question.question() + " (" + remaining + "s left).",
                    NamedTextColor.WHITE)));
            sender.sendMessage(prefix().append(Component.text(
                    "Accepted answer: " + String.join(" / ", question.answers()), NamedTextColor.GRAY)));
            return;
        }
        if (!plugin.getConfig().getBoolean("pub.quiz.enabled", true)) {
            sender.sendMessage(prefix().append(Component.text("The pub quiz is closed.",
                    NamedTextColor.RED)));
            return;
        }
        long due = lastFinishedAt + intervalSeconds() * 1000L;
        long remaining = Math.max(0L, due - now) / 1000L;
        sender.sendMessage(prefix().append(Component.text(
                "No question running. Next one in " + remaining + "s (" + questions.size()
                        + " questions loaded).", NamedTextColor.GRAY)));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Round round = active.get();
        if (round != null) {
            if (now - startedAt > timeoutSeconds() * 1000L && active.compareAndSet(round, null)) {
                lastFinishedAt = now;
                autoBroadcast(prefix().append(Component.text(
                        "Time! The answer was " + round.question().displayAnswer() + ".",
                        NamedTextColor.GRAY)));
            }
            return;
        }
        if (!plugin.getConfig().getBoolean("pub.quiz.enabled", true)) {
            return;
        }
        if (questions.isEmpty() || Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        long due = lastFinishedAt + intervalSeconds() * 1000L;
        if (now >= due) {
            if (!ask(false)) {
                // Everyone online is in a battle pit or the cinema; try again
                // next interval instead of shouting into the void.
                lastFinishedAt = now;
            }
        }
    }

    /**
     * Asks a question. Automatic questions only reach players whose activity
     * does not suppress ambient pub chatter; a manual /quiz start still uses
     * server chat for everyone.
     *
     * @return false when an automatic question had no eligible audience
     */
    private boolean ask(boolean manual) {
        QuizQuestion question = pick();
        if (question == null) {
            return false;
        }
        Component line = prefix()
                .append(Component.text("Question: ", NamedTextColor.GOLD))
                .append(Component.text(question.question(), NamedTextColor.WHITE))
                .append(Component.text("  (", NamedTextColor.DARK_GRAY))
                .append(Component.text("first correct answer wins " + reward()
                        + " points · two guesses each", NamedTextColor.GRAY))
                .append(Component.text(")", NamedTextColor.DARK_GRAY));
        if (manual) {
            Bukkit.broadcast(line);
        } else if (!autoBroadcast(line)) {
            return false;
        }
        // A new round means a new budget: every UUID starts with two guesses.
        active.set(new Round(question, new QuizAttempts()));
        startedAt = System.currentTimeMillis();
        lastQuestion = question.question();
        return true;
    }

    /**
     * Sends an automatic quiz line only to players whose activity does not
     * suppress ambient pub chatter.
     *
     * @return true when at least one player received it
     */
    private boolean autoBroadcast(Component line) {
        ActivityService activity = activity();
        boolean sent = false;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (activity != null && activity.suppresses(player.getUniqueId(),
                    ActivityService.ActivityFlags::suppressPranks)) {
                continue;
            }
            player.sendMessage(line);
            sent = true;
        }
        return sent;
    }

    private ActivityService activity() {
        return Bukkit.getServicesManager().load(ActivityService.class);
    }

    private QuizQuestion pick() {
        if (questions.isEmpty()) {
            return null;
        }
        if (questions.size() == 1) {
            return questions.get(0);
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            QuizQuestion candidate = questions.get(ThreadLocalRandom.current().nextInt(questions.size()));
            if (!candidate.question().equals(lastQuestion)) {
                return candidate;
            }
        }
        return questions.get(ThreadLocalRandom.current().nextInt(questions.size()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Round round = active.get();
        if (round == null) {
            return;
        }
        String message = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (message.isEmpty() || message.startsWith("/")) {
            return;
        }
        Player sender = event.getPlayer();
        // Count the guess before comparing: a wrong second answer still uses
        // the player's last chance. A third message is ignored silently.
        QuizAttempts.Result attempt = round.attempts().record(sender.getUniqueId());
        if (attempt == QuizAttempts.Result.EXHAUSTED) {
            return;
        }
        QuizQuestion question = round.question();
        if (!question.matches(message)) {
            if (attempt == QuizAttempts.Result.FINAL) {
                sender.sendMessage(prefix().append(Component.text(
                        "That's your two guesses. No more for this one.",
                        NamedTextColor.GRAY)));
            }
            return;
        }
        // Single-winner CAS: the first correct answer closes the round, and
        // every later correct answer fails this swap.
        if (!active.compareAndSet(round, null)) {
            return;
        }
        lastFinishedAt = System.currentTimeMillis();
        int reward = reward();

        // The chat event is async; award on the main thread.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            PointsService points = points();
            if (points != null) {
                points.add(sender.getUniqueId(), reward, "Quiz (reward)");
            }
            if (sender.isOnline()) {
                GuabSounds.play(sender, GuabSounds.QUIZ_CORRECT, 1.0f, 1.0f);
            }
            Bukkit.broadcast(prefix()
                    .append(Component.text(sender.getName(), NamedTextColor.WHITE))
                    .append(Component.text(" got it — ", NamedTextColor.GRAY))
                    .append(Component.text(question.displayAnswer(), NamedTextColor.GOLD))
                    .append(Component.text("  (+" + reward + " points)", NamedTextColor.GRAY)));
        });
    }

    private int reward() {
        int reward = Math.max(1, plugin.getConfig().getInt("pub.quiz.reward", 100));
        PubManager pub = plugin.pub();
        if (pub != null && pub.happyHourActive()) {
            reward *= Math.max(1,
                    plugin.getConfig().getInt("pub.happy-hour.quiz-reward-multiplier", 2));
        }
        return reward;
    }

    private int intervalSeconds() {
        return Math.max(60, plugin.getConfig().getInt("pub.quiz.interval-seconds", 600));
    }

    private int timeoutSeconds() {
        return Math.max(10, plugin.getConfig().getInt("pub.quiz.timeout-seconds", 90));
    }

    private void loadQuestions() {
        questions.clear();
        for (String raw : plugin.getConfig().getStringList("pub.quiz.questions")) {
            QuizQuestion parsed = QuizQuestion.parse(raw);
            if (parsed != null) {
                questions.add(parsed);
            }
        }
    }

    private PointsService points() {
        var registration = Bukkit.getServicesManager().getRegistration(PointsService.class);
        return registration == null ? null : registration.getProvider();
    }

    private Component prefix() {
        return Component.text("[Pub Quiz] ", NamedTextColor.GOLD);
    }

    /** One question plus the guess budget that belongs only to that question. */
    private record Round(QuizQuestion question, QuizAttempts attempts) {
    }
}
