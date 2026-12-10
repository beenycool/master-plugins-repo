package gg.guab.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ProfileDialogFormatTest {

    @Test
    void sectionValuesDoNotInheritTheHeadingBold() {
        Component block = ProfileDialog.sectionBlock(new ProfileService.Section(
                10, Component.text("Pub"), List.of(
                        Component.text("3 pints", NamedTextColor.WHITE),
                        Component.text("Tipsy", NamedTextColor.GRAY))));

        List<Component> children = block.children();
        assertEquals(5, children.size());
        assertEquals(TextDecoration.State.TRUE,
                children.get(0).decoration(TextDecoration.BOLD));
        assertNotEquals(TextDecoration.State.TRUE,
                block.decoration(TextDecoration.BOLD),
                "the block root must not carry bold into every value");
        assertNotEquals(TextDecoration.State.TRUE,
                children.get(2).decoration(TextDecoration.BOLD),
                "the first value must not inherit the heading bold");
        assertNotEquals(TextDecoration.State.TRUE,
                children.get(4).decoration(TextDecoration.BOLD),
                "the second value must not inherit the heading bold");
    }

    @Test
    void sectionHeadingKeepsAContributorColour() {
        Component block = ProfileDialog.sectionBlock(new ProfileService.Section(
                10, Component.text("Pub", NamedTextColor.AQUA), List.of()));

        assertEquals(NamedTextColor.AQUA, block.children().get(0).color());
        assertEquals(TextDecoration.State.TRUE,
                block.children().get(0).decoration(TextDecoration.BOLD));
    }

    @Test
    void sectionHeadingDefaultsToGold() {
        Component block = ProfileDialog.sectionBlock(new ProfileService.Section(
                10, Component.text("Pub"), List.of()));

        assertEquals(NamedTextColor.GOLD, block.children().get(0).color());
    }

    @Test
    void identityOnlyBoldsTheName() {
        Component identity = ProfileDialog.identityLine("Steve", 57);
        List<Component> children = identity.children();

        assertEquals(3, children.size());
        assertEquals(TextDecoration.State.TRUE,
                children.get(0).decoration(TextDecoration.BOLD));
        assertNotEquals(TextDecoration.State.TRUE,
                identity.decoration(TextDecoration.BOLD),
                "the separator and rank tag must not inherit the name bold");
        assertNotEquals(TextDecoration.State.TRUE,
                children.get(1).decoration(TextDecoration.BOLD));
        assertNotEquals(TextDecoration.State.TRUE,
                children.get(2).decoration(TextDecoration.BOLD));
    }
}
