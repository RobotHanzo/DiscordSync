import dev.robothanzo.discordsync.core.assets.AssetSource;
import dev.robothanzo.discordsync.core.assets.LayeredAssetSource;
import dev.robothanzo.discordsync.core.assets.ZipAssetSource;
import dev.robothanzo.discordsync.core.image.ImageCodec;
import dev.robothanzo.discordsync.core.item.InventoryRecipes;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.render.Texture;
import dev.robothanzo.discordsync.core.render.TextureLibrary;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Draws the inventory icon recipes of a TSV file through the real run time path (InventoryRecipes + TextureLibrary
 * over the real mod jars and the Minecraft client jar) and writes the pictures the way an icon pack stores them,
 * {@code <out>/<base64url registry>/<meta>[-<nbt key>].png}, so that scripts/compare-icon-renders.py and
 * scripts/recipe-render-report.py can compare them with the captured ones.
 *
 * <pre>
 * ./gradlew :core:compileJava
 * java -cp core/build/classes/java/main scripts/render-icon-recipes.java [--white] [--lighting TOP,LEFT,RIGHT]
 *      OUT MODS_DIR CLIENT_JAR RECIPES.tsv[,MORE.tsv]
 * </pre>
 *
 * {@code --lighting} overrides the face lighting of the recipes (default: GregTech's, see
 * {@code InventoryRecipes.TOP_RELATIVE_LIGHT}; {@code 1,1,1} is the plain view of {@code IsometricCube}, what the pictures were
 * before the lighting was measured). {@code --white} draws every cube and box with a white texture instead of its own
 * and with the plain lighting, which shows the lighting of the view (255, 204 and 153 on the top, left and right faces)
 * and so which face every pixel is on. Needs JDK 11 or newer.
 */
public class RenderIconRecipes {

    public static void main(String[] args) throws Exception {
        List<String> rest = new ArrayList<String>(Arrays.asList(args));
        boolean white = rest.remove("--white");
        double[] lighting = {InventoryRecipes.TOP_RELATIVE_LIGHT, InventoryRecipes.LEFT_RELATIVE_LIGHT, InventoryRecipes.RIGHT_RELATIVE_LIGHT};
        int option = rest.indexOf("--lighting");
        if (option >= 0 && option + 1 < rest.size()) {
            String[] parts = rest.get(option + 1).split(",");
            for (int i = 0; i < 3; i++) {
                lighting[i] = Double.parseDouble(parts[i]);
            }
            rest.remove(option + 1);
            rest.remove(option);
        }
        if (white) {
            lighting = new double[] {1, 1, 1};
        }
        if (rest.size() != 4) {
            System.err.println("usage: render-icon-recipes.java [--white] [--lighting TOP,LEFT,RIGHT] OUT MODS_DIR CLIENT_JAR "
                + "RECIPES.tsv[,MORE.tsv]");
            System.exit(2);
        }
        Path out = Paths.get(rest.get(0));
        StringBuilder recipes = new StringBuilder();
        for (String file : rest.get(3).split(",")) {
            int number = 0;
            for (String line : Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8)) {
                number++;
                String problem = pictureNameProblem(line);
                if (problem != null) { // the meta and key become a file name below OUT: nothing may leave it
                    System.err.println("rejected, " + file + " line " + number + ": " + problem);
                    System.exit(2);
                }
                recipes.append(white ? whiten(line) : line).append('\n');
            }
        }
        final byte[] recipeBytes = recipes.toString().getBytes(StandardCharsets.UTF_8);
        int[] whitePixels = new int[16 * 16];
        Arrays.fill(whitePixels, 0xFFFFFFFF);
        final byte[] whiteTexture = ImageCodec.encodePng(whitePixels, 16, 16);

