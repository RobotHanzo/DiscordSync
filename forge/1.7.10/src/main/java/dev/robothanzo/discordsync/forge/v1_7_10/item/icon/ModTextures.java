package dev.robothanzo.discordsync.forge.v1_7_10.item.icon;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds the textures a mod really ships. A modded item's registry name ({@code ThermalFoundation:material}) says
 * little about where its picture is: the folder under {@code assets/} is usually the mod id in lower case, often
 * something else entirely ({@code TConstruct} keeps its files in {@code tinker}), and file names rarely match case for
 * case. So instead of guessing paths blindly, the textures inside the mod's own jar (or folder) are listed once and
 * the guesses are checked against that list.
 */
public final class ModTextures {

    private static final String PREFIX = "assets/";

    /** What one jar or folder holds. */
    static final class Root {
        /** The asset folders (resource domains) in the order the files were listed. */
        final Set<String> domains = new LinkedHashSet<String>();
        /** {@code domain:path} in lower case to {@code domain:path} as it is written in the file. */
        final Map<String, String> byKey = new HashMap<String, String>();
        /** Lower case file name to its real {@code domain:path}, or null when several files share the name. */
        final Map<String, String> byFileName = new HashMap<String, String>();

        private static final String AMBIGUOUS = "\0ambiguous";

        private void add(String domain, String path) {
            domains.add(domain);
            String real = domain + ":" + path;
            byKey.put(real.toLowerCase(Locale.ROOT), real);
            int slash = path.lastIndexOf('/');
            String key = domain.toLowerCase(Locale.ROOT) + ":" + path.substring(slash + 1).toLowerCase(Locale.ROOT);
            String known = byFileName.get(key);
            byFileName.put(key, known == null || known.equals(real) ? real : AMBIGUOUS);
        }

        boolean isEmpty() {
            return domains.isEmpty();
        }

        /**
         * The real texture names for a name the mod might have used, most likely first.
         *
         * @param folder   {@code items} or {@code blocks}
         * @param name     {@code path} or {@code domain:path}
         * @param homes    domains to try, in order, for a name that has none
         */
        List<String> find(String folder, String name, List<String> homes) {
            Set<String> found = new LinkedHashSet<String>();
            String lower = name.toLowerCase(Locale.ROOT);
            int colon = lower.indexOf(':');
            if (colon >= 0) {
                lookup(found, lower.substring(0, colon), folder + "/" + lower.substring(colon + 1));
                return new ArrayList<String>(found);
            }
            for (String home : homes) {
                lookup(found, home.toLowerCase(Locale.ROOT), folder + "/" + lower);
            }
            for (String domain : domains) {
                lookup(found, domain.toLowerCase(Locale.ROOT), folder + "/" + lower);
            }
            // A file somewhere below the folder (tools/pickaxe.png) when nothing else in the mod is called that.
            if (found.isEmpty() && lower.indexOf('/') < 0) {
                for (String domain : domains) {
                    String real = byFileName.get(domain.toLowerCase(Locale.ROOT) + ":" + lower);
                    if (real != null && !real.equals(AMBIGUOUS) && real.contains(":" + folder + "/")) {
                        found.add(real);
                    }
                }
            }
            return new ArrayList<String>(found);
        }

        private void lookup(Set<String> out, String domain, String path) {
            String real = byKey.get(domain + ":" + path);
            if (real != null) {
                out.add(real);
            }
        }
    }

    private static final Root NOTHING = new Root();
    private static final Map<String, Root> CACHE = new ConcurrentHashMap<String, Root>();

    private ModTextures() {
    }

    /** The textures inside a mod's jar or folder; empty when it cannot be read. Remembered after the first look. */
    static Root of(File source) {
        if (source == null) {
            return NOTHING;
        }
        String key = source.getAbsolutePath();
        Root known = CACHE.get(key);
        if (known == null) {
            known = scan(source);
            CACHE.put(key, known);
        }
        return known;
    }

    static Root scan(File source) {
        Root root = new Root();
        try {
            if (source.isDirectory()) {
                scanDirectory(source, root);
            } else if (source.isFile()) {
                try (ZipFile zip = new ZipFile(source)) {
                    for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                        ZipEntry entry = entries.nextElement();
                        if (!entry.isDirectory()) {
                            consider(root, entry.getName());
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return NOTHING; // an unreadable mod file just means its items get no icon
        }
        return root;
    }

    private static void scanDirectory(File directory, Root root) {
        File assets = new File(directory, "assets");
        if (assets.isDirectory()) {
            walk(assets, "assets", root);
        }
    }

    private static void walk(File directory, String path, Root root) {
        File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String name = path + "/" + child.getName();
            if (child.isDirectory()) {
                walk(child, name, root);
            } else {
                consider(root, name);
            }
        }
    }

    /** {@code assets/<domain>/textures/<path>.png} becomes a texture of that domain. */
    private static void consider(Root root, String entry) {
        if (!entry.startsWith(PREFIX) || !entry.endsWith(".png")) {
            return;
        }
        int slash = entry.indexOf('/', PREFIX.length());
        if (slash < 0) {
            return;
        }
        String domain = entry.substring(PREFIX.length(), slash);
        String rest = entry.substring(slash + 1);
        if (rest.startsWith("textures/")) {
            root.add(domain, rest.substring("textures/".length(), rest.length() - ".png".length()));
        }
    }

    /** The domains to try first for a registry namespace: its lower case spelling, then as written. */
    static List<String> homes(String namespace) {
        List<String> homes = new ArrayList<String>();
        homes.add(namespace.toLowerCase(Locale.ROOT));
        if (!namespace.equals(namespace.toLowerCase(Locale.ROOT))) {
            homes.add(namespace);
        }
        return Collections.unmodifiableList(homes);
    }
}
