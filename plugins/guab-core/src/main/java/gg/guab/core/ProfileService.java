package gg.guab.core;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Extension point for the single Profile page. Core owns points and combat
 * stats; feature plugins add their own read-only sections without GuabCore
 * needing a compile-time dependency on them.
 */
public final class ProfileService {

    private final Plugin plugin;
    private final Map<Plugin, Contributor> contributors = new IdentityHashMap<>();

    public ProfileService(Plugin plugin) {
        this.plugin = plugin;
    }

    public void register(Plugin owner, Contributor contributor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(contributor, "contributor");
        synchronized (contributors) {
            contributors.put(owner, contributor);
        }
    }

    public void unregister(Plugin owner) {
        if (owner == null) {
            return;
        }
        synchronized (contributors) {
            contributors.remove(owner);
        }
    }

    /** Every section that can be built for the player, sorted and null-safe. */
    public List<Section> sections(Player player) {
        List<Section> sections = new ArrayList<>();
        List<Contributor> snapshot;
        synchronized (contributors) {
            snapshot = List.copyOf(contributors.values());
        }
        for (Contributor contributor : snapshot) {
            try {
                Section section = contributor.section(player);
                if (section != null && !section.lines().isEmpty()) {
                    sections.add(section);
                }
            } catch (RuntimeException exception) {
                if (plugin != null) {
                    plugin.getLogger().warning(
                            "Profile section failed: " + exception.getMessage());
                }
            }
        }
        sections.sort(Comparator.comparingInt(Section::order)
                .thenComparing(section -> section.title().toString()));
        return List.copyOf(sections);
    }

    /** A read-only block on the Profile page. */
    public record Section(int order, Component title, List<Component> lines) {

        public Section {
            title = title == null ? Component.empty() : title;
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    /** Implemented by a feature plugin; return null to omit the section. */
    public interface Contributor {
        Section section(Player player);
    }
}