        List<AssetSource> layers = new ArrayList<AssetSource>();
        layers.add(new AssetSource() {
            @Override
            public Optional<byte[]> read(String path) {
                if (path.equals("assets/test/textures/blocks/white.png")) {
                    return Optional.of(whiteTexture);
                }
                return path.equals(InventoryRecipes.ENTRY) ? Optional.of(recipeBytes) : Optional.<byte[]>empty();
            }
        });
        File[] jars = new File(rest.get(1)).listFiles();
        Arrays.sort(jars);
        for (File jar : jars) { // GregTech first: it holds nearly every texture
            if (jar.getName().startsWith("gregtech-") && jar.getName().endsWith(".jar")) {
                layers.add(new ZipAssetSource(jar.toPath()));
            }
        }
        for (File jar : jars) {
            if (jar.getName().endsWith(".jar") && !jar.getName().startsWith("gregtech-")) {
                try {
                    layers.add(new ZipAssetSource(jar.toPath()));
                } catch (IOException e) {
                    System.err.println("cannot open " + jar + ": " + e);
                }
            }
        }
        layers.add(new ZipAssetSource(Paths.get(rest.get(2))));
        final List<String> warnings = new ArrayList<String>();
        PlatformLogger logger = new PlatformLogger() {
            public void info(String message) { }
            public void warn(String message) { warnings.add(message); }
            public void error(String message, Throwable error) { warnings.add("ERROR " + message); }
            public void debug(String message) { }
        };
        TextureLibrary library = new TextureLibrary(new LayeredAssetSource(layers),
            new InventoryRecipes(logger, lighting[0], lighting[1], lighting[2]));

        int drawn = 0;
        List<String> missing = new ArrayList<String>();
        long start = System.nanoTime();
        for (String line : recipes.toString().split("\n")) {
            String[] c = line.split("\t", -1);
            if (line.isEmpty() || line.startsWith("#") || c.length != 4) {
                continue;
            }
            String id = Base64.getUrlEncoder().withoutPadding().encodeToString(c[0].getBytes(StandardCharsets.UTF_8));
            String name = c[1] + (c[2].isEmpty() ? "" : "-" + c[2]);
            Optional<Texture> picture = library.texture("discordsync:inventory/" + id + "/" + name);
            if (!picture.isPresent()) {
                missing.add(c[0] + " " + c[1] + " " + c[3].substring(0, Math.min(70, c[3].length())));
                continue;
            }
            Texture texture = picture.get();
            int[] pixels = new int[texture.width() * texture.height()];
            for (int y = 0; y < texture.height(); y++) {
                for (int x = 0; x < texture.width(); x++) {
                    pixels[y * texture.width() + x] = texture.pixel(x, y);
                }
            }
            Path root = out.toAbsolutePath().normalize();
            Path file = root.resolve(id).resolve(name + ".png").normalize();
            if (!file.startsWith(root)) {
                throw new IllegalStateException("the picture of " + c[0] + " " + name + " would be written outside " + root);
            }
            Files.createDirectories(file.getParent());
            Files.write(file, ImageCodec.encodePng(pixels, texture.width(), texture.height()));
            drawn++;
        }
        System.out.println("drawn " + drawn + ", not drawn " + missing.size() + ", " + (System.nanoTime() - start) / 1_000_000
            + " ms");
        for (String m : missing.subList(0, Math.min(30, missing.size()))) {
            System.out.println("  not drawn: " + m);
        }
        for (String w : warnings.subList(0, Math.min(30, warnings.size()))) {
            System.out.println("  warning: " + w);
        }
    }

    /**
     * Why the meta or nbt key of a recipe line cannot be a picture name ({@code <meta>[-<nbtKey>].png}, the form the
     * runtime looks pictures up by: an integer, then letters, digits, {@code _} and {@code -}), or null when it can (or
     * when the line is not a recipe at all). A name such as {@code ../../x} would be written outside the output directory.
     */
    private static String pictureNameProblem(String line) {
        String[] c = line.split("\t", -1);
        if (line.isEmpty() || line.startsWith("#") || c.length != 4) {
            return null;
        }
        if (!c[1].matches("-?[0-9]{1,10}")) {
            return "the meta \"" + c[1] + "\" is not an integer";
        }
        if (!c[2].matches("[A-Za-z0-9_-]*")) {
            return "the nbt key \"" + c[2] + "\" has characters other than letters, digits, _ and -";
        }
        return null;
    }

    /** The recipe with white textures on every face (a sprite keeps its own, there is nothing to light). */
    private static String whiten(String line) {
        String[] c = line.split("\t", -1);
        if (line.startsWith("#") || c.length != 4) {
            return line;
        }
        String[] spec = c[3].split(";", -1);
        int first = spec[0].equals("cube") || spec[0].equals("box") ? 2 : -1;
        if (first < 0) {
            return line;
        }
        for (int i = first; i < spec.length; i++) {
            spec[i] = "test:blocks/white";
        }
        return c[0] + "\t" + c[1] + "\t" + c[2] + "\t" + String.join(";", spec);
    }
}
