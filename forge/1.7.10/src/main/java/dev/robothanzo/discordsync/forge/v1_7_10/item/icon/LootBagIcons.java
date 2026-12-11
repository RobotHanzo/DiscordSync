package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import dev.robothanzo.discordsync.core.item.IconSpec;
import dev.robothanzo.discordsync.core.item.IconSpec.Layer;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The picture of an Enhanced LootBags bag. Every loot group has its own bag, and the mod picks it on the client from
 * the group's {@code LootbagIcon} (a texture name such as {@code enhancedlootbags:ae2}); the mod's jar only ships the
 * plain {@code lootbag_generic} bag, the group pictures come from the modpack. A server cannot ask the client's icon
 * code, so the group is looked up in the mod's own config file the same way the mod does.
 */
final class LootBagIcons {

    static final String REGISTRY = "enhancedlootbags:lootbag";
    private static final String GENERIC = "enhancedlootbags:items/lootbag_generic";

    private static final Object LOCK = new Object();
    private static Path cachedFile;
    private static long cachedStamp = Long.MIN_VALUE;
    private static Map<Integer, String> cachedIcons = Collections.emptyMap();

    private LootBagIcons() {
    }

    static boolean is(String registry) {
        return REGISTRY.equalsIgnoreCase(registry);
    }

    /** The bag of the stack's loot group (its damage value); the plain bag for a group with no picture of its own. */
    static IconSpec resolve(int meta) {
        return resolve(meta, Paths.get("config", "EnhancedLootBags", "LootBags.xml"));
    }

    static IconSpec resolve(int meta, Path config) {
        String icon = icons(config).get(Integer.valueOf(meta));
        if (icon == null || icon.isEmpty()) {
            return IconSpec.sprite(Layer.of(GENERIC));
        }
        // The group's own texture first; the plain bag when the textures of this modpack are not available.
        return IconSpec.sprite(Layer.of(ItemIcons.qualify("items", icon, "enhancedlootbags"), GENERIC));
    }

    /** Group id to the {@code LootbagIcon} of that group, for the groups that have one. */
    static Map<Integer, String> icons(Path config) {
        synchronized (LOCK) {
            long stamp = stamp(config);
            if (config.equals(cachedFile) && stamp == cachedStamp) {
                return cachedIcons;
            }
            cachedIcons = stamp == Long.MIN_VALUE ? Collections.<Integer, String>emptyMap() : read(config);
            cachedFile = config;
            cachedStamp = stamp;
            return cachedIcons;
        }
    }

    private static long stamp(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis() * 31 + Files.size(file);
        } catch (IOException | RuntimeException e) {
            return Long.MIN_VALUE;
        }
    }

    private static Map<Integer, String> read(Path file) {
        Map<Integer, String> icons = new HashMap<Integer, String>();
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        try (InputStream in = Files.newInputStream(file)) {
            XMLStreamReader xml = factory.createXMLStreamReader(in);
            try {
                while (xml.hasNext()) {
                    if (xml.next() == XMLStreamConstants.START_ELEMENT && "LootGroup".equals(xml.getLocalName())) {
                        String id = xml.getAttributeValue(null, "GroupMetaID");
                        String icon = xml.getAttributeValue(null, "LootbagIcon");
                        if (id != null && icon != null && !icon.trim().isEmpty()) {
                            icons.put(Integer.valueOf(id.trim()), icon.trim());
                        }
                    }
                }
            } finally {
                xml.close();
            }
        } catch (IOException | XMLStreamException | RuntimeException e) {
            return icons; // an unreadable or half-written file: what was read so far, the plain bag for the rest
        }
        return icons;
    }
}
