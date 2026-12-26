package com.aelion.plugins.signs.paper.v26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class PaperTextParserTest {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    @Test
    void parsesLegacyAmpersandAndSectionCodesWithLegacyResetSemantics() {
        Component comp = PaperTextParser.parse("&a&lOnline &cFull");
        assertEquals("Online Full", PLAIN.serialize(comp));

        // Legacy color codes reset bold decoration on subsequent segments
        String mm = PaperTextParser.toMiniMessage("&a&lOnline &cFull");
        assertTrue(mm.contains("<green><bold>Online "));
        assertTrue(mm.contains("<!b><!i><!u><!st><!obf><red>Full"));

        Component section = PaperTextParser.parse("\u00A7bAelion \u00A77Cloud");
        assertEquals("Aelion Cloud", PLAIN.serialize(section));
    }

    @Test
    void parsesMiniMessageGradientHexAndBold() {
        Component gradient = PaperTextParser.parse("<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>");
        assertEquals("Aelion", PLAIN.serialize(gradient));
        assertFalse(gradient.children().isEmpty(), "Gradient should produce per-character styled children");

        Component hex = PaperTextParser.parse("<#ff5500><bold>Arena-1</bold>");
        assertEquals("Arena-1", PLAIN.serialize(hex));
        assertEquals(TextColor.color(0xFF5500), hex.color());
        assertEquals(TextDecoration.State.TRUE, hex.decoration(TextDecoration.BOLD));
    }

    @Test
    void parsesMixedLegacyAndMiniMessageCleanly() {
        Component mixed = PaperTextParser.parse("&7[<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>&7] &a5&7/&f20");
        assertEquals("[Aelion] 5/20", PLAIN.serialize(mixed));
    }

    @Test
    void parsesLegacyHexAndSpigotHexFormats() {
        Component ampHex = PaperTextParser.parse("&#12ab34Custom");
        assertEquals("Custom", PLAIN.serialize(ampHex));
        assertTrue(PaperTextParser.toMiniMessage("&#12ab34Custom").contains("<#12ab34>Custom"));

        Component spigotHex = PaperTextParser.parse("\u00A7x\u00A71\u00A72\u00A7a\u00A7b\u00A73\u00A74Spigot");
        assertEquals("Spigot", PLAIN.serialize(spigotHex));
        assertTrue(PaperTextParser.toMiniMessage("\u00A7x\u00A71\u00A72\u00A7a\u00A7b\u00A73\u00A74Spigot").contains("<#12ab34>Spigot"));
    }

    @Test
    void preservesLiteralAmpersandsAndHandlesEmpty() {
        assertEquals(Component.empty(), PaperTextParser.parse(null));
        assertEquals(Component.empty(), PaperTextParser.parse(""));

        Component literal = PaperTextParser.parse("Tom & Jerry");
        assertEquals("Tom & Jerry", PLAIN.serialize(literal));

        Component colored = PaperTextParser.parse("&aGreen");
        assertNotNull(colored);
        assertNotEquals(NamedTextColor.RED, colored.color());
    }
}
