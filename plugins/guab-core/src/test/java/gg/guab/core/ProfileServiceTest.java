package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileServiceTest {

    private static Plugin owner() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] { Plugin.class },
                (proxy, method, args) -> null);
    }

    private static Player player() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class },
                (proxy, method, args) -> null);
    }

    @Test
    void sectionsAreSortedByOrderAndDroppedWhenUnregistered() {
        ProfileService service = new ProfileService(null);
        Plugin first = owner();
        Plugin second = owner();
        service.register(first, player -> new ProfileService.Section(
                30, Component.text("Casino"), List.of(Component.text("Hands 2"))));
        service.register(second, player -> new ProfileService.Section(
                10, Component.text("Pub"), List.of(Component.text("Pints 3"))));

        List<ProfileService.Section> sections = service.sections(player());
        assertEquals(List.of("Pub", "Casino"), sections.stream()
                .map(section -> PlainTextComponentSerializer.plainText().serialize(section.title()))
                .toList());

        service.unregister(first);
        assertEquals(List.of("Pub"), service.sections(player()).stream()
                .map(section -> PlainTextComponentSerializer.plainText().serialize(section.title()))
                .toList());
    }

    @Test
    void nullAndEmptySectionsAreIgnored() {
        ProfileService service = new ProfileService(null);
        Plugin owner = owner();
        service.register(owner, player -> null);
        service.register(owner(), player -> new ProfileService.Section(
                1, Component.text("Empty"), List.of()));

        assertTrue(service.sections(player()).isEmpty());
    }

    @Test
    void aBrokenContributorDoesNotHideTheOtherSections() {
        ProfileService service = new ProfileService(null);
        service.register(owner(), player -> {
            throw new IllegalStateException("broken section");
        });
        service.register(owner(), player -> new ProfileService.Section(
                10, Component.text("Pub"), List.of(Component.text("Pints 3"))));

        List<ProfileService.Section> sections = service.sections(player());

        assertEquals(1, sections.size());
        assertEquals("Pub", PlainTextComponentSerializer.plainText()
                .serialize(sections.getFirst().title()));
    }

    @Test
    void reRegisteringAnOwnerReplacesItsSection() {
        ProfileService service = new ProfileService(null);
        Plugin owner = owner();
        service.register(owner, player -> new ProfileService.Section(
                1, Component.text("Old"), List.of(Component.text("stale"))));
        service.register(owner, player -> new ProfileService.Section(
                2, Component.text("New"), List.of(Component.text("fresh"))));

        List<ProfileService.Section> sections = service.sections(player());
        assertEquals(1, sections.size());
        assertEquals("New", PlainTextComponentSerializer.plainText()
                .serialize(sections.getFirst().title()));
    }
}
